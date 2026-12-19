# WoShield — Unified Personal Safety, Emergency Response & Community Protection Ecosystem

**WoShield** is a native Java 8 Android XML safety application integrating deterministic journey intelligence, multi-trigger non-blocking SOS dispatch with Room/WorkManager offline durability, Suraksha Voice AI threat detection, NightShift safe-haven planning, Family Guardian Circle consent management, Privacy Center controls, community hazard moderation, and AI safety guidance.

---

## Project Architecture & Technology Stack

- **Language & UI**: Native Java 8, Android XML layouts, AndroidX, Material Components 3 (`Theme.WoShield` white `#FFFFFF` surface + Royal Violet `#6D4AFF` primary accent).
- **Build & Target SDK**: AGP 8.1.4, `compileSdk 34`, `targetSdk 34`, `minSdk 24`.
- **Local Persistence & Background Sync**: Room `2.6.1` (`WoShieldDatabase` — `PendingEmergencyDao`, `ReplayGuardDao`, `SafetyAuditLogDao`), WorkManager `2.9.0` (`EmergencyOutboxSyncWorker`).
- **Backend & Cloud**: Firebase BOM `35.1.0` (Firebase Authentication `25.0.0`, Cloud Firestore `27.1.0`, Firebase Storage `23.0.0`, Firebase Cloud Messaging `26.0.1`) and Node 18 Cloud Functions (`functions/index.js`).
- **Companion Hardware**: ESP32 DevKit V1 (`ESP-WROOM-32`) companion (`hardware/woshield_pendant/woshield_pendant.ino`) integrating INMP441 I2S MEMS microphone, UART GPS (`NEO-6M` / `L76K`), `SW-420` digital vibration sensor, single push button (hold 2 s SOS / short tap Safe-Cancel), passwordless Firebase Anonymous Auth (with Test-Mode device-path fallback), NVS offline SOS outbox, and Cloud Firestore REST streaming.
- **Maps & Location**: Google Play Services Maps `18.2.0`, Location `21.2.0`, Google Places `3.3.0`, plus hybrid Leaflet web radar (`nightshift_leaflet_map.html`) and custom vector fallback (`OfflineNightMapView`).
- **Networking & Media**: Retrofit `2.9.0`, OkHttp logging interceptor `4.9.3`, Gson `2.10.1`, Glide `4.12.0`, Cloudinary Android SDK `2.3.1` (optional unsigned preset upload).

See [UNIFIED_ARCHITECTURE.md](file:///c:/Users/user/AndroidStudioProjects/Woshield/woshield2%20-%20Copy/UNIFIED_ARCHITECTURE.md) for package diagrams and single-authoritative-service contracts via `ServiceLocator`.

---

## Implemented Modules & Features

1. **Emergency Core (`emergency/`)**:
   - Single authoritative `EmergencyDispatcher` unifying hold-to-SOS, 3x power-button trigger (`PowerButtonService`), accelerometer shake (`ShakeDetector`), countdown siren expiration (`BuzzerTimerService`), Voice AI distress (`SurakshaService`), chatbot quick SOS (`ChatBotActivity`), Smart Check-In escalation (`SmartCheckInManager`), and login/signup emergency triggers.
   - Dispatches immediately without waiting for AI inference, audio/video upload, or map routing.
   - Generates unique collision-resistant alert IDs (`AlertIdGenerator`), prevents burst duplicates without suppressing Manual SOS (`DuplicateAlertSuppressor`), sends multipart SMS (`SmsHelper` + `SmsStatusReceiver` tracking `SENT` vs `DELIVERED` vs `FAILED`), persists events in Room (`PendingEmergencyDao`), and syncs idempotently via WorkManager (`EmergencyOutboxSyncWorker`).
   - Supports missing GPS (`Unavailable`) and offline states with local SMS + local UDP/BLE packet transmission (`OfflineMeshSosManager` + `MeshPacketValidator`).
2. **Suraksha Voice AI & Evidence (`voice/`)**:
   - `SurakshaVoiceAI` + `VoiceThreatEngine` classify emergency distress, physical assault, kidnapping, and abuse phrases with configurable phrase lists, sensitivity (`VoiceProtectionConfig`), and confidence/explanation results.
   - Optional audio (`AudioEvidenceRecorder`) and camera/microphone (`VideoRecordingService`) capture require explicit consent (`evidence_recording_consent`), runtime OS permissions, and active foreground notifications; manual SOS always takes priority.
3. **Safety Intelligence Engine (`intelligence/`)**:
   - Deterministic rules engine (`SafetyIntelligenceEngine`, bridged via `UnifiedSafetyIntelligenceEngine`) implementing non-downgrading emergency priority (`OUTCOME_EMERGENCY_ACTIVE` on explicit SOS or missed check-in), GPS availability/staleness detection, GPS accuracy jitter filtering, sustained 3-sample corridor deviation confirmation, arrival delay grace periods, and warning deduplication.
4. **NightShift Navigator**:
   - `NightPlanActivity`, `NightPlanEngine`, `NightSafetyAiModel`, `NightOwlMathematicalRouter`, `NightOwlCsvRepository`, and `OfflineNightMapView` plan night commutes using actual permission-granted GPS and user-selected destinations (`null` when unresolved, with zero synthetic default origin fallback).
   - Safe places (`NightOwlRecord`, `SafePlace`, `NearbySafePlace`) carry verification status (`VERIFIED`, `PROBABLE`, `OUTDATED`, `UNVERIFIED`), `sourceUrl`, `lastVerifiedAt`, operating hours, contact details, and expiry metadata.
5. **Walk With Me & Smart Check-In (`checkin/`)**:
   - Authenticated temporary live location sharing (`WalkWithMeActivity`) with time-bounded `SharingSession` lifecycle, atomic `CheckInRepository` state transitions, `CheckInScheduler` alarms, and `SmartCheckInManager` escalation.
6. **Family Guardian Circle (`family/`)**:
   - Consent-based email invitations (`CircleInvitation`), per-member granular `CirclePermissions` (live location, status, SOS alerts, check-ins, journeys) with expiration timestamps checked via `PermissionValidator`, real-time ward monitoring (`FamilyDashboardActivity`), alert acknowledgement (`FamilyAlertRepository`), and instant two-way revocation.
7. **Community Safety Network (`community/`)**:
   - `CommunityReportRepository`, `BookActivity`, and `Nearby_Safe` provide authenticated danger-zone reporting with masked reporter aliases, 150m duplicate suppression, report TTL expiry, offline semantic CSV search (`OfflineSemanticSearchEngine`), and `NearbySosAlertActivity` for validated local mesh packets.
8. **Privacy Center (`PrivacyCenterActivity`, `PrivacyRepository`, `SafetyAuditLogDao`)**:
   - Manage member permissions, create or revoke temporary sharing sessions, stop all active location sharing, clear local cached audio evidence, and review expiring privacy activity logs.
9. **Safety Companion**:
   - `ChatBotActivity` + `GroqSafetyService` (Groq REST API or Firebase Cloud Function `safetyCompanionProxy` + deterministic offline helpline/safety guidance), `Helpline` direct dialer (`112`, `100`, `108`, `101`, `1091`, `1098`, `14567`, `1930`), `SecuritySuggestionsActivity`, and discreet `FakeCallActivity` / `IncomingCallActivity`.
10. **Admin Governance (`admin/`)**:
    - `AdminDashboard`, `DangerZoneApprovalActivity`, and `AdminModerationService` moderate community danger-zone submissions (`pending` -> `approved` / `rejected`), verify public safe places, and view aggregate counts without opening private user location history or media evidence.

---

## Primary App Navigation (5 Tabs)

Shared `BottomNavController` binds one cohesive navigation bar across all five primary screens (`res/menu/bottom_nav_menu.xml`):
1. **Home** (`HomePage`) — Hold/tap SOS, Safety Intelligence status card, active check-in status, Voice Shield switch, quick safety tools, trusted contact counter, and SOS log access.
2. **Journey** (`NightPlanActivity`) — NightShift radar, ETA monitoring, and route guidance, with quick access to `RoutineActivity`, `MapsActivity`, `WalkWithMeActivity`, and `SmartCheckInActivity`.
3. **Family Circle** (`FamilyDashboardActivity`) — Guardian dashboard, invitations, active alerts, and member permissions.
4. **Community** (`Nearby_Safe`) — Offline/online safe-haven discovery, community hazard overlays, and hazard reporting.
5. **Profile** (`ProfileActivity`) — Authenticated profile details and gateway to `PrivacyCenterActivity`.

---

## Firebase & API Configuration

### Firebase Project Setup (`woshield-48a63`)
1. `app/google-services.json` is pinned to Firebase project **`woshield-48a63`** (`woshield-48a63.firebasestorage.app`). Enable **Cloud Firestore** (`(default)` database) and **Firebase Authentication** (Email/Password) in the `woshield-48a63` Firebase Console.
2. Deploy security rules, indexes, and backend functions using Firebase CLI:
   - `firestore.rules` (Cloud Firestore rules with default-deny root, UID ownership, `request.auth.token.admin == true` governance checks, guardian permission verification under `circle_members/{ownerUid}/members/{guardianUid}`, and coordinate bounds validation)
   - `firestore.indexes.json` (composite query indexes for `emergencyAlerts`, `invitations`, `DangerZones`, `communityReports`, `checkIns`, `sharing_sessions`, `privacy_logs`, and `safety_decisions`)
   - `storage.rules` (owner-scoped `evidence/{uid}/*` capped at 25 MB; `ProfilePictures/{uid}.jpg` capped at 5 MB)
   - `functions/index.js` (`fanoutSosToFamilyCircle`, `escalateOverdueCheckIns`, `setAdminRole`, `safetyCompanionProxy`)
   - Detailed schema reference: [FIREBASE_SCHEMA.md](file:///c:/Users/user/AndroidStudioProjects/Woshield/woshield2%20-%20Copy/FIREBASE_SCHEMA.md)
   - ESP32-S3 hardware setup & wiring: [hardware/woshield_pendant/README.md](file:///c:/Users/user/AndroidStudioProjects/Woshield/woshield2%20-%20Copy/hardware/woshield_pendant/README.md)

### Local Build Configuration (`local.properties`, Never Committed)
Add optional configuration properties in `local.properties`:
```properties
sdk.dir=C:\\Users\\<user>\\AppData\\Local\\Android\\Sdk
MAPS_API_KEY=<your-restricted-android-maps-key>
AI_PROXY_BASE_URL=https://<region>-woshield-48a63.cloudfunctions.net/safetyCompanionProxy/
# Optional local development keys only (prefer Firebase Cloud Functions proxy in production):
GROQ_API_KEY=
OPENAI_API_KEY=
CLOUDINARY_CLOUD_NAME=
CLOUDINARY_UPLOAD_PRESET=
```
For release builds, configure an uncommitted `keystore.properties` at the repository root (already excluded by `.gitignore`).

---

## Build & Testing Instructions (Windows PowerShell / JDK 17)

```powershell
# Compile debug + run all 50 JVM unit tests
$env:JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot"
.\gradlew.bat testDebugUnitTest --no-daemon

# Validate manifest merge + compile androidTest + run Android Lint
.\gradlew.bat processDebugMainManifest compileDebugAndroidTestJavaWithJavac lintDebug --no-daemon

# Execute instrumented Room/DAO/CSV tests against a booted Android emulator or device
.\gradlew.bat connectedDebugAndroidTest --no-daemon
```

Full executed results and verification details are documented in [TESTING_REPORT.md](file:///c:/Users/user/AndroidStudioProjects/Woshield/woshield2%20-%20Copy/TESTING_REPORT.md) and [SECURITY_AUDIT.md](file:///c:/Users/user/AndroidStudioProjects/Woshield/woshield2%20-%20Copy/SECURITY_AUDIT.md).

---

## Declared Runtime Permissions Overview

| Permission Group | Rationale |
|---|---|
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION` | Emergency SOS coordinates, Walk With Me sharing sessions, NightShift navigation, and corridor intelligence monitoring. |
| `SEND_SMS`, `RECEIVE_SMS`, `READ_CONTACTS`, `READ_PHONE_STATE` | Sending offline distress SMS to validated emergency contacts and tracking `SENT` / `DELIVERED` carrier statuses (`READ_CONTACTS` for contact picker). |
| `RECORD_AUDIO`, `CAMERA` | Consent-gated Voice AI distress detection (`SurakshaService`), post-SOS audio clip capture, and power-button triggered video evidence (`VideoRecordingService`). |
| `BLUETOOTH_*`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_*` | Nearby offline emergency packet broadcast and reception (`OfflineMeshSosManager`). |
| `FOREGROUND_SERVICE_*`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `WAKE_LOCK` | Visible foreground monitoring indicators, Smart Check-In/Siren alarm scheduling, and FCM/SOS alerts. |

---

## Known Limitations & Hardware Constraints

1. **Physical Hardware Requirements**: Cellular SMS carrier delivery, physical power-button 3-tap triggers while screen-off, hardware accelerometer shake, and real multi-device BLE advertising/Wi-Fi subnet broadcasts require physical Android devices on the same LAN/proximity range and cannot be fully verified without multiple physical phones.
2. **Offline Mesh Scope**: `OfflineMeshSosManager` supports same-subnet UDP IPv4/multicast broadcast and BLE packet payloads within radio range, not global delay-tolerant mesh routing across unconnected cells.
3. **Firebase Rules & Cloud Functions Deployment**: Cloud Firestore rules (`firestore.rules`), composite indexes (`firestore.indexes.json`), Storage rules (`storage.rules`), and Cloud Functions (`functions/index.js`) were validated locally; deploying `functions/` requires a configured Firebase Blaze project (`woshield-48a63`).
4. **Offline Safe-Haven Dataset Verification**: Bundled CSV records (`assets/nightowl_seed_records.csv`) largely carry `unknown` or `probable` statuses without live hours APIs; unverified entries are intentionally surfaced as `UNVERIFIED` or `PROBABLE` rather than promoted as open/verified.
