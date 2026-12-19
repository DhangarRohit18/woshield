# WoShield Unified Integration Changelog (`MERGE_CHANGELOG.md`)

Chronological integration log on branch `integration/woshield-unified` (branched from `origin/main` at `5c9e7905`, preserving `main` and `empowher-ui-sms-update` at `72539580` intact).

---

## Commit Summary (Base -> Current HEAD)

### 1. `924dcb2` — Phase 1: Codebase Audit & Git Hygiene
- Added comprehensive file-by-file `MERGE_AUDIT.md` covering all 33 `main`-only, 56 `empowher`-only, 85 modified, and 151 shared files.
- Hardened `.gitignore` and `app/.gitignore` to exclude keystores, `keystore.properties`, and APK outputs.

### 2. `a4ecf5e` — Phase 2 (Part 1): Dependencies, Manifest Foundations & Obsolete Cleanup
- Deleted unused legacy stubs and SambaNova classes (`AudioThreatDetector`, `BackgroundVoiceService`, `ContactsActivity`, `GeofenceBroadcastReceiver`, `WebViewActivity`, `SambaNova*`, dead layouts/drawables).
- Upgraded `app/build.gradle`: preserved `firebase-messaging:23.4.1` and `places:3.3.0`; added **Room 2.6.1**, **WorkManager 2.9.0**, **SwipeRefreshLayout 1.1.0**, and `BuildConfig` / `MAPS_API_KEY` externalization from `local.properties`; dropped unused Facebook login SDK.
- Retained Groq AI client files (`GroqApiService`, `GroqChatRequest`, `GroqChatResponse`, `GroqSafetyService`) and hardened `proguard-rules.pro`.

### 3. `8d95fb1` — Phase 2 (Part 2): Unified Resources, Theme Tokens, Assets & Manifest Declarations
- Unified `values/colors.xml` (`woshield_bg = #FFFFFF`, `royal_violet = #6D4AFF`) and `values/themes.xml` (`Theme.WoShield` light Material 3 base + alias mappings).
- Consolidated 5-tab `menu/bottom_nav_menu.xml` (`Home`, `Journey`, `Family Circle`, `Community`, `Profile`).
- Added Leaflet JS/CSS/HTML and `nightowl_seed_records.csv` assets plus drawables/layouts (`activity_helpline`, `activity_maps`, NightShift, Nearby SOS, Fake Call).
- Added `<provider>` for `FileProvider`, `NightPlanActivity`, `NearbySosAlertActivity`, `IncomingCallActivity`, `SmsStatusReceiver`, BLE/Wi-Fi permissions, explicit `foregroundServiceType` attributes, and set `BuzzerActivity` `exported="false"`.

### 4. `d9b0332` — Phase 2 (Part 3): Import `empowher-ui-sms-update` Feature Modules
- Integrated 48 feature classes and unit tests covering NightShift Navigator, offline emergency dispatch & Wi-Fi/BLE mesh, multipart SMS + `SmsStatusReceiver`, `AudioEvidenceRecorder`, `IncomingCallActivity`, and 5 JUnit test suites (`StaticLoginHelper` omitted).

### 5. `48bae7e` — Phase 2 (Part 4): Resolve Branch Conflicts Across Overlapping Classes
- Merged 14 overlapping files: restored `origin/main` `SafetyDecisionRepository` + `HomePage` safety intelligence/check-in UX, consent-based `FamilyCircleRepository`/`FamilyDashboardActivity`, non-static `LoginActivity`/`SignupActivity`, `MapsActivity`, `EmergencyHelper`, `BuzzerTimerService`, `SurakshaService`/`SurakshaVoiceAI`, `AdminDashboard`, and debug-only `DemoDataSeeder`.

### 6. `e77ce99` — Phase 3/4/6: Modular Architecture, Durable Room Outbox & Voice/AI Services
- Created clean package abstractions: `core/` (`ServiceLocator`, `UnifiedLocationManager`, `AppExecutors`, `ResultCallback`), `auth/` (`AuthService`, `FirebaseAuthService`, `UserSessionManager`, `PermissionValidator`), `data/local/` (`WoShieldDatabase`, Room DAOs & entities + exported schema `app/schemas/.../1.json`), `emergency/` (`EmergencyDispatcher`, `EmergencyDispatchService`, `EmergencyOutboxSyncWorker`, `DuplicateAlertSuppressor`, `AlertIdGenerator`, `MeshPacketValidator`), `voice/` (`VoiceThreatEngine`, `VoiceProtectionConfig`, `VoicePredictionResult`), `intelligence/` (`UnifiedSafetyIntelligenceEngine`, `SafetyDecisionService`), `checkin/` (`CheckInService`, `SmartCheckInManager`), `family/` (`FamilyAuthorizationService`, `FirebaseFamilyAuthorizationService`), `community/` (`CommunityReportRepository`), `admin/` (`AdminModerationService`), `notifications/` (`WoShieldFirebaseMessagingService`), and `ui/components/` (`BottomNavController`).
- Eliminated blocking pre-SOS Cloudinary/audio wait paths in `HomePage`, `EmergencyHelper`, `PowerButtonService`, `BuzzerTimerService`, and `SurakshaService` so all triggers dispatch immediately via `EmergencyDispatcher`.
- Fixed `VideoRecordingService` main-thread `Thread.sleep(10000)` ANR bug.
- Updated `backup_rules.xml` & `data_extraction_rules.xml` to exclude session preferences and `woshield_local.db`.

### 7. `5f53df8` — Phase 3 Module 4: NightShift Data Honesty & Navigation Integration
- Extended `NightOwlRecord`, `SafePlace`, and `NearbySafePlace` with verification provenance fields (`sourceUrl`, `lastVerifiedAt`, `expiresAt`, `operatingHours`, `contactDetails`, `isSynthetic`, `coordinatePrecision`, `coordinateNote`, `verificationStatus`).
- Upgraded `NightOwlCsvRepository` to parse all 16 columns accurately instead of promoting unsourced/synthetic CSV entries to verified.
- Removed hardcoded Nagpur/Pune default user coordinates and fabricated route telemetry from `NightPlanActivity`, `NightPlanEngine`, `NightOwlMathematicalRouter`, `OfflineNightMapView`, `RoadMapAdapter`, `Nearby_Safe`, `MapsActivity`, and `MovementTrailTracker`.
- Wired `ChatBotActivity` quick-SOS control directly to `EmergencyDispatcher` and authenticated session checks to `WalkWithMeActivity`.

### 8. `7290c66` — Phase 5: Firebase Security Rules, Schema & Cloud Functions
- Authored `database.rules.json`, `storage.rules`, `firebase.json`, `FIREBASE_SCHEMA.md`, and Cloud Functions (`functions/package.json`, `functions/index.js`: `fanoutSosToFamilyCircle`, `escalateOverdueCheckIns`, `setAdminRole`, `safetyCompanionProxy`).

### 9. `9100924` — Phase 7: Security Hardening & Residual Secret/Mock Cleanup
- Replaced remaining `DemoDataSeeder.DEMO_UID` UI fallbacks in `HomePage` & `ProfileActivity` with `SessionManager.resolveUid`, removed fake Toast OTP simulation from `ProfileActivity`, masked raw phone digits in `SmsHelper` logs, removed hardcoded contact/location placeholders in `activity_nearby_sos_alert.xml`, `FakeCallActivity`, `activity_incoming_call.xml`, and `IncomingCallActivity`, and removed synthetic POI generation & default Nagpur markers from `nightshift_leaflet_map.html`.

### 10. `52cf1df` — Phase 8: Cohesive Light Material 3 UI & 5-Tab Bottom Navigation
- Unified `activity_night_plan.xml`, `activity_family_dashboard.xml`, `activity_profile.xml`, and `activity_nearby_safe.xml` onto WoShield's `#FFFFFF` + `#6D4AFF` Royal Violet theme and bound `BottomNavController` across all 5 primary navigation tabs (`Home`, `Journey`, `Family Circle`, `Community`, `Profile`).
- Updated `NearbySafePlaceAdapter` and `SafePlaceAdapter` to surface explicit `VERIFIED` vs `UNVERIFIED` metadata rather than defaulting unlabeled places to verified.

### 11. `a4f497d` — Phase 9: 18-Flow Test Expansion & Zero-Error Android Lint Resolution
- Fixed deterministic time evaluation (`CirclePermissions.*At(nowMs)`) in `PermissionValidator` and offline JVM behavior in `NightOwlMathematicalRouter` & Gson-backed `MeshPacketValidator`.
- Fixed all 6 Android Lint errors (`OfflineMeshSosManager.promptTurnOnBluetooth` permission/exception guard and `app:showAsAction` namespace in `home_menu.xml`).
- Added `EmergencyReliabilityTest`, `FamilyAndPrivacySecurityTest`, `NightShiftAndSafePlaceTest`, and Room instrumented `WoShieldOutboxInstrumentedTest`, bringing verified JUnit unit coverage to 50 passing tests with 0 failures and 0 Android Lint errors.

### 12. Cloud Firestore Migration & ESP32-S3 Hardware Companion Firmware
- **Full-Stack Cloud Firestore Migration**: Replaced `firebase-database` with Firebase BOM `35.1.0` (`firebase-auth`, `firebase-firestore`, `firebase-storage`, `firebase-messaging`) and `guava:33.6.0-android` in `app/build.gradle`; updated `app/proguard-rules.pro`; migrated all 33 Android Java files (repositories, services, workers, seeders, and activities) to Cloud Firestore (`ListenerRegistration` lifecycle cleanup, atomic `runTransaction` check-in transitions, `WriteBatch` invitations/revocations/moderation, `FieldValue.serverTimestamp()`).
- **Firestore Backend Security & Functions**: Replaced `database.rules.json` with `firestore.rules` and `firestore.indexes.json`, updated `firebase.json`, `FIREBASE_SCHEMA.md`, and migrated `functions/index.js` (`onDocumentCreated("emergencyAlerts/{alertId}")`, `escalateOverdueCheckIns`, `setAdminRole`, `safetyCompanionProxy`) to `admin.firestore()`. Verified 10/10 Firestore security rule assertions against the local Firebase Firestore Emulator.
- **ESP32 Companion Firmware & Firebase Project Switch (`woshield-48a63`)**: Added ESP32 DevKit (`ESP-WROOM-32`) firmware under `hardware/woshield_pendant/` (`woshield_pendant.ino`, `secrets.example.h`, `README.md`) streaming INMP441 mic, UART GPS, SW-420 vibration sensor, and push button events directly into Cloud Firestore, and connected `.firebaserc`, `app/google-services.json`, and hardware config to **`woshield-48a63`** (`1010304078534`).
- **Verification**: Added `EmergencyReliabilityTest#outboxPayload_containsFirestoreRequiredFields` (`51/51` unit tests passing, `0` Lint errors).
