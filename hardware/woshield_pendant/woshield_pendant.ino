/*
 * WoShield Smart Safety Companion Firmware
 * Target Board: ESP32 DevKit V1 (30-pin or 38-pin ESP-WROOM-32)
 * Target Backend: Cloud Firestore (Project: woshield-48a63) — No email/password required
 *
 * Connected Peripherals:
 *   1) INMP441 I2S MEMS Microphone   (3.3V, WS=GPIO25, SCK=GPIO26, SD=GPIO33, L/R=GND)
 *   2) UART GPS Module (NEO-6M/L76K) (RX2=GPIO16 <- GPS TX, TX2=GPIO17 -> GPS RX, 9600 bps)
 *   3) SW-420 Vibration Sensor       (3.3V, DO=GPIO27 with hardware RISING interrupt)
 *   4) Tactile Push Button (1x)      (GPIO32 -> Button -> GND, internal INPUT_PULLUP)
 *      - Hold >= 2s  : Immediate Manual SOS dispatch to Cloud Firestore (no delay)
 *      - Short Tap   : Mark active alert RESOLVED / Cancel 5s sensor pre-alert countdown
 *   5) Onboard Status LED            (GPIO2)
 *
 * Authentication Mode (Zero Email / Zero Password):
 *   - Automatically signs in via Firebase Anonymous Auth (persisting refreshToken + UID in NVS)
 *     when strict firestore.rules are deployed.
 *   - If Anonymous Auth is not enabled yet and Firestore is in Test Mode, falls back to direct
 *     Firestore REST writes under hardwareDevices/{deviceId}.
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

// ================= WIFI & FIREBASE CONFIG (Project: woshield-48a63) =================
#define WIFI_SSID               "noname"
#define WIFI_PASSWORD           "passwordnahiaahe"
#define FIREBASE_PROJECT_ID     "woshield-48a63"
#define FIREBASE_WEB_API_KEY    "AIzaSyBOhrlOmoDfv1eif9qbt9q-cPltK0BX-C0"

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
static const unsigned long TELEMETRY_SYNC_MS      = 5000;        // Stream live sensor data to Firestore every 5s
static const unsigned long EVENT_LOG_DEBOUNCE_MS  = 3000;        // Min gap between repeated sensor spike logs
static const unsigned long LOCATION_HEARTBEAT_MS  = 15000;       // Update LiveLocations every 15s when GPS fixed
static const unsigned long TOKEN_REFRESH_MS       = 45UL * 60UL * 1000UL;
static const unsigned long AUTH_RETRY_COOLDOWN_MS = 60000;       // Retry Anonymous Auth if unavailable
static const unsigned long GPS_BAUD               = 9600;

// INMP441 Acoustic Thresholds (calibrate via Serial "[Telemetry] MicRMS=..." output)
static const float         MIC_SPIKE_LOG_RMS      = 1200.0f;     // Logs loud audio activity to Firestore
static const float         MIC_RMS_THRESHOLD      = 3200.0f;     // Distress threshold: loud scream/clap
static const int           MIC_SUSTAINED_HITS_REQ = 4;           // 4 sustained loud DMA frames

// SW-420 Vibration / Struggle Thresholds (ISR counts every rising edge!)
static const unsigned long VIB_WINDOW_MS          = 2000;
static const int           VIB_SPIKE_LOG_PULSES   = 3;           // Logs vibration bursts to Firestore
static const int           VIB_PULSES_THRESHOLD   = 14;          // Severe shake/impact triggers SOS pre-alert

static const char*         NTP_SERVER_1           = "pool.ntp.org";
static const char*         NTP_SERVER_2           = "time.nist.gov";

// ================= OBJECTS & STATE =================
HardwareSerial gpsSerial(2); // Hardware UART2 on GPIO16/GPIO17
TinyGPSPlus gps;
Preferences nvs;

String idToken = "";
String refreshToken = "";
String uid = "";
String deviceId = "";
String lastActiveAlertId = "";
String lastButtonAction = "NONE";
bool directNoAuthFallback = false;

unsigned long lastTokenMs = 0;
unsigned long lastAuthAttemptMs = 0;
unsigned long lastTelemetrySyncMs = 0;
unsigned long lastLocationPushMs = 0;
unsigned long lastAutoSensorTriggerMs = 0;
unsigned long lastLedToggleMs = 0;
unsigned long lastTelemetryPrintMs = 0;
unsigned long lastVibLogMs = 0;
unsigned long lastMicLogMs = 0;
bool ledState = false;
bool ntpSynced = false;
bool bootLogged = false;
bool gpsFirstFixLogged = false;

// Push Button State Machine
bool lastRawButton = HIGH;
bool stableButtonDown = false;
unsigned long lastDebounceMs = 0;
unsigned long buttonPressStartMs = 0;
bool manualHoldTriggered = false;

// Multi-Sensor Pre-Alert State Machine
bool preAlertActive = false;
unsigned long preAlertStartMs = 0;
String pendingAutoTriggerSource = "";
String pendingAutoReason = "";

// INMP441 State
float currentMicRms = 0.0f;
float intervalPeakMicRms = 0.0f;
int micHighHits = 0;

// SW-420 ISR Counter
volatile uint32_t isrVibPulses = 0;
volatile unsigned long isrLastEdgeUs = 0;
unsigned long vibWindowStartMs = 0;
int vibWindowPulses = 0;
int intervalVibPulses = 0;

// ================= ISR & DECLARATIONS =================
void IRAM_ATTR onVibrationPulseISR() {
  unsigned long nowUs = micros();
  if (nowUs - isrLastEdgeUs > 3000UL) {
    isrVibPulses++;
    isrLastEdgeUs = nowUs;
  }
}

void setupI2SMic();
void drainGpsSerial();
float readMicAcRms();
void checkVibrationAndMicSensors();
void handlePushButton();
void triggerImmediateSos(const String& triggerSource, const String& reason);
void cancelOrMarkSafe();
void connectWiFiAndSyncTime();
bool ensureFirestoreSession();
bool signInAnonymousFirebaseAuth();
bool refreshFirebaseToken();
bool canWriteFirestore();
void attachAuthHeader(HTTPClient& http);
String getDeviceHardwareDocPath();
String getDeviceEventDocPath(const String& eventId);
String getUserAlertDocPath(const String& alertId);
bool syncHardwareTelemetryToFirestore();
bool logHardwareEventToFirestore(const String& eventType, const String& details);
bool dispatchSosToFirestore(const String& alertId, const String& triggerSource, const String& reason,
                            uint64_t epochMs, bool gpsFix, double lat, double lng, double hdop, int sats);
bool resolveAlertInFirestore(const String& alertId, uint64_t epochMs);
bool updateLiveLocationInFirestore(double lat, double lng, double accuracyMeters, uint64_t epochMs);
void queuePendingSosNvs(const String& alertId, const String& triggerSource, const String& reason,
                        uint64_t epochMs, bool gpsFix, double lat, double lng);
void flushPendingOfflineSos();
void blinkLed(int count, int onMs, int offMs);
uint64_t getEpochMillis();
String generateDeviceId();
String generateAlertId(uint64_t epochMs);
String generateEventId(uint64_t epochMs);

void setup() {
  Serial.begin(115200);
  delay(300);
  Serial.println("\n[WoShield] Booting ESP32 DevKit Companion (Passwordless Cloud Firestore)...");

  pinMode(PIN_SOS_BUTTON, INPUT_PULLUP);
  pinMode(PIN_VIBRATION_DO, INPUT);
  attachInterrupt(digitalPinToInterrupt(PIN_VIBRATION_DO), onVibrationPulseISR, RISING);
  pinMode(PIN_STATUS_LED, OUTPUT);
  digitalWrite(PIN_STATUS_LED, LOW);

  deviceId = generateDeviceId();

  nvs.begin("woshield", false);
  lastActiveAlertId = nvs.getString("lastAlert", "");
  uid = nvs.getString("uid", "");
  refreshToken = nvs.getString("refreshTok", "");

  gpsSerial.setRxBufferSize(1024);
  gpsSerial.begin(GPS_BAUD, SERIAL_8N1, PIN_GPS_RX2, PIN_GPS_TX2);
  setupI2SMic();

  blinkLed(2, 100, 100);
  connectWiFiAndSyncTime();
  if (WiFi.status() == WL_CONNECTED) {
    ensureFirestoreSession();
    if (canWriteFirestore()) {
      flushPendingOfflineSos();
      if (!bootLogged) {
        bootLogged = logHardwareEventToFirestore("BOOT_ONLINE", "ESP32 hardware initialized (" + deviceId + ").");
      }
      syncHardwareTelemetryToFirestore();
    }
  }
}

void loop() {
  drainGpsSerial();

  if (WiFi.status() != WL_CONNECTED) {
    connectWiFiAndSyncTime();
  } else if (idToken.length() == 0 && (lastAuthAttemptMs == 0 || millis() - lastAuthAttemptMs > AUTH_RETRY_COOLDOWN_MS)) {
    ensureFirestoreSession();
    if (canWriteFirestore() && !bootLogged) {
      bootLogged = logHardwareEventToFirestore("BOOT_ONLINE", "ESP32 connected to Firestore (" + deviceId + ").");
      syncHardwareTelemetryToFirestore();
    }
  } else if (idToken.length() > 0 && (millis() - lastTokenMs > TOKEN_REFRESH_MS)) {
    if (!refreshFirebaseToken()) {
      signInAnonymousFirebaseAuth();
    }
  }

  if (WiFi.status() == WL_CONNECTED && canWriteFirestore() && nvs.getBool("pendingSos", false)) {
    flushPendingOfflineSos();
  }

  handlePushButton();
  checkVibrationAndMicSensors();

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

  bool hasFix = gps.location.isValid() && gps.location.age() < 15000;
  if (WiFi.status() == WL_CONNECTED && canWriteFirestore() && hasFix) {
    if (!gpsFirstFixLogged) {
      gpsFirstFixLogged = true;
      logHardwareEventToFirestore("GPS_FIX_ACQUIRED", "Satellite coordinates locked by GPS module.");
    }
    if (millis() - lastLocationPushMs >= LOCATION_HEARTBEAT_MS) {
      lastLocationPushMs = millis();
      double accuracyM = gps.hdop.isValid() ? (gps.hdop.hdop() * 5.0) : 25.0;
      updateLiveLocationInFirestore(gps.location.lat(), gps.location.lng(), accuracyM, getEpochMillis());
    }
  }

  if (!stableButtonDown && WiFi.status() == WL_CONNECTED && canWriteFirestore() &&
      (millis() - lastTelemetrySyncMs >= TELEMETRY_SYNC_MS)) {
    lastTelemetrySyncMs = millis();
    if (syncHardwareTelemetryToFirestore()) {
      intervalPeakMicRms = currentMicRms;
      intervalVibPulses = 0;
    }
  }
}

void drainGpsSerial() {
  while (gpsSerial.available() > 0) {
    gps.encode(gpsSerial.read());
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
      stableButtonDown = true;
      buttonPressStartMs = millis();
      manualHoldTriggered = false;
    } else if (isDown && stableButtonDown && !manualHoldTriggered) {
      if ((millis() - buttonPressStartMs) >= BUTTON_SOS_HOLD_MS) {
        manualHoldTriggered = true;
        preAlertActive = false;
        lastButtonAction = "SOS_HOLD_2S";
        triggerImmediateSos("HARDWARE_BUTTON_SOS", "ESP32 safety button held for 2s.");
      }
    } else if (!isDown && stableButtonDown) {
      stableButtonDown = false;
      if (!manualHoldTriggered) {
        lastButtonAction = "SAFE_SHORT_TAP";
        cancelOrMarkSafe();
      }
    }
  }
}

void checkVibrationAndMicSensors() {
  noInterrupts();
  uint32_t newPulses = isrVibPulses;
  isrVibPulses = 0;
  interrupts();

  if (newPulses > 0) {
    intervalVibPulses += (int)newPulses;
    if (vibWindowStartMs == 0 || (millis() - vibWindowStartMs) > VIB_WINDOW_MS) {
      vibWindowStartMs = millis();
      vibWindowPulses = (int)newPulses;
    } else {
      vibWindowPulses += (int)newPulses;
    }
  } else if (vibWindowStartMs != 0 && (millis() - vibWindowStartMs) > VIB_WINDOW_MS) {
    vibWindowPulses = 0;
  }

  currentMicRms = readMicAcRms();
  if (currentMicRms > intervalPeakMicRms) {
    intervalPeakMicRms = currentMicRms;
  }
  if (currentMicRms >= MIC_RMS_THRESHOLD) {
    micHighHits++;
  } else if (micHighHits > 0) {
    micHighHits--;
  }

  if (millis() - lastTelemetryPrintMs >= 2000) {
    lastTelemetryPrintMs = millis();
    Serial.printf("[Telemetry] MicRMS=%.1f Peak=%.1f VibWin=%d GPS_Fix=%d Sats=%lu\n",
                  currentMicRms,
                  intervalPeakMicRms,
                  vibWindowPulses,
                  (gps.location.isValid() && gps.location.age() < 60000) ? 1 : 0,
                  gps.satellites.isValid() ? gps.satellites.value() : 0);
  }

  if (WiFi.status() == WL_CONNECTED && canWriteFirestore() && !stableButtonDown) {
    if (vibWindowPulses >= VIB_SPIKE_LOG_PULSES && (millis() - lastVibLogMs >= EVENT_LOG_DEBOUNCE_MS)) {
      lastVibLogMs = millis();
      logHardwareEventToFirestore("VIBRATION_SPIKE", "SW-420 vibration pulses detected: " + String(vibWindowPulses));
      syncHardwareTelemetryToFirestore();
    }
    if (currentMicRms >= MIC_SPIKE_LOG_RMS && (millis() - lastMicLogMs >= EVENT_LOG_DEBOUNCE_MS)) {
      lastMicLogMs = millis();
      logHardwareEventToFirestore("MIC_PEAK", "INMP441 loud sound RMS: " + String(currentMicRms, 1));
      syncHardwareTelemetryToFirestore();
    }
  }

  if (preAlertActive || (millis() - lastAutoSensorTriggerMs < SENSOR_COOLDOWN_MS && lastAutoSensorTriggerMs != 0)) {
    return;
  }

  bool micTriggered = (micHighHits >= MIC_SUSTAINED_HITS_REQ);
  bool vibTriggered = (vibWindowPulses >= VIB_PULSES_THRESHOLD);

  if (micTriggered || vibTriggered) {
    preAlertActive = true;
    preAlertStartMs = millis();
    if (micTriggered && vibTriggered) {
      pendingAutoTriggerSource = "HARDWARE_AUDIO_VIBRATION_SOS";
      pendingAutoReason = "ESP32 detected sustained loud audio + heavy impact vibration.";
      logHardwareEventToFirestore("PRE_ALERT_COMBINED", pendingAutoReason);
    } else if (micTriggered) {
      pendingAutoTriggerSource = "HARDWARE_AUDIO_DISTRESS";
      pendingAutoReason = "ESP32 INMP441 mic detected sustained high-volume distress sound.";
      logHardwareEventToFirestore("PRE_ALERT_AUDIO", pendingAutoReason);
    } else {
      pendingAutoTriggerSource = "HARDWARE_IMPACT_DETECTED";
      pendingAutoReason = "ESP32 SW-420 sensor detected severe repeated impact/shake.";
      logHardwareEventToFirestore("PRE_ALERT_VIBRATION", pendingAutoReason);
    }
    micHighHits = 0;
    vibWindowPulses = 0;
    syncHardwareTelemetryToFirestore();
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

  if (WiFi.status() == WL_CONNECTED && canWriteFirestore()) {
    if (!dispatchSosToFirestore(alertId, triggerSource, reason, epochMs, gpsFix, lat, lng, hdop, sats)) {
      queuePendingSosNvs(alertId, triggerSource, reason, epochMs, gpsFix, lat, lng);
    } else {
      logHardwareEventToFirestore("SOS_DISPATCHED", triggerSource + " -> " + alertId);
      syncHardwareTelemetryToFirestore();
      blinkLed(3, 120, 80);
    }
  } else {
    Serial.println("[WoShield] Offline — saving SOS in NVS Flash outbox.");
    queuePendingSosNvs(alertId, triggerSource, reason, epochMs, gpsFix, lat, lng);
  }
  digitalWrite(PIN_STATUS_LED, LOW);
}

void cancelOrMarkSafe() {
  if (preAlertActive) {
    preAlertActive = false;
    micHighHits = 0;
    vibWindowPulses = 0;
    digitalWrite(PIN_STATUS_LED, LOW);
    Serial.println("[WoShield] Pre-alert CANCELLED by short button tap (User Safe).");
    logHardwareEventToFirestore("PRE_ALERT_CANCELLED", "User cancelled sensor pre-alert via push button.");
    syncHardwareTelemetryToFirestore();
    blinkLed(1, 250, 50);
    return;
  }

  logHardwareEventToFirestore("BUTTON_SHORT_TAP_SAFE", "User pressed button short tap (Safe / Check-In).");
  if (lastActiveAlertId.length() > 0 && WiFi.status() == WL_CONNECTED && canWriteFirestore()) {
    Serial.println("[WoShield] Marking last active SOS as RESOLVED via short tap: " + lastActiveAlertId);
    if (resolveAlertInFirestore(lastActiveAlertId, getEpochMillis())) {
      lastActiveAlertId = "";
      nvs.putString("lastAlert", "");
      syncHardwareTelemetryToFirestore();
      blinkLed(4, 70, 70);
      return;
    }
  }
  syncHardwareTelemetryToFirestore();
  blinkLed(1, 120, 50);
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

bool ensureFirestoreSession() {
  lastAuthAttemptMs = millis();
  if (refreshToken.length() > 0 && refreshFirebaseToken()) {
    directNoAuthFallback = false;
    return true;
  }
  if (signInAnonymousFirebaseAuth()) {
    directNoAuthFallback = false;
    return true;
  }
  // If Anonymous Auth is not enabled yet in Firebase Console, still attempt direct REST writes
  // (works immediately when Firestore is created in Test Mode without login/email/password).
  directNoAuthFallback = true;
  Serial.println("[Auth] Proceeding with direct Firestore REST (device=" + deviceId + ").");
  return true;
}

bool signInAnonymousFirebaseAuth() {
  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;
  http.setTimeout(5000);

  String url = String("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=") + FIREBASE_WEB_API_KEY;
  if (!http.begin(client, url)) return false;
  http.addHeader("Content-Type", "application/json");

  int code = http.POST("{\"returnSecureToken\":true}");
  String resp = http.getString();
  http.end();

  if (code == 200) {
    JsonDocument doc;
    if (deserializeJson(doc, resp) == DeserializationError::Ok) {
      idToken = doc["idToken"].as<String>();
      refreshToken = doc["refreshToken"].as<String>();
      uid = doc["localId"].as<String>();
      lastTokenMs = millis();
      nvs.putString("uid", uid);
      nvs.putString("refreshTok", refreshToken);
      Serial.println("[Auth] Anonymous Firebase UID ready (no email/password): " + uid);
      return true;
    }
  }
  Serial.printf("[Auth] Anonymous sign-in skipped (HTTP %d): enable Anonymous Sign-In for secured rules.\n", code);
  return false;
}

bool refreshFirebaseToken() {
  if (refreshToken.length() == 0) return false;

  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;
  http.setTimeout(5000);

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
      if (doc["user_id"].is<const char*>()) {
        uid = doc["user_id"].as<String>();
        nvs.putString("uid", uid);
      }
      nvs.putString("refreshTok", refreshToken);
      lastTokenMs = millis();
      return true;
    }
  }
  return false;
}

bool canWriteFirestore() {
  return (idToken.length() > 0 && uid.length() > 0) || directNoAuthFallback;
}

void attachAuthHeader(HTTPClient& http) {
  if (idToken.length() > 0) {
    http.addHeader("Authorization", "Bearer " + idToken);
  }
}

String activeOwnerId() {
  return uid.length() > 0 ? uid : deviceId;
}

String docPrefixPath() {
  return String("projects/") + FIREBASE_PROJECT_ID + "/databases/(default)/documents";
}

String getDeviceHardwareDocPath() {
  if (uid.length() > 0 && !directNoAuthFallback) {
    return String("Users/") + uid + "/hardware/esp32_pendant";
  }
  return String("hardwareDevices/") + deviceId;
}

String getDeviceEventDocPath(const String& eventId) {
  if (uid.length() > 0 && !directNoAuthFallback) {
    return String("Users/") + uid + "/hardwareEvents/" + eventId;
  }
  return String("hardwareDevices/") + deviceId + "/events/" + eventId;
}

String getUserAlertDocPath(const String& alertId) {
  if (uid.length() > 0 && !directNoAuthFallback) {
    return String("Users/") + uid + "/alerts/" + alertId;
  }
  return String("hardwareDevices/") + deviceId + "/alerts/" + alertId;
}

bool syncHardwareTelemetryToFirestore() {
  if (!canWriteFirestore()) return false;
  drainGpsSerial();

  bool gpsFix = gps.location.isValid() && gps.location.age() < 60000;
  int sats = gps.satellites.isValid() ? gps.satellites.value() : 0;
  uint64_t epochMs = getEpochMillis();
  String docRel = getDeviceHardwareDocPath();

  JsonDocument doc;
  JsonObject f = doc["fields"].to<JsonObject>();
  f["ownerUid"]["stringValue"]           = activeOwnerId();
  f["deviceId"]["stringValue"]           = deviceId;
  f["online"]["booleanValue"]            = true;
  f["micRms"]["doubleValue"]             = (double)currentMicRms;
  f["micPeakRms"]["doubleValue"]         = (double)intervalPeakMicRms;
  f["micDistress"]["booleanValue"]       = (intervalPeakMicRms >= MIC_RMS_THRESHOLD);
  f["vibrationPulses"]["integerValue"]   = String(intervalVibPulses);
  f["vibrationDetected"]["booleanValue"] = (intervalVibPulses > 0);
  f["buttonState"]["stringValue"]        = stableButtonDown ? "PRESSED" : "RELEASED";
  f["lastButtonAction"]["stringValue"]   = lastButtonAction;
  f["gpsFix"]["booleanValue"]            = gpsFix;
  f["satellites"]["integerValue"]        = String(sats);
  f["locationStatus"]["stringValue"]     = gpsFix ? "GPS_LOCKED" : "NO_FIX_SEARCHING";
  if (gpsFix) {
    f["latitude"]["doubleValue"]         = gps.location.lat();
    f["longitude"]["doubleValue"]        = gps.location.lng();
    f["accuracyMeters"]["doubleValue"]   = gps.hdop.isValid() ? (gps.hdop.hdop() * 5.0) : 25.0;
  }
  f["preAlertActive"]["booleanValue"]    = preAlertActive;
  f["sosActive"]["booleanValue"]         = (lastActiveAlertId.length() > 0);
  f["wifiRssi"]["integerValue"]          = String(WiFi.RSSI());
  f["updatedAt"]["integerValue"]         = String((unsigned long long)epochMs);

  String body;
  serializeJson(doc, body);

  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;
  http.setTimeout(4000);
  String url = String("https://firestore.googleapis.com/v1/") + docPrefixPath() + "/" + docRel;
  if (!http.begin(client, url)) return false;

  http.addHeader("Content-Type", "application/json");
  attachAuthHeader(http);
  int code = http.PATCH(body);
  String resp = (code < 200 || code >= 300) ? http.getString() : "";
  http.end();

  if (code == 401 && refreshFirebaseToken()) {
    if (!http.begin(client, url)) return false;
    http.addHeader("Content-Type", "application/json");
    attachAuthHeader(http);
    code = http.PATCH(body);
    resp = (code < 200 || code >= 300) ? http.getString() : "";
    http.end();
  }

  drainGpsSerial();
  if (code >= 200 && code < 300) {
    Serial.printf("[Firestore] Hardware synced -> %s (mic=%.1f, vib=%d, gps=%d)\n",
                  docRel.c_str(), intervalPeakMicRms, intervalVibPulses, gpsFix ? 1 : 0);
    return true;
  }
  Serial.printf("[Firestore] Telemetry PATCH failed HTTP %d (if 403, enable Anonymous Auth in Firebase Console): %s\n",
                code, resp.c_str());
  return false;
}

bool logHardwareEventToFirestore(const String& eventType, const String& details) {
  if (!canWriteFirestore()) return false;
  drainGpsSerial();

  uint64_t epochMs = getEpochMillis();
  String eventId = generateEventId(epochMs);
  bool gpsFix = gps.location.isValid() && gps.location.age() < 60000;
  int sats = gps.satellites.isValid() ? gps.satellites.value() : 0;
  String docRel = getDeviceEventDocPath(eventId);

  JsonDocument doc;
  JsonObject f = doc["fields"].to<JsonObject>();
  f["eventId"]["stringValue"]            = eventId;
  f["ownerUid"]["stringValue"]           = activeOwnerId();
  f["eventType"]["stringValue"]          = eventType;
  f["details"]["stringValue"]            = details;
  f["micRms"]["doubleValue"]             = (double)currentMicRms;
  f["vibrationPulses"]["integerValue"]   = String(vibWindowPulses);
  f["gpsFix"]["booleanValue"]            = gpsFix;
  f["satellites"]["integerValue"]        = String(sats);
  if (gpsFix) {
    f["latitude"]["doubleValue"]         = gps.location.lat();
    f["longitude"]["doubleValue"]        = gps.location.lng();
  }
  f["sourceDevice"]["stringValue"]       = deviceId;
  f["timestamp"]["integerValue"]         = String((unsigned long long)epochMs);

  String body;
  serializeJson(doc, body);

  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;
  http.setTimeout(4000);
  String url = String("https://firestore.googleapis.com/v1/") + docPrefixPath() + "/" + docRel;
  if (!http.begin(client, url)) return false;

  http.addHeader("Content-Type", "application/json");
  attachAuthHeader(http);
  int code = http.PATCH(body);
  String resp = (code < 200 || code >= 300) ? http.getString() : "";
  http.end();

  drainGpsSerial();
  if (code >= 200 && code < 300) {
    Serial.println("[Firestore] Logged event " + eventType + " -> " + docRel);
    return true;
  }
  Serial.printf("[Firestore] Event PATCH failed HTTP %d: %s\n", code, resp.c_str());
  return false;
}

bool dispatchSosToFirestore(const String& alertId, const String& triggerSource, const String& reason,
                            uint64_t epochMs, bool gpsFix, double lat, double lng, double hdop, int sats) {
  if (!canWriteFirestore()) return false;

  String tsStr = String((unsigned long long)epochMs);
  String docPrefix = docPrefixPath();
  String emergencyDocName = docPrefix + "/emergencyAlerts/" + alertId;
  String userAlertDocName = docPrefix + "/" + getUserAlertDocPath(alertId);
  String owner = activeOwnerId();
  String mapUrl = gpsFix
      ? ("https://www.google.com/maps/search/?api=1&query=" + String(lat, 6) + "," + String(lng, 6))
      : "";

  JsonDocument payload;
  JsonArray writes = payload["writes"].to<JsonArray>();

  // 1) emergencyAlerts/{alertId}
  JsonObject d1 = writes.add<JsonObject>()["update"].to<JsonObject>();
  d1["name"] = emergencyDocName;
  JsonObject f1 = d1["fields"].to<JsonObject>();
  f1["alertId"]["stringValue"]           = alertId;
  f1["ownerUid"]["stringValue"]          = owner;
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
  f1["micRms"]["doubleValue"]            = (double)currentMicRms;
  f1["vibrationPulses"]["integerValue"]  = String(vibWindowPulses);
  f1["status"]["stringValue"]            = "ACTIVE";
  f1["dispatchStatus"]["stringValue"]    = "SYNCED_CLOUD";
  f1["sourceDevice"]["stringValue"]      = deviceId;
  f1["gpsFix"]["booleanValue"]           = gpsFix;
  f1["satellites"]["integerValue"]       = String(sats);

  // 2) Users/{uid}/alerts/{alertId} (or hardwareDevices/{deviceId}/alerts/{alertId})
  JsonObject d2 = writes.add<JsonObject>()["update"].to<JsonObject>();
  d2["name"] = userAlertDocName;
  JsonObject f2 = d2["fields"].to<JsonObject>();
  f2["id"]["stringValue"]                = alertId;
  f2["alertId"]["stringValue"]           = alertId;
  f2["userId"]["stringValue"]            = owner;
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
  http.setTimeout(5000);
  String url = String("https://firestore.googleapis.com/v1/") + docPrefix + ":commit";
  if (!http.begin(client, url)) return false;

  http.addHeader("Content-Type", "application/json");
  attachAuthHeader(http);
  int code = http.POST(jsonBody);
  String resp = http.getString();
  http.end();

  if (code == 401 && refreshFirebaseToken()) {
    if (!http.begin(client, url)) return false;
    http.addHeader("Content-Type", "application/json");
    attachAuthHeader(http);
    code = http.POST(jsonBody);
    resp = http.getString();
    http.end();
  }

  drainGpsSerial();
  if (code >= 200 && code < 300) {
    Serial.println("[Firestore] SOS committed atomically: " + alertId);
    return true;
  }
  Serial.printf("[Firestore] SOS Commit failed HTTP %d: %s\n", code, resp.c_str());
  return false;
}

bool resolveAlertInFirestore(const String& alertId, uint64_t epochMs) {
  if (!canWriteFirestore()) return false;

  JsonDocument doc;
  JsonObject fields = doc["fields"].to<JsonObject>();
  fields["status"]["stringValue"]      = "RESOLVED";
  fields["resolvedAt"]["integerValue"] = String((unsigned long long)epochMs);
  String body;
  serializeJson(doc, body);

  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;
  http.setTimeout(4000);
  String url = String("https://firestore.googleapis.com/v1/") + docPrefixPath() + "/" +
               getUserAlertDocPath(alertId) +
               "?updateMask.fieldPaths=status&updateMask.fieldPaths=resolvedAt";
  if (!http.begin(client, url)) return false;
  http.addHeader("Content-Type", "application/json");
  attachAuthHeader(http);
  int code = http.PATCH(body);
  http.end();
  drainGpsSerial();
  return (code >= 200 && code < 300);
}

bool updateLiveLocationInFirestore(double lat, double lng, double accuracyMeters, uint64_t epochMs) {
  String owner = activeOwnerId();
  JsonDocument doc;
  JsonObject fields = doc["fields"].to<JsonObject>();
  fields["ownerUid"]["stringValue"]       = owner;
  fields["latitude"]["doubleValue"]       = lat;
  fields["longitude"]["doubleValue"]      = lng;
  fields["accuracyMeters"]["doubleValue"] = accuracyMeters;
  fields["updatedAt"]["integerValue"]     = String((unsigned long long)epochMs);
  fields["sharingActive"]["booleanValue"] = true;
  fields["sourceDevice"]["stringValue"]   = deviceId;

  String body;
  serializeJson(doc, body);

  WiFiClientSecure client;
  client.setInsecure();
  HTTPClient http;
  http.setTimeout(4000);
  String url = String("https://firestore.googleapis.com/v1/") + docPrefixPath() + "/LiveLocations/" + owner;
  if (!http.begin(client, url)) return false;
  http.addHeader("Content-Type", "application/json");
  attachAuthHeader(http);
  int code = http.PATCH(body);
  http.end();
  drainGpsSerial();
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

String generateDeviceId() {
  uint64_t mac = ESP.getEfuseMac();
  char buf[24];
  snprintf(buf, sizeof(buf), "esp_%06llX", (unsigned long long)(mac & 0xFFFFFFULL));
  return String(buf);
}

String generateAlertId(uint64_t epochMs) {
  uint64_t mac = ESP.getEfuseMac();
  char buf[48];
  snprintf(buf, sizeof(buf), "esp_%04X_%llu", (uint16_t)(mac & 0xFFFF), (unsigned long long)epochMs);
  return String(buf);
}

String generateEventId(uint64_t epochMs) {
  static uint16_t seq = 0;
  seq++;
  char buf[48];
  snprintf(buf, sizeof(buf), "evt_%llu_%u", (unsigned long long)epochMs, (unsigned)seq);
  return String(buf);
}
