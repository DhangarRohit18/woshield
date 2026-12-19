# WoShield ESP32 DevKit Companion — Connections & Cloud Firestore Setup

Firmware & wiring guide for **ESP32 DevKit V1 (30-pin or 38-pin ESP-WROOM-32)** connected to:
- **INMP441** I2S MEMS Microphone
- **UART GPS Module** (NEO-6M / Quectel L76K)
- **SW-420** Digital Vibration Sensor Module
- **1 Push Button** (Hold `>= 2s` = Immediate SOS; Short Tap = Safe / Cancel 5s pre-alert)
- Backend: **Cloud Firestore** (`woshield-48a63`)

---

## 1. Exact Pin Wiring Table (Safe across 30-pin & 38-pin DevKit V1)

> **Safety Check:** Every chosen GPIO avoids boot-strapping/flash pins (`GPIO0`, `GPIO2` output-only LED, `GPIO5`, `GPIO12`, `GPIO15`, `GPIO6..11`) and avoids USB UART0 (`GPIO1`/`GPIO3`).

### A. INMP441 I2S Microphone (**3.3 V ONLY**)
| INMP441 Pin | ESP32 Pin | Notes |
|---|---|---|
| `VDD` | **`3V3`** | **Never connect to `VIN` (5 V)** — 3.3 V max |
| `GND` | **`GND`** | Common ground |
| `L/R` | **`GND`** | Selects **Left I2S channel** (must not float!) |
| `WS` | **`GPIO 25`** | I2S Word Select (`LRCLK`) |
| `SCK` | **`GPIO 26`** | I2S Bit Clock (`BCLK`) |
| `SD` | **`GPIO 33`** | I2S Serial Data (`DOUT`) |

### B. UART GPS Module (NEO-6M / Quectel L76K)
| GPS Pin | ESP32 Pin | Notes |
|---|---|---|
| `VCC` | **`VIN`** *(for GY-NEO6MV2 5 V regulator)* or **`3V3`** *(for 3.3 V L76K)* | Check module voltage label first! Signal lines remain 3.3 V TTL |
| `GND` | **`GND`** | Common ground |
| `TX` | **`GPIO 16`** (`RX2`) | Crossover: GPS `TX` -> ESP32 `RX2` |
| `RX` | **`GPIO 17`** (`TX2`) | Crossover: GPS `RX` -> ESP32 `TX2` |

### C. SW-420 Digital Vibration Sensor Module
| SW-420 Pin | ESP32 Pin | Notes |
|---|---|---|
| `VCC` | **`3V3`** | Power at `3V3` so `DO` output stays safe at `3.3 V` |
| `GND` | **`GND`** | Common ground |
| `DO` | **`GPIO 27`** | Digital vibration pulse output |

### D. Single Tactile Push Button (No external resistor required)
| Button Pin | ESP32 Pin | Notes |
|---|---|---|
| Terminal 1 | **`GPIO 32`** | Uses internal `INPUT_PULLUP` |
| Terminal 2 | **`GND`** | Active LOW when pressed |

---

## 2. ASCII Wiring Diagram

```text
                    +-------------------------------+
                    |    ESP32 DevKit V1 (30/38p)   |
                    |                               |
 INMP441 MIC        |                               |        SW-420 VIBRATION
   VDD ------------>| 3V3                       3V3 |<------------ VCC
   GND ------------>| GND                       GND |<------------ GND
   L/R ---(tie GND) |                           G27 |<------------ DO
   WS  ------------>| G25                           |
   SCK ------------>| G26                           |        GPS (NEO-6M / L76K)
   SD  ------------>| G33                  RX2 (G16)|<------------ TX
                    |                      TX2 (G17)|------------> RX
 PUSH BUTTON (1x)   |                   VIN / 3V3*  |------------> VCC (*check module)
   Pin A ---------->| G32                       GND |------------> GND
   Pin B ---------->| GND                           |
                    |                        LED G2 | (Onboard Status LED)
                    +-------------------------------+
```

---

## 3. Cloud Firestore Data Destinations (`woshield-48a63`)
Every sensor reading and trigger flows directly into **Cloud Firestore**:
1. **`Users/{uid}/hardware/esp32_pendant`** *(updated every 5 s + on sensor/button events)*:
   - Live `micRms`, `micPeakRms`, `micDistress` (`INMP441`)
   - Live `vibrationPulses`, `vibrationDetected` (`SW-420` hardware interrupt counter)
   - Live `buttonState`, `lastButtonAction` (`Push Button`)
   - Live `gpsFix`, `satellites`, `locationStatus`, and `latitude`/`longitude`/`accuracyMeters` when locked (`GPS`)
   - Device `online`, `wifiRssi`, `preAlertActive`, `sosActive`, `updatedAt`
2. **`Users/{uid}/hardwareEvents/{eventId}`**:
   - Discrete event trail: `BOOT_ONLINE`, `MIC_PEAK`, `VIBRATION_SPIKE`, `BUTTON_SHORT_TAP_SAFE`, `GPS_FIX_ACQUIRED`, `PRE_ALERT_*`, `PRE_ALERT_CANCELLED`, `SOS_DISPATCHED`.
3. **`LiveLocations/{uid}`**:
   - Updated every 15 s whenever GPS has a valid satellite fix (`latitude`, `longitude`, `accuracyMeters`, `updatedAt`).
4. **`emergencyAlerts/{alertId}` & `Users/{uid}/alerts/{alertId}`**:
   - Atomically committed via Firestore REST `:commit` on SOS (immediately triggering Cloud Function `fanoutSosToFamilyCircle` + appearing in Android `SOSLogActivity`).

### Trigger Behavior & Calibration
- **Hold Push Button (`>= 2 s`)**: Immediately dispatches `HARDWARE_BUTTON_SOS` to Cloud Firestore (`emergencyAlerts/{alertId}` and `Users/{uid}/alerts/{alertId}`). Never delayed waiting for GPS.
- **Short Tap (`< 0.8 s`)**:
  - During the **5-second fast-blinking pre-alert**: cancels false alarms immediately (e.g., accidental drop).
  - After an SOS was dispatched: updates that alert in `Users/{uid}/alerts/{alertId}` to `status: "RESOLVED"`.
- **INMP441 + SW-420 Auto Detection**:
  - Moderate audio (`MIC_SPIKE_LOG_RMS = 1200`) or vibration (`VIB_SPIKE_LOG_PULSES = 3`) is logged immediately into `Users/{uid}/hardwareEvents` + `Users/{uid}/hardware/esp32_pendant`.
  - Sustained high volume (`MIC_RMS_THRESHOLD = 3200.0` across 4 DMA frames) or severe vibration bursts (`VIB_PULSES_THRESHOLD = 14` edges in 2 s) enters a 5-second cancellable pre-alert before auto-dispatching SOS.
  - Open Serial Monitor at **`115200` baud** to view live `[Telemetry] MicRMS=... Peak=... VibWin=... GPS_Fix=...` and `[Firestore] Hardware telemetry synced` confirmations.

---

## 4. Flashing Instructions (Arduino IDE — No Email or Password Required)
1. Install **ArduinoJson** (**v7.x**) and **TinyGPSPlus** via **Sketch -> Include Library -> Manage Libraries**.
2. Wi-Fi (`WIFI_SSID` / `WIFI_PASSWORD`) and Firebase (`woshield-48a63`) constants are defined directly at the top of `woshield_pendant.ino` (no separate `secrets.h` file or user email/password required). See `secrets.example.h` if you prefer splitting credentials later.
3. Select **Tools -> Board -> esp32 -> DOIT ESP32 DEVKIT V1** (or **ESP32 Dev Module**), upload speed `115200` / `921600`, and click **Upload**.
4. Authentication behavior:
   - If you deployed `firestore.rules`, enable **Authentication -> Sign-in method -> Anonymous** in Firebase Console (`woshield-48a63`): the ESP32 automatically obtains and persists an anonymous UID in NVS Flash without asking for email or password.
   - If Firestore is in Test Mode without Anonymous Sign-In enabled yet, the firmware writes telemetry directly under `hardwareDevices/{deviceId}`.
