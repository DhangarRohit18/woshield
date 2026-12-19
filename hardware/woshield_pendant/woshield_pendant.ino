/*
 * WoShield Smart Safety Pendant Firmware (XIAO ESP32-S3 + L76K GPS + INMP441 + Haptic Motor)
 * Target Backend: Cloud Firestore (project: woshield-bc86f)
 *
 * Libraries required in Arduino IDE / PlatformIO:
 *   - ArduinoJson (>= 6.21 or 7.x) by Benoit Blanchon
 *   - TinyGPSPlus by Mikal Hart
 *   - Built-in ESP32 Arduino core libraries: WiFi, WiFiClientSecure, HTTPClient, Preferences, time, driver/i2s
 *
 * Board selection: Seeed Studio XIAO ESP32S3
 * USB CDC On Boot: Enabled (required so Serial monitors over USB-C while UART1 uses D6/D7 for L76K GPS)
 */

#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <Preferences.h>
#include <TinyGPSPlus.h>
#include <ArduinoJson.h>
#include <time.h>
#include "driver/i2s.h"
#include "secrets.h"

// ================= PIN DEFINITIONS (Seeed Studio XIAO ESP32S3) =================
// Note: D2 (GPIO3) is left unconnected (strapping/JTAG pin).
static const int PIN_SOS_BUTTON     = 1;   // D0 / GPIO1 - Tactile button to GND (INPUT_PULLUP)
static const int PIN_HAPTIC_MOTOR   = 2;   // D1 / GPIO2 - NPN/MOSFET driver gate (use 220ohm + 1N4148 flyback!)
static const int PIN_I2S_WS         = 4;   // D3 / GPIO4 - INMP441 Word Select (LRCLK)
static const int PIN_I2S_SCK        = 5;   // D4 / GPIO5 - INMP441 Bit Clock (BCLK)
static const int PIN_I2S_SD         = 6;   // D5 / GPIO6 - INMP441 Serial Data (DOUT)
static const int PIN_GPS_TX_TO_MOD  = 43;  // D6 / GPIO43 - ESP32 UART1 TX -> L76K RX
static const int PIN_GPS_RX_FR_MOD  = 44;  // D7 / GPIO44 - ESP32 UART1 RX <- L76K TX
static const int PIN_STATUS_LED     = 9;   // D10 / GPIO9 - Status LED (active HIGH, 220ohm resistor)

// ================= CONSTANTS =================
static const unsigned long SOS_HOLD_MS            = 2000;
static const unsigned long TOKEN_REFRESH_MS       = 45UL * 60UL * 1000UL;
static const unsigned long LOCATION_HEARTBEAT_MS  = 30UL * 1000UL;
static const unsigned long GPS_BAUD               = 9600;
static const char*         NTP_SERVER_1           = "pool.ntp.org";
static const char*         NTP_SERVER_2           = "time.nist.gov";

// ================= OBJECTS & STATE =================
HardwareSerial gpsSerial(1);
TinyGPSPlus gps;
Preferences nvs;

String idToken = "";
String refreshToken = "";
String uid = "";
unsigned long lastTokenMs = 0;
unsigned long lastLocationPushMs = 0;
unsigned long buttonPressStartMs = 0;
bool buttonWasDown = false;
bool sosDispatchedThisHold = false;
bool ntpSynced = false;

// ================= HELPER PROTOTYPES =================
void setupI2SMic();
void connectWiFiAndSyncTime();
bool signInFirebaseAuth();
bool refreshFirebaseToken();
uint64_t getEpochMillis();
void hapticPulse(int pulses, int durationMs);
bool dispatchSosToFirestore(const String& alertId, uint64_t epochMs, bool gpsFix,
                            double lat, double lng, double hdop, int sats);
bool updateLiveLocationInFirestore(double lat, double lng, double accuracyMeters, uint64_t epochMs);
void flushPendingOfflineSos();
void queuePendingSosNvs(const String& alertId, uint64_t epochMs, bool gpsFix, double lat, double lng);
String generateAlertId(uint64_t epochMs);

void setup() {
  Serial.begin(115200);
  delay(400);
  Serial.println("\n[WoShield] Booting XIAO ESP32-S3 Safety Pendant (Cloud Firestore)...");

  pinMode(PIN_SOS_BUTTON, INPUT_PULLUP);
  pinMode(PIN_HAPTIC_MOTOR, OUTPUT);
  digitalWrite(PIN_HAPTIC_MOTOR, LOW);
  pinMode(PIN_STATUS_LED, OUTPUT);
  digitalWrite(PIN_STATUS_LED, LOW);

  nvs.begin("woshield", false);

  // Initialize L76K GPS on UART1 (D6=TX, D7=RX)
  gpsSerial.begin(GPS_BAUD, SERIAL_8N1, PIN_GPS_RX_FR_MOD, PIN_GPS_TX_TO_MOD);

  // Initialize INMP441 MEMS microphone (ready for local acoustic RMS / wake detection)
  setupI2SMic();

  // Boot vibration feedback
  hapticPulse(1, 120);

  connectWiFiAndSyncTime();
  if (WiFi.status() == WL_CONNECTED) {
    if (signInFirebaseAuth()) {
      flushPendingOfflineSos();
    }
  }
}

void loop() {
  // 1. Feed incoming NMEA characters from L76K GPS
  while (gpsSerial.available() > 0) {
    gps.encode(gpsSerial.read());
  }

  // 2. Maintain Wi-Fi & Firebase Auth token freshness
  if (WiFi.status() != WL_CONNECTED) {
    connectWiFiAndSyncTime();
  } else if (uid.length() == 0) {
    signInFirebaseAuth();
  } else if (millis() - lastTokenMs > TOKEN_REFRESH_MS) {
    if (!refreshFirebaseToken()) {
      signInFirebaseAuth();
    }
  }

  // 3. Flush any pending offline SOS stored in NVS once connectivity + auth recover
  if (WiFi.status() == WL_CONNECTED && idToken.length() > 0 && nvs.getBool("pendingSos", false)) {
    flushPendingOfflineSos();
  }

  // 4. Hold-to-trigger SOS button check (active LOW for 2 seconds -> triggers immediately)
  bool isDown = (digitalRead(PIN_SOS_BUTTON) == LOW);
  if (isDown && !buttonWasDown) {
    buttonWasDown = true;
    buttonPressStartMs = millis();
    sosDispatchedThisHold = false;
  } else if (isDown && buttonWasDown && !sosDispatchedThisHold) {
    if (millis() - buttonPressStartMs >= SOS_HOLD_MS) {
      sosDispatchedThisHold = true;
      digitalWrite(PIN_STATUS_LED, HIGH);
      hapticPulse(2, 200);

      bool gpsFix = gps.location.isValid() && gps.location.age() < 60000;
      double lat = gpsFix ? gps.location.lat() : 0.0;
      double lng = gpsFix ? gps.location.lng() : 0.0;
      double hdop = gps.hdop.isValid() ? gps.hdop.hdop() : 10.0;
      int sats = gps.satellites.isValid() ? gps.satellites.value() : 0;

      uint64_t epochMs = getEpochMillis();
      String alertId = generateAlertId(epochMs);
      Serial.printf("[WoShield] SOS TRIGGERED! id=%s gpsFix=%d (%.6f, %.6f)\n",
                    alertId.c_str(), gpsFix ? 1 : 0, lat, lng);

      if (WiFi.status() == WL_CONNECTED && idToken.length() > 0) {
        if (!dispatchSosToFirestore(alertId, epochMs, gpsFix, lat, lng, hdop, sats)) {
          queuePendingSosNvs(alertId, epochMs, gpsFix, lat, lng);
        } else {
          hapticPulse(3, 100);
        }
      } else {
        Serial.println("[WoShield] Offline/unauthenticated — persisting SOS to NVS outbox.");
        queuePendingSosNvs(alertId, epochMs, gpsFix, lat, lng);
      }
      digitalWrite(PIN_STATUS_LED, LOW);
    }
  } else if (!isDown) {
    buttonWasDown = false;
    sosDispatchedThisHold = false;
  }

  // 5. Optional periodic LiveLocations heartbeat (only when a valid GPS fix is present)
  if (WiFi.status() == WL_CONNECTED && idToken.length() > 0 &&
      gps.location.isValid() && gps.location.age() < 15000 &&
      (millis() - lastLocationPushMs > LOCATION_HEARTBEAT_MS)) {
    lastLocationPushMs = millis();
    double accuracyM = gps.hdop.isValid() ? (gps.hdop.hdop() * 5.0) : 25.0;
    updateLiveLocationInFirestore(gps.location.lat(), gps.location.lng(), accuracyM, getEpochMillis());
  }

  delay(10);
}

void setupI2SMic() {
  const i2s_config_t i2s_config = {
    .mode = (i2s_mode_t)(I2S_MODE_MASTER | I2S_MODE_RX),
    .sample_rate = 16000,
    .bits_per_sample = I2S_BITS_PER_SAMPLE_32BIT,
    .channel_format = I2S_CHANNEL_FMT_ONLY_LEFT,
    .communication_format = I2S_COMM_FORMAT_STAND_I2S,
    .intr_alloc_flags = ESP_INTR_FLAG_LEVEL1,
    .dma_buf_count = 4,
    .dma_buf_len = 256,
    .use_apll = false
  };
  const i2s_pin_config_t pin_config = {
    .bck_io_num = PIN_I2S_SCK,
    .ws_io_num = PIN_I2S_WS,
    .data_out_num = I2S_PIN_NO_CHANGE,
    .data_in_num = PIN_I2S_SD
  };
  i2s_driver_install(I2S_NUM_0, &i2s_config, 0, NULL);
  i2s_set_pin(I2S_NUM_0, &pin_config);
}

void connectWiFiAndSyncTime() {
  if (WiFi.status() == WL_CONNECTED) return;

  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  Serial.print("[WiFi] Connecting");
  unsigned long start = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - start < 10000) {
    delay(250);
    Serial.print(".");
  }
  Serial.println();

  if (WiFi.status() == WL_CONNECTED) {
    Serial.print("[WiFi] Connected, IP: ");
    Serial.println(WiFi.localIP());

    if (!ntpSynced) {
      configTime(0, 0, NTP_SERVER_1, NTP_SERVER_2);
      struct tm timeinfo;
      if (getLocalTime(&timeinfo, 5000)) {
        ntpSynced = true;
        Serial.println("[NTP] UTC time synchronized.");
      }
    }
  }
}

bool signInFirebaseAuth() {
  WiFiClientSecure client;
  client.setInsecure(); // Replace with Google Trust Services root CA in hardened production builds
  HTTPClient http;

  String url = String("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=") + FIREBASE_WEB_API_KEY;
  if (!http.begin(client, url)) return false;
  http.addHeader("Content-Type", "application/json");

  JsonDocument req;
  req["email"] = WOSHIELD_USER_EMAIL;
  req["password"] = WOSHIELD_USER_PASSWORD;
  req["returnSecureToken"] = true;
  String body;
  serializeJson(req, body);

  int code = http.POST(body);
  String resp = http.getString();
  http.end();

  if (code == 200) {
    JsonDocument doc;
    if (deserializeJson(doc, resp) == DeserializationError::Ok) {
      idToken = doc["idToken"].as<String>();
      refreshToken = doc["refreshToken"].as<String>();
      uid = doc["localId"].as<String>();
      lastTokenMs = millis();
      Serial.println("[Auth] Signed in UID: " + uid);
      return true;
    }
  }
  Serial.printf("[Auth] Sign-in failed HTTP %d: %s\n", code, resp.c_str());
  return false;
}

bool refreshFirebaseToken() {
  if (refreshToken.length() == 0) return false;

  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;

  String url = String("https://securetoken.googleapis.com/v1/token?key=") + FIREBASE_WEB_API_KEY;
  if (!http.begin(client, url)) return false;
  http.addHeader("Content-Type", "application/x-www-form-urlencoded");

  String formBody = "grant_type=refresh_token&refresh_token=" + refreshToken;
  int code = http.POST(formBody);
  String resp = http.getString();
  http.end();

  if (code == 200) {
    JsonDocument doc;
    if (deserializeJson(doc, resp) == DeserializationError::Ok) {
      idToken = doc["id_token"].as<String>();
      refreshToken = doc["refresh_token"].as<String>();
      lastTokenMs = millis();
      Serial.println("[Auth] Token refreshed.");
      return true;
    }
  }
  return false;
}

/**
 * Atomically commits SOS alert to both:
 *   1) emergencyAlerts/{alertId}  (triggers Cloud Function fanoutSosToFamilyCircle)
 *   2) Users/{uid}/alerts/{alertId} (appears in Android SOSLogActivity & FamilyDashboardActivity)
 * Matches firestore.rules validation on every field and type.
 */
bool dispatchSosToFirestore(const String& alertId, uint64_t epochMs, bool gpsFix,
                            double lat, double lng, double hdop, int sats) {
  if (idToken.length() == 0 || uid.length() == 0) return false;

  String tsStr = String((unsigned long long)epochMs);
  String docPrefix = String("projects/") + FIREBASE_PROJECT_ID + "/databases/(default)/documents";
  String emergencyDocName = docPrefix + "/emergencyAlerts/" + alertId;
  String userAlertDocName = docPrefix + "/Users/" + uid + "/alerts/" + alertId;

  String reasonText = gpsFix
      ? "Hardware pendant 2s SOS button held (GPS fixed)."
      : "Hardware pendant 2s SOS button held (GPS fix pending).";
  String mapUrl = "";
  if (gpsFix) {
    mapUrl = "https://www.google.com/maps/search/?api=1&query=" + String(lat, 6) + "," + String(lng, 6);
  }

  JsonDocument payload;
  JsonArray writes = payload["writes"].to<JsonArray>();

  // Write 1: emergencyAlerts/{alertId}
  JsonObject w1 = writes.add<JsonObject>();
  JsonObject d1 = w1["update"].to<JsonObject>();
  d1["name"] = emergencyDocName;
  JsonObject f1 = d1["fields"].to<JsonObject>();
  f1["alertId"]["stringValue"]           = alertId;
  f1["ownerUid"]["stringValue"]          = uid;
  f1["triggerSource"]["stringValue"]     = "HARDWARE_PENDANT_SOS";
  f1["reason"]["stringValue"]            = reasonText;
  f1["timestamp"]["integerValue"]        = tsStr;
  f1["timestampMs"]["integerValue"]      = tsStr;
  f1["hasValidLocation"]["booleanValue"] = gpsFix;
  if (gpsFix) {
    f1["latitude"]["doubleValue"]        = lat;
    f1["longitude"]["doubleValue"]       = lng;
    f1["accuracyMeters"]["doubleValue"]  = hdop * 5.0;
  }
  f1["status"]["stringValue"]            = "ACTIVE";
  f1["dispatchStatus"]["stringValue"]    = "SYNCED_CLOUD";
  f1["sourceDevice"]["stringValue"]      = "ESP32_S3_PENDANT";
  f1["gpsFix"]["booleanValue"]           = gpsFix;
  f1["satellites"]["integerValue"]       = String(sats);

  // Write 2: Users/{uid}/alerts/{alertId}
  JsonObject w2 = writes.add<JsonObject>();
  JsonObject d2 = w2["update"].to<JsonObject>();
  d2["name"] = userAlertDocName;
  JsonObject f2 = d2["fields"].to<JsonObject>();
  f2["id"]["stringValue"]                = alertId;
  f2["alertId"]["stringValue"]           = alertId;
  f2["userId"]["stringValue"]            = uid;
  f2["timestamp"]["stringValue"]         = tsStr; // SOSLog.timestamp is String
  f2["timestampEpoch"]["integerValue"]   = tsStr; // SOSLog.timestampEpoch is long
  f2["status"]["stringValue"]            = "ACTIVE";
  f2["triggerSource"]["stringValue"]     = "HARDWARE_PENDANT_SOS";
  f2["reason"]["stringValue"]            = reasonText;
  f2["latitude"]["doubleValue"]          = gpsFix ? lat : 0.0;
  f2["longitude"]["doubleValue"]         = gpsFix ? lng : 0.0;
  f2["mapUrl"]["stringValue"]            = mapUrl;
  f2["isEmergency"]["booleanValue"]      = true;

  String jsonBody;
  serializeJson(payload, jsonBody);

  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;
  String url = String("https://firestore.googleapis.com/v1/") + docPrefix + ":commit";
  if (!http.begin(client, url)) return false;

  http.addHeader("Content-Type", "application/json");
  http.addHeader("Authorization", "Bearer " + idToken);

  int code = http.POST(jsonBody);
  String resp = http.getString();
  http.end();

  if (code == 401 && refreshFirebaseToken()) {
    // Retry once after token refresh
    if (!http.begin(client, url)) return false;
    http.addHeader("Content-Type", "application/json");
    http.addHeader("Authorization", "Bearer " + idToken);
    code = http.POST(jsonBody);
    resp = http.getString();
    http.end();
  }

  if (code >= 200 && code < 300) {
    Serial.println("[Firestore] SOS committed atomically: " + alertId);
    return true;
  }

  Serial.printf("[Firestore] SOS commit failed HTTP %d: %s\n", code, resp.c_str());
  return false;
}

bool updateLiveLocationInFirestore(double lat, double lng, double accuracyMeters, uint64_t epochMs) {
  String tsStr = String((unsigned long long)epochMs);
  JsonDocument doc;
  JsonObject fields = doc["fields"].to<JsonObject>();
  fields["ownerUid"]["stringValue"]      = uid;
  fields["latitude"]["doubleValue"]      = lat;
  fields["longitude"]["doubleValue"]     = lng;
  fields["accuracyMeters"]["doubleValue"]= accuracyMeters;
  fields["updatedAt"]["integerValue"]    = tsStr;
  fields["sharingActive"]["booleanValue"]= true;
  fields["sourceDevice"]["stringValue"]  = "ESP32_S3_PENDANT";

  String body;
  serializeJson(doc, body);

  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;
  String url = String("https://firestore.googleapis.com/v1/projects/") + FIREBASE_PROJECT_ID +
               "/databases/(default)/documents/LiveLocations/" + uid;
  if (!http.begin(client, url)) return false;

  http.addHeader("Content-Type", "application/json");
  http.addHeader("Authorization", "Bearer " + idToken);
  int code = http.PATCH(body);
  http.end();
  return (code >= 200 && code < 300);
}

void queuePendingSosNvs(const String& alertId, uint64_t epochMs, bool gpsFix, double lat, double lng) {
  nvs.putBool("pendingSos", true);
  nvs.putString("alertId", alertId);
  nvs.putULong64("epochMs", epochMs);
  nvs.putBool("gpsFix", gpsFix);
  nvs.putDouble("lat", lat);
  nvs.putDouble("lng", lng);
}

void flushPendingOfflineSos() {
  if (!nvs.getBool("pendingSos", false)) return;

  String alertId   = nvs.getString("alertId", "");
  uint64_t epochMs = nvs.getULong64("epochMs", getEpochMillis());
  bool gpsFix      = nvs.getBool("gpsFix", false);
  double lat       = nvs.getDouble("lat", 0.0);
  double lng       = nvs.getDouble("lng", 0.0);

  if (alertId.length() == 0) {
    nvs.putBool("pendingSos", false);
    return;
  }

  Serial.println("[WoShield] Retrying queued offline SOS: " + alertId);
  if (dispatchSosToFirestore(alertId, epochMs, gpsFix, lat, lng, 10.0, 0)) {
    nvs.putBool("pendingSos", false);
    hapticPulse(3, 100);
  }
}

uint64_t getEpochMillis() {
  time_t nowSec = time(nullptr);
  if (nowSec > 1700000000) {
    return ((uint64_t)nowSec) * 1000ULL + (millis() % 1000ULL);
  }
  return (uint64_t)millis();
}

String generateAlertId(uint64_t epochMs) {
  uint64_t mac = ESP.getEfuseMac();
  char buf[48];
  snprintf(buf, sizeof(buf), "esp_%04X_%llu", (uint16_t)(mac & 0xFFFF), (unsigned long long)epochMs);
  return String(buf);
}

void hapticPulse(int pulses, int durationMs) {
  for (int i = 0; i < pulses; i++) {
    digitalWrite(PIN_HAPTIC_MOTOR, HIGH);
    delay(durationMs);
    digitalWrite(PIN_HAPTIC_MOTOR, LOW);
    if (i < pulses - 1) delay(durationMs);
  }
}
