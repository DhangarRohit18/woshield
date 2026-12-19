# WoShield Security & Privacy Audit (`SECURITY_AUDIT.md`)

**Branch**: `integration/woshield-unified`  
**Audit Scope**: Static codebase audit, authentication & session boundaries, Cloud Firestore & Firebase Storage security rules, offline BLE/UDP packet integrity, hardware ESP32-S3 secret separation, secret externalization, Android manifest & backup hardening, and Android Lint security verification.

---

## 1. Critical & High Vulnerabilities Found and Remediated

| Severity | Component / File | Finding Before Remediation | Remediation Implemented |
|---|---|---|---|
| **CRITICAL** | `StaticLoginHelper.java` (deleted in Phase 4/7), `LoginActivity.java`, `SessionManager.java` | Static credentials (`admin@woshield.com`/`admin123`, `user@woshield.com`/`user123`) and unauthenticated direct dashboard bypass cards in `LoginActivity`. | Deleted `StaticLoginHelper.java` & `StaticLoginHelperTest.java`; removed hardcoded passwords from `LoginActivity`; gated debug sample cards strictly behind `BuildConfig.DEBUG` (`DemoDataSeeder.isDemoMode` returns `false` in release builds). |
| **CRITICAL** | `CloudinaryHelper.java` | Hardcoded Cloudinary `cloud_name`, `api_key`, and **`api_secret`** embedded in client Java code. | Removed embedded API key and secret; switched optional Cloudinary audio uploads to unsigned `BuildConfig.CLOUDINARY_CLOUD_NAME` / `CLOUDINARY_UPLOAD_PRESET` configuration and UID-scoped Firebase Cloud Storage (`evidence/{uid}/{file}`). |
| **CRITICAL** | `CheckInRepository`, `PrivacyRepository`, `RoutineRepository`, `SafePlaceRepository`, `FamilyCircleRepository`, `SafetyDecisionRepository`, `HomePage`, `ProfileActivity`, `MapsActivity`, `WalkWithMeActivity` | Silent fallback to `DemoDataSeeder.DEMO_UID` / `"demo_user_123"` / `"ananya.sharma@woshield.org"` when `FirebaseAuth.getCurrentUser()` was `null`. | All repositories return `null`/error when unauthenticated; UI screens use `SessionManager.resolveUid(context)` (returning `null` unless signed in via Firebase Auth or debug-only demo mode) and redirect unauthenticated users cleanly to `LoginActivity`. |
| **HIGH** | `AndroidManifest.xml`, `app/build.gradle` | Hardcoded Google Maps API key literal in `AndroidManifest.xml`. | Replaced manifest literal with `${MAPS_API_KEY}` placeholder populated via `local.properties` (`MAPS_API_KEY`) or environment variable `WOSHIELD_MAPS_API_KEY` (uncommitted `local.properties`). *Production action: restrict the Maps key in Google Cloud Console to release SHA-1 and package `com.example.woshield`.* |
| **HIGH** | `GroqSafetyService.java`, `NightAiPlanService.java` | Placeholder AI keys and `HttpLoggingInterceptor.Level.BODY` potentially logging headers/queries in release builds. | Keys externalized to `BuildConfig.GROQ_API_KEY`, `BuildConfig.OPENAI_API_KEY`, and `BuildConfig.AI_PROXY_BASE_URL` paired with Cloud Function `safetyCompanionProxy`; `HttpLoggingInterceptor` downgraded to `Level.NONE` outside `BuildConfig.DEBUG`. |
| **HIGH** | `OfflineMeshSosManager.java`, `MeshPacketValidator.java`, `NearbySosAlertActivity.java` | Unvalidated UDP broadcast JSON trusted `alert.mapUrl` verbatim for `Intent.ACTION_VIEW`, leaked sender phone/email details, lacked replay expiry/rate limiting, and did not unregister `hardwareStateReceiver`. | Added `MeshPacketValidator` (`WOSHIELD_OFFLINE_SOS_V1`) with anonymized sender fingerprint (`SHA-256` prefix), 120s timestamp window, nonce + `SHA-256` digest integrity verification, 5-packet/60s sender rate limit, persistent Room `ReplayGuardDao` storage, safe canonical Maps URL generation ignoring external URLs, dialer input validation in `NearbySosAlertActivity`, and receiver unregister cleanup. |
| **HIGH** | `AndroidManifest.xml` (`BuzzerActivity`, `VideoRecordingService`, `PowerButtonService`, `FileProvider`) | `BuzzerActivity` had `android:exported="true"`; `VideoRecordingService` slept `10000ms` on main thread; missing `FileProvider` `<provider>` declaration. | Restricted `BuzzerActivity` to `exported="false"`; added explicit `foregroundServiceType` attributes; moved `VideoRecordingService` capture off main thread and gated by explicit user consent + authenticated UID; added `<provider>` for `FileProvider` (`${applicationId}.provider`). |
| **HIGH** | `AdminDashboard`, `DangerZoneApprovalActivity`, `SOSLogActivity`, `BookActivity` | No consistent role/UID enforcement when viewing logs or moderating danger zones; `DangerZones` & `emergencyAlerts` relied on client trust without security rules. | Scoped `SOSLogActivity` to owner UID; routed admin governance through `AdminModerationService` + `firestore.rules` enforcing `request.auth.token.admin == true` on `SafePlaces`, `DangerZones` moderation, `communityReports`, and `Users/{uid}.role`; documented & implemented `setAdminRole` Cloud Function in `functions/index.js`. |
| **MEDIUM** | `SmsHelper.java`, `SmsStatusReceiver.java`, `OfflineEmergencyManager.java`, `SignupActivity.java`, `FakeCallActivity.java`, `IncomingCallActivity.java`, `activity_nearby_sos_alert.xml` | Logged raw phone numbers (`Log.e`), retained hardcoded personal phone numbers (`9529811731`, `9975819201`, mock caller numbers), and hardcoded `"PCR Van #09"` / `etaMinutes = 2.1` in `SOSLog`. | Masked phone numbers in logs (`SmsHelper`, `SmsStatusReceiver`); removed all hardcoded personal phone numbers and fake dispatch metadata (`SOSLog`); replaced hardcoded Nagpur/Pune demo coordinates with real-GPS checks. |
| **MEDIUM** | `backup_rules.xml`, `data_extraction_rules.xml` | `allowBackup="true"` included SharedPreferences and SQLite DB without exclusions. | Excluded `sharedpref` (`woshield_session.xml`, `DemoDataSeeder` prefs) and `database` (`woshield_local.db`) from Android cloud backups and D2D extraction rules. |
| **MEDIUM** | `NightPlanActivity`, `nightshift_leaflet_map.html`, `OfflineNightMapView`, `RoadMapAdapter`, `MapsActivity`, `NearbySafePlaceAdapter` | Silent coordinate substitution and synthetic `"City Care ER"` / `"Verified"` labels on unverified or unsourced CSV/POI entries. | Removed synthetic Leaflet POIs and Nagpur/Pune default origins; required source URL + verified timestamp + non-expired TTL for `VERIFIED` state (`NightOwlRecord`, `SafePlace`, `NearbySafePlace`); surfaced `UNVERIFIED` / `OUTDATED` badges explicitly. |

---

## 2. Privacy & Recording Consent Guarantees

1. **No Silent Audio/Video Recording Without Consent**:
   - `SurakshaService`, `PowerButtonService`, `VideoRecordingService`, and `NightPlanActivity.capturePostDispatchAudioIfConsented` require explicit `SharedPreferences` opt-in (`evidence_recording_consent`) and Android runtime permissions (`RECORD_AUDIO`, `CAMERA`).
   - All foreground monitoring services show ongoing Android notifications (`SurakshaService` microphone service, `VideoRecordingService` camera/mic indicator, `BuzzerTimerService` alarm timer).
2. **Data Minimization & Scoped Cloud Access (`firestore.rules` & `storage.rules`)**:
   - Root Cloud Firestore rule (`/{document=**}`) denies all reads and writes by default (`allow read, write: if false;`).
   - `LiveLocations/{uid}` and `Users/{uid}/checkIns` are readable only by `$uid` or approved `circle_members` whose `permissions` explicitly allow live location or check-in status.
   - `CommunityReportRepository` masks reporter identity using a short alias (`"Community Member #<uid-prefix>"`) rather than publishing user email or UID in public `DangerZones`.
   - `storage.rules` caps `evidence/{uid}/{file}` to 25 MB (owner-only read/write/delete) and `ProfilePictures/{uid}.jpg` to 5 MB.
3. **Retention & Revocation (`PrivacyCenterActivity`, `PrivacyRepository`, `SafetyAuditLogDao`)**:
   - Temporary `SharingSession` objects expire automatically by timestamp and can be revoked immediately (`stopAllSharingSessions`), clearing `LiveLocations/{uid}`.
   - Room `SafetyAuditLogDao.pruneExpired(nowMs)` supports bounded local retention alongside `PrivacyRepository` audit log management.

---

## 3. Production Deployment Requirements (Cannot Be Enforced Client-Side Alone)

Before shipping a production release APK from `integration/woshield-unified`:
1. **Deploy Firebase Security Rules & Cloud Functions**:
   - Deploy `firestore.rules`, `firestore.indexes.json`, `storage.rules`, and `functions/index.js` (`fanoutSosToFamilyCircle`, `escalateOverdueCheckIns`, `setAdminRole`, `safetyCompanionProxy`) to Firebase project `woshield-48a63`.
   - Provision initial admin custom claims via Firebase Admin SDK (`{ admin: true }`) rather than editing user role fields directly.
   - Keep `hardware/woshield_pendant/secrets.h` (ESP32 Wi-Fi credentials; no email/password stored) uncommitted (enforced by `.gitignore`) and configure Firebase ESP32 Root CA verification in hardened production firmware builds.
2. **Configure Uncommitted Credentials in `local.properties` / Cloud Secrets**:
   - Set restricted `MAPS_API_KEY` (bound to package `com.example.woshield` and release certificate SHA-1/SHA-256).
   - Set `AI_PROXY_BASE_URL` on the client and configure `GROQ_API_KEY` as a Firebase Cloud Functions secret for `safetyCompanionProxy` rather than embedding LLM keys inside `BuildConfig`.
   - Provide `keystore.properties` (excluded by `.gitignore`) for release APK signing.
