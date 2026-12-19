/*
 * WoShield Smart Safety Companion Firmware
 * Target Board: ESP32 DevKit V1 (30-pin or 38-pin ESP-WROOM-32)
 * Target Backend: Cloud Firestore (Project: woshield-bc86f)
 *
 * Connected Peripherals:
 *   1) INMP441 I2S MEMS Microphone   (3.3V, WS=GPIO25, SCK=GPIO26, SD=GPIO33, L/R=GND)
 *   2) UART GPS Module (NEO-6M/L76K) (RX2=GPIO16 <- GPS TX, TX2=GPIO17 -> GPS RX, 9600 bps)
 *   3) SW-420 Vibration Sensor       (3.3V, DO=GPIO27)
 *   4) Tactile Push Button (1x)      (GPIO32 -> Button -> GND, internal INPUT_PULLUP)
 *      - Hold >= 2s  : Immediate Manual SOS dispatch to Cloud Firestore (no delay)
 *      - Short Tap   : Mark active alert RESOLVED / Cancel 5s sensor pre-alert countdown
 *   5) Onboard Status LED            (GPIO2)
 *
 * Required Arduino IDE Libraries:
 *   - ArduinoJson (>= 7.0) by Benoit Blanchon
 *   - TinyGPSPlus by Mikal Hart
 *   - Built-in ESP32 libraries: WiFi, WiFiClientSecure, HTTPClient, Preferences, time, driver/i2s
 *
 * Arduino IDE Board: "DOIT ESP32 DEVKIT V1" (or "ESP32 Dev Module")
 */

#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <Preferences.h>
#include <TinyGPSPlus.h>
#include <ArduinoJson.h>
#include <math.h>
#include <time.h>
#include "driver/i2s.h"
#include "secrets.h"

// ================= PIN DEFINITIONS (ESP32 DevKit V1 30/38-pin safe GPIOs) =================
static const int PIN_SOS_BUTTON      = 32;  // Push Button -> GND (INPUT_PULLUP; avoid strapping pins)
static const int PIN_VIBRATION_DO    = 27;  // SW-420 Digital Output (3.3V powered!)
static const int PIN_I2S_WS          = 25;  // INMP441 WS (LRCLK)
static const int PIN_I2S_SCK         = 26;  // INMP441 SCK (BCLK)
static const int PIN_I2S_SD          = 33;  // INMP441 SD (DOUT); tie INMP441 L/R -> GND
static const int PIN_GPS_RX2         = 16;  // ESP32 RX2 <- GPS Module TX
static const int PIN_GPS_TX2         = 17;  // ESP32 TX2 -> GPS Module RX
static const int PIN_STATUS_LED      = 2;   // ESP32 Onboard Blue LED

// ================= DETECTION & TIMING THRESHOLDS =================
static const unsigned long BUTTON_SOS_HOLD_MS     = 2000;        // Hold >= 2s triggers manual SOS immediately
static const unsigned long BUTTON_DEBOUNCE_MS     = 50;          // Switch bounce filter
static const unsigned long SENSOR_PREALERT_MS     = 5000;        // 5s cancel window before auto-SOS fires
static const unsigned long SENSOR_COOLDOWN_MS     = 30000;       // 30s cooldown between auto sensor triggers
static const unsigned long TOKEN_REFRESH_MS       = 45UL * 60UL * 1000UL;
static const unsigned long LOCATION_HEARTBEAT_MS  = 30UL * 1000UL;
static const unsigned long GPS_BAUD               = 9600;

// INMP441 Acoustic Scream / High-Sound Threshold (calibrate via Serial "[MIC] RMS=..." output)
static const float         MIC_RMS_THRESHOLD      = 3200.0f;     // Loud clap/scream exceeds ~3000 RMS
static const int           MIC_SUSTAINED_HITS_REQ = 4;           // Require 4 loud buffers (~0.6s sustained)

// SW-420 Vibration / Struggle Threshold (count rising pulses in rolling 2s window)
static const unsigned long VIB_WINDOW_MS          = 2000;
static const int           VIB_PULSES_THRESHOLD   = 14;          // Heavy shake/struggle bursts

static const char*         NTP_SERVER_1           = "pool.ntp.org";
static const char*         NTP_SERVER_2           = "time.nist.gov";

// ================= OBJECTS & STATE =================
HardwareSerial gpsSerial(2); // Hardware UART2 on GPIO16/GPIO17
TinyGPSPlus gps;
Preferences nvs;

String idToken = "";
String refreshToken = "";
String uid = "";
String lastActiveAlertId = "";

unsigned long lastTokenMs = 0;
unsigned long lastLocationPushMs = 0;
unsigned long lastAutoSensorTriggerMs = 0;
unsigned long lastLedToggleMs = 0;
unsigned long lastTelemetryPrintMs = 0;
bool ledState = false;
bool ntpSynced = false;

// Push Button State Machine (Hold = SOS, Short Tap = Cancel/Safe)
bool lastRawButton = HIGH;
bool stableButtonDown = false;
unsigned long lastDebounceMs = 0;
unsigned long buttonPressStartMs = 0;
bool manualHoldTriggered = false;

// Multi-Sensor Pre-Alert State Machine (cancellable by short button tap!)
bool preAlertActive = false;
unsigned long preAlertStartMs = 0;
String pendingAutoTriggerSource = "";
String pendingAutoReason = "";

// INMP441 Window State
int micHighHits = 0;

// SW-420 Vibration Window State
bool lastVibHigh = false;
unsigned long vibWindowStartMs = 0;
int vibPulseCount = 0;

// ================= FUNCTION DECLARATIONS =================
void setupI2SMic();
float readMicAcRms();
void checkVibrationAndMicSensors();
void handlePushButton();
void triggerImmediateSos(const String& triggerSource, const String& reason);
void cancelOrMarkSafe();
void connectWiFiAndSyncTime();
bool signInFirebaseAuth();
bool refreshFirebaseToken();
bool dispatchSosToFirestore(const String& alertId, const String& triggerSource, const String& reason,
                            uint64_t epochMs, bool gpsFix, double lat, double lng, double hdop, int sats);
bool resolveAlertInFirestore(const String& alertId, uint64_t epochMs);
bool updateLiveLocationInFirestore(double lat, double lng, double accuracyMeters, uint64_t epochMs);
void queuePendingSosNvs(const String& alertId, const String& triggerSource, const String& reason,
                        uint64_t epochMs, bool gpsFix, double lat, double lng);
void flushPendingOfflineSos();
void blinkLed(int count, int onMs, int offMs);
uint64_t getEpochMillis();
String generateAlertId(uint64_t epochMs);

void setup() {
  Serial.begin(115200);
  delay(300);
  Serial.println("\n[WoShield] Booting ESP32 DevKit Companion (Cloud Firestore)...");

  pinMode(PIN_SOS_BUTTON, INPUT_PULLUP);
  pinMode(PIN_VIBRATION_DO, INPUT);
  pinMode(PIN_STATUS_LED, OUTPUT);
  digitalWrite(PIN_STATUS_LED, LOW);

  nvs.begin("woshield", false);

  // Restore last active alert ID if rebooted during alert
  lastActiveAlertId = nvs.getString("lastAlert", "");

  // UART2 for GPS module
  gpsSerial.begin(GPS_BAUD, SERIAL_8N1, PIN_GPS_RX2, PIN_GPS_TX2);

  // I2S0 for INMP441 MEMS microphone
  setupI2SMic();

  blinkLed(2, 100, 100);
  connectWiFiAndSyncTime();
  if (WiFi.status() == WL_CONNECTED) {
    if (signInFirebaseAuth()) {
      flushPendingOfflineSos();
    }
  }
}

void loop() {
  // 1. Always keep feeding NMEA bytes from GPS
  while (gpsSerial.available() > 0) {
    gps.encode(gpsSerial.read());
  }

  // 2. Maintain Wi-Fi and Firebase Auth ID token
  if (WiFi.status() != WL_CONNECTED) {
    connectWiFiAndSyncTime();
  } else if (uid.length() == 0) {
    signInFirebaseAuth();
  } else if (millis() - lastTokenMs > TOKEN_REFRESH_MS) {
    if (!refreshFirebaseToken()) {
      signInFirebaseAuth();
    }
  }

  // 3. Flush queued NVS SOS alerts when connectivity returns
  if (WiFi.status() == WL_CONNECTED && idToken.length() > 0 && nvs.getBool("pendingSos", false)) {
    flushPendingOfflineSos();
  }

  // 4. Push Button Handler (Hold >= 2s -> Immediate SOS; Short tap -> Safe/Cancel)
  handlePushButton();

  // 5. Check INMP441 I2S Mic + SW-420 Vibration Sensor
  checkVibrationAndMicSensors();

  // 6. Manage 5-second Pre-Alert countdown (gives user a window to tap Cancel on accidental drop)
  if (preAlertActive) {
    if (millis() - lastLedToggleMs >= 120) {
      lastLedToggleMs = millis();
      ledState = !ledState;
      digitalWrite(PIN_STATUS_LED, ledState ? HIGH : LOW);
    }
    if (millis() - preAlertStartMs >= SENSOR_PREALERT_MS) {
      preAlertActive = false;
      lastAutoSensorTriggerMs = millis();
      triggerImmediateSos(pendingAutoTriggerSource, pendingAutoReason);
    }
  }

  // 7. Periodic LiveLocations heartbeat (only when a valid GPS fix exists)
  if (WiFi.status() == WL_CONNECTED && idToken.length() > 0 &&
      gps.location.isValid() && gps.location.age() < 15000 &&
      (millis() - lastLocationPushMs > LOCATION_HEARTBEAT_MS)) {
    lastLocationPushMs = millis();
    double accuracyM = gps.hdop.isValid() ? (gps.hdop.hdop() * 5.0) : 25.0;
    updateLiveLocationInFirestore(gps.location.lat(), gps.location.lng(), accuracyM, getEpochMillis());
  }
}

void handlePushButton() {
  bool raw = digitalRead(PIN_SOS_BUTTON);
  if (raw != lastRawButton) {
    lastDebounceMs = millis();
    lastRawButton = raw;
  }

  if ((millis() - lastDebounceMs) > BUTTON_DEBOUNCE_MS) {
    bool isDown = (raw == LOW);

    if (isDown && !stableButtonDown) {
      // Button pressed
      stableButtonDown = true;
      buttonPressStartMs = millis();
      manualHoldTriggered = false;
    } else if (isDown && stableButtonDown && !manualHoldTriggered) {
      // Held >= 2s -> immediate SOS (never blocked or cancelled by pre-alert)
      if ((millis() - buttonPressStartMs) >= BUTTON_SOS_HOLD_MS) {
        manualHoldTriggered = true;
        preAlertActive = false;
        triggerImmediateSos("HARDWARE_BUTTON_SOS",
                            "ESP32 safety button held for 2s.");
      }
    } else if (!isDown && stableButtonDown) {
      // Released before 2s hold -> treat as Safe / Cancel short tap
      stableButtonDown = false;
      if (!manualHoldTriggered) {
        cancelOrMarkSafe();
      }
    }
  }
}

void checkVibrationAndMicSensors() {
  // Sample SW-420 digital pulse edges
  bool vibHigh = (digitalRead(PIN_VIBRATION_DO) == HIGH);
  if (vibHigh && !lastVibHigh) {
    if (vibWindowStartMs == 0 || (millis() - vibWindowStartMs) > VIB_WINDOW_MS) {
      vibWindowStartMs = millis();
      vibPulseCount = 1;
    } else {
      vibPulseCount++;
    }
  }
  lastVibHigh = vibHigh;

  // Read INMP441 I2S buffer & calculate DC-removed AC RMS
  float rms = readMicAcRms();
  if (rms >= MIC_RMS_THRESHOLD) {
    micHighHits++;
  } else if (micHighHits > 0) {
    micHighHits--;
  }

  // Serial telemetry every 2s for easy threshold & trimpot tuning
  if (millis() - lastTelemetryPrintMs >= 2000) {
    lastTelemetryPrintMs = millis();
    Serial.printf("[Telemetry] MicRMS=%.1f VibPulses=%d GPS_Fix=%d Sats=%lu\n",
                  rms,
                  vibPulseCount,
                  (gps.location.isValid() && gps.location.age() < 60000) ? 1 : 0,
                  gps.satellites.isValid() ? gps.satellites.value() : 0);
  }

  // Do not stack triggers while pre-alert is active or during 30s cooldown
  if (preAlertActive || (millis() - lastAutoSensorTriggerMs < SENSOR_COOLDOWN_MS && lastAutoSensorTriggerMs != 0)) {
    return;
  }

  bool micTriggered = (micHighHits >= MIC_SUSTAINED_HITS_REQ);
  bool vibTriggered = (vibPulseCount >= VIB_PULSES_THRESHOLD);

  if (micTriggered || vibTriggered) {
    preAlertActive = true;
    preAlertStartMs = millis();
    if (micTriggered && vibTriggered) {
      pendingAutoTriggerSource = "HARDWARE_AUDIO_VIBRATION_SOS";
      pendingAutoReason = "ESP32 detected sustained loud audio + heavy impact vibration.";
    } else if (micTriggered) {
      pendingAutoTriggerSource = "HARDWARE_AUDIO_DISTRESS";
      pendingAutoReason = "ESP32 INMP441 mic detected sustained high-volume distress sound.";
    } else {
      pendingAutoTriggerSource = "HARDWARE_IMPACT_DETECTED";
      pendingAutoReason = "ESP32 SW-420 sensor detected severe repeated impact/shake.";
    }
    micHighHits = 0;
    vibPulseCount = 0;
    Serial.println("[WoShield] Pre-alert triggered! Tap button within 5s to cancel false alarm...");
  }
}

void triggerImmediateSos(const String& triggerSource, const String& reason) {
  digitalWrite(PIN_STATUS_LED, HIGH);

  bool gpsFix = gps.location.isValid() && gps.location.age() < 60000;
  double lat = gpsFix ? gps.location.lat() : 0.0;
  double lng = gpsFix ? gps.location.lng() : 0.0;
  double hdop = gps.hdop.isValid() ? gps.hdop.hdop() : 10.0;
  int sats = gps.satellites.isValid() ? gps.satellites.value() : 0;

  uint64_t epochMs = getEpochMillis();
  String alertId = generateAlertId(epochMs);
  lastActiveAlertId = alertId;
  nvs.putString("lastAlert", alertId);

  Serial.printf("[WoShield] SOS DISPATCH -> id=%s src=%s gpsFix=%d (%.6f, %.6f)\n",
                alertId.c_str(), triggerSource.c_str(), gpsFix ? 1 : 0, lat, lng);

  if (WiFi.status() == WL_CONNECTED && idToken.length() > 0) {
    if (!dispatchSosToFirestore(alertId, triggerSource, reason, epochMs, gpsFix, lat, lng, hdop, sats)) {
      queuePendingSosNvs(alertId, triggerSource, reason, epochMs, gpsFix, lat, lng);
    } else {
      blinkLed(3, 120, 80);
    }
  } else {
    Serial.println("[WoShield] Offline/unauthenticated — saving SOS in NVS Flash outbox.");
    queuePendingSosNvs(alertId, triggerSource, reason, epochMs, gpsFix, lat, lng);
  }
  digitalWrite(PIN_STATUS_LED, LOW);
}

void cancelOrMarkSafe() {
  if (preAlertActive) {
    preAlertActive = false;
    micHighHits = 0;
    vibPulseCount = 0;
    digitalWrite(PIN_STATUS_LED, LOW);
    Serial.println("[WoShield] Pre-alert CANCELLED by short button tap (User Safe).");
    blinkLed(1, 250, 50);
    return;
  }

  if (lastActiveAlertId.length() > 0 && WiFi.status() == WL_CONNECTED && idToken.length() > 0) {
    Serial.println("[WoShield] Marking last active SOS as RESOLVED via short tap: " + lastActiveAlertId);
    if (resolveAlertInFirestore(lastActiveAlertId, getEpochMillis())) {
      lastActiveAlertId = "";
      nvs.putString("lastAlert", "");
      blinkLed(4, 70, 70);
    }
  } else {
    Serial.println("[WoShield] Short tap registered (Safe status OK).");
    blinkLed(1, 120, 50);
  }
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
    .use_apll = false,
    .tx_desc_auto_clear = false,
    .fixed_mclk = 0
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

float readMicAcRms() {
  int32_t samples[256];
  size_t bytesRead = 0;
  esp_err_t res = i2s_read(I2S_NUM_0, samples, sizeof(samples), &bytesRead, 20 / portTICK_PERIOD_MS);
  if (res != ESP_OK || bytesRead == 0) return 0.0f;

  int count = bytesRead / sizeof(int32_t);
  if (count <= 0) return 0.0f;

  double sum = 0.0;
  for (int i = 0; i < count; i++) {
    sum += (double)(samples[i] >> 14);
  }
  double mean = sum / count;

  double sqSum = 0.0;
  for (int i = 0; i < count; i++) {
    double centered = (double)(samples[i] >> 14) - mean;
    sqSum += centered * centered;
  }
  return (float)sqrt(sqSum / count);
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
        Serial.println("[NTP] UTC clock synchronized.");
      }
    }
  }
}

bool signInFirebaseAuth() {
  WiFiClientSecure client;
  client.setInsecure(); // Pin Google Trust Services Root CA for production hardware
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
      Serial.println("[Auth] Firebase Auth OK, UID: " + uid);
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
      return true;
    }
  }
  return false;
}

bool dispatchSosToFirestore(const String& alertId, const String& triggerSource, const String& reason,
                            uint64_t epochMs, bool gpsFix, double lat, double lng, double hdop, int sats) {
  if (idToken.length() == 0 || uid.length() == 0) return false;

  String tsStr = String((unsigned long long)epochMs);
  String docPrefix = String("projects/") + FIREBASE_PROJECT_ID + "/databases/(default)/documents";
  String emergencyDocName = docPrefix + "/emergencyAlerts/" + alertId;
  String userAlertDocName = docPrefix + "/Users/" + uid + "/alerts/" + alertId;
  String mapUrl = gpsFix
      ? ("https://www.google.com/maps/search/?api=1&query=" + String(lat, 6) + "," + String(lng, 6))
      : "";

  JsonDocument payload;
  JsonArray writes = payload["writes"].to<JsonArray>();

  // 1) emergencyAlerts/{alertId} (triggers Cloud Function fanoutSosToFamilyCircle)
  JsonObject d1 = writes.add<JsonObject>()["update"].to<JsonObject>();
  d1["name"] = emergencyDocName;
  JsonObject f1 = d1["fields"].to<JsonObject>();
  f1["alertId"]["stringValue"]           = alertId;
  f1["ownerUid"]["stringValue"]          = uid;
  f1["triggerSource"]["stringValue"]     = triggerSource;
  f1["reason"]["stringValue"]            = reason;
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
  f1["sourceDevice"]["stringValue"]      = "ESP32_DEVKIT_V1";
  f1["gpsFix"]["booleanValue"]           = gpsFix;
  f1["satellites"]["integerValue"]       = String(sats);

  // 2) Users/{uid}/alerts/{alertId} (displayed in Android SOSLogActivity & FamilyDashboard)
  JsonObject d2 = writes.add<JsonObject>()["update"].to<JsonObject>();
  d2["name"] = userAlertDocName;
  JsonObject f2 = d2["fields"].to<JsonObject>();
  f2["id"]["stringValue"]                = alertId;
  f2["alertId"]["stringValue"]           = alertId;
  f2["userId"]["stringValue"]            = uid;
  f2["timestamp"]["stringValue"]         = tsStr;
  f2["timestampEpoch"]["integerValue"]   = tsStr;
  f2["status"]["stringValue"]            = "ACTIVE";
  f2["triggerSource"]["stringValue"]     = triggerSource;
  f2["reason"]["stringValue"]            = reason;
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
  Serial.printf("[Firestore] Commit failed HTTP %d: %s\n", code, resp.c_str());
  return false;
}

bool resolveAlertInFirestore(const String& alertId, uint64_t epochMs) {
  if (idToken.length() == 0 || uid.length() == 0) return false;

  JsonDocument doc;
  JsonObject fields = doc["fields"].to<JsonObject>();
  fields["status"]["stringValue"]       = "RESOLVED";
  fields["resolvedAt"]["integerValue"]  = String((unsigned long long)epochMs);
  String body;
  serializeJson(doc, body);

  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;
  String url = String("https://firestore.googleapis.com/v1/projects/") + FIREBASE_PROJECT_ID +
               "/databases/(default)/documents/Users/" + uid + "/alerts/" + alertId +
               "?updateMask.fieldPaths=status&updateMask.fieldPaths=resolvedAt";
  if (!http.begin(client, url)) return false;
  http.addHeader("Content-Type", "application/json");
  http.addHeader("Authorization", "Bearer " + idToken);
  int code = http.PATCH(body);
  http.end();
  return (code >= 200 && code < 300);
}

bool updateLiveLocationInFirestore(double lat, double lng, double accuracyMeters, uint64_t epochMs) {
  JsonDocument doc;
  JsonObject fields = doc["fields"].to<JsonObject>();
  fields["ownerUid"]["stringValue"]       = uid;
  fields["latitude"]["doubleValue"]       = lat;
  fields["longitude"]["doubleValue"]      = lng;
  fields["accuracyMeters"]["doubleValue"] = accuracyMeters;
  fields["updatedAt"]["integerValue"]     = String((unsigned long long)epochMs);
  fields["sharingActive"]["booleanValue"] = true;
  fields["sourceDevice"]["stringValue"]   = "ESP32_DEVKIT_V1";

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

void queuePendingSosNvs(const String& alertId, const String& triggerSource, const String& reason,
                        uint64_t epochMs, bool gpsFix, double lat, double lng) {
  nvs.putBool("pendingSos", true);
  nvs.putString("alertId", alertId);
  nvs.putString("src", triggerSource);
  nvs.putString("reason", reason);
  nvs.putULong64("epochMs", epochMs);
  nvs.putBool("gpsFix", gpsFix);
  nvs.putDouble("lat", lat);
  nvs.putDouble("lng", lng);
}

void flushPendingOfflineSos() {
  if (!nvs.getBool("pendingSos", false)) return;

  String alertId   = nvs.getString("alertId", "");
  String src       = nvs.getString("src", "HARDWARE_BUTTON_SOS");
  String reason    = nvs.getString("reason", "Queued ESP32 SOS Alert");
  uint64_t epochMs = nvs.getULong64("epochMs", getEpochMillis());
  bool gpsFix      = nvs.getBool("gpsFix", false);
  double lat       = nvs.getDouble("lat", 0.0);
  double lng       = nvs.getDouble("lng", 0.0);

  if (alertId.length() == 0) {
    nvs.putBool("pendingSos", false);
    return;
  }

  Serial.println("[WoShield] Retrying queued NVS SOS: " + alertId);
  if (dispatchSosToFirestore(alertId, src, reason, epochMs, gpsFix, lat, lng, 10.0, 0)) {
    nvs.putBool("pendingSos", false);
    blinkLed(3, 120, 80);
  }
}

void blinkLed(int count, int onMs, int offMs) {
  for (int i = 0; i < count; i++) {
    digitalWrite(PIN_STATUS_LED, HIGH);
    delay(onMs);
    digitalWrite(PIN_STATUS_LED, LOW);
    if (i < count - 1) delay(offMs);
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
