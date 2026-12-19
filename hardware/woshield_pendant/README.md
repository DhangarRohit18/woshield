# WoShield Smart Safety Pendant — ESP32-S3 + Cloud Firestore

Hardware companion firmware matching **WoShield.pdf** (`XIAO ESP32S3` + `L76K GNSS` + `INMP441 I2S Mic` + `402030 LiPo` + `Tactile SOS Button` + `Haptic Vibration Motor`).

## 1. Bill of Materials
| Component | Specification / Notes |
|---|---|
| MCU | Seeed Studio **XIAO ESP32S3** (2.4 GHz Wi-Fi / BLE, onboard SGM40567 ~110 mA LiPo charger) |
| GNSS | **Quectel L76K** (or Quectel L89HA) Multi-GNSS 3.3 V UART module (`9600 bps`) |
| Microphone | **INMP441** Omnidirectional I2S MEMS Mic (`3.3 V` only) |
| Battery | `402030` 3.7 V `~250 mAh` LiPo wired to bottom `BAT+` / `BAT-` pads (verify JST/pad polarity before connecting) |
| SOS Trigger | Tactile momentary switch + internal `INPUT_PULLUP` (`2 s` continuous hold required) |
| Haptic Alert | Coin vibration motor driven via **NPN / N-MOSFET + 220 Ω gate/base resistor + 1N4148 flyback diode** |
| Status Indicator | 3 mm LED + `220 Ω` series resistor |

## 2. XIAO ESP32S3 Pin Map & Wiring
> **Important:** Do **not** wire sensors to **`D2` (`GPIO3`)** — `GPIO3` is a JTAG/boot strapping pin on XIAO ESP32S3.

| XIAO Pin | ESP32-S3 GPIO | Connected Module Pin | Electrical / Notes |
|---|---|---|---|
| `D0` | `GPIO1` | SOS Tactile Button -> `GND` | Active LOW (`INPUT_PULLUP`) |
| `D1` | `GPIO2` | Motor Driver Gate/Base (via `220 Ω`) | Motor + **1N4148 flyback diode** across motor leads |
| `D2` | `GPIO3` | *Unconnected* | Strapping/JTAG pin — leave free |
| `D3` | `GPIO4` | INMP441 `WS` | I2S Word Select (LRCLK) |
| `D4` | `GPIO5` | INMP441 `SCK` | I2S Bit Clock (BCLK) |
| `D5` | `GPIO6` | INMP441 `SD` | I2S Serial Data; tie INMP441 `L/R` -> `GND` |
| `D6` | `GPIO43` | L76K `RX` | UART1 TX (enable **USB CDC On Boot** in Arduino IDE) |
| `D7` | `GPIO44` | L76K `TX` | UART1 RX (`9600 bps`) |
| `D10` | `GPIO9` | Status LED (+) -> `220 Ω` -> `GND` | Illuminates during SOS dispatch |
| `3V3` / `GND` | Power rails | INMP441 `VDD` & L76K `VCC` / `GND` | Common ground across all boards |
| `BAT+` / `BAT-` | Bottom pads | 402030 LiPo 3.7 V cell | Charged via USB-C at ~110 mA |

## 3. Cloud Firestore Integration (`woshield-bc86f`)
1. Copy `secrets.example.h` to `secrets.h` (already listed in `.gitignore`).
2. Fill in `WIFI_SSID`, `WIFI_PASSWORD`, and your signed-in WoShield email/password (`WOSHIELD_USER_EMAIL` / `WOSHIELD_USER_PASSWORD`). `FIREBASE_PROJECT_ID` (`woshield-bc86f`) and `FIREBASE_WEB_API_KEY` are pre-filled from `app/google-services.json`.
3. Install Arduino libraries:
   - **ArduinoJson** (v6.21+ / v7.x)
   - **TinyGPSPlus**
4. Set Arduino IDE Board to **XIAO_ESP32S3** with **USB CDC On Boot: Enabled**.
5. On a 2-second SOS button hold, the pendant:
   - Authenticates via Firebase Identity Toolkit REST API (`idToken`).
   - Atomically commits BOTH `emergencyAlerts/{alertId}` (which triggers Cloud Function `fanoutSosToFamilyCircle` + FCM pushes) AND `Users/{uid}/alerts/{alertId}` via Firestore REST `:commit`.
   - If Wi-Fi is unavailable, stores the SOS event in **ESP32 NVS Flash (`Preferences`)** and retries automatically once Wi-Fi reconnects.
