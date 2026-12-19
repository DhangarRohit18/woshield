# WoShield Unified Platform — Complete Codebase & Merge Audit (`MERGE_AUDIT.md`)

**Audit Date**: 2026-12-16  
**Repository**: `https://github.com/DhangarRohit18/woshield.git`  
**Audited Branches**:
- `origin/main` (`5c9e79054edc037bd14178edf8884bf506473505`, 270 tracked files) — *Note: local `main` (`eb3c4d9`) is 13 commits behind `origin/main`; `origin/main` is the authoritative integration base.*
- `empowher-ui-sms-update` (`72539580d3f314aa78b9f99061a7eac38b737226`, 293 tracked files; parent `2f2f527`)

**Target Integration Branch**: `integration/woshield-unified` (to be created from `origin/main` `5c9e790` in Phase 2; no source files modified during Phase 1).

---

## 1. Executive Summary & Branch Topology

`origin/main` (`5c9e790`) and `empowher-ui-sms-update` (`7253958`) share common ancestor `eb3c4d9` (`woshield with voice shield`) and diverged along two paths:

- **`origin/main` (270 files)**: Implements WoShield's deterministic **Safety Intelligence Engine** (`SafetyIntelligenceEngine`, `SafetyDecisionRepository`), **Daily Routines & Safe Stops**, **Smart Check-In**, **Consent-Based Family Safety Circle**, **Privacy & Security Center** (temporary sharing sessions & audit logs), **BuzzerTimerService**, Firebase security rule docs (`app/firebase_*.md`), Google/Facebook auth SDKs, Google Places SDK, FCM (`firebase-messaging`), and a unified 3-color WoShield Royal Violet (`#6D4AFF`) design system.
- **`empowher-ui-sms-update` (293 files)**: Rebrands strings/themes toward *SafeVaani*/*NightShift* and adds **NightShift Navigator** (`NightPlanActivity`, `NightPlanEngine`, `NightSafetyAiModel`, `NightOwlMathematicalRouter`, `NightOwlCsvRepository`, `OfflineNightMapView`, Leaflet web assets), **Offline Emergency Queue & P2P Wi-Fi/BLE Mesh** (`OfflineEmergencyManager`, `OfflineMeshSosManager`, `NearbySosAlertActivity`), **Offline Semantic Search** (`OfflineSemanticSearchEngine`), **Improved Telephony SMS & Location Fallbacks** (`SmsHelper`, `SmsStatusReceiver`, `EmergencyLocationHelper`, `EmergencyMessageFormatter`, `EmergencyContactValidator`), **Audio Evidence & Movement Trail** (`AudioEvidenceRecorder`, `MovementTrailTracker`, `LocationBreadcrumb`), **Groq AI Chatbot** replacing SambaNova, **Fake Incoming Call screen** (`IncomingCallActivity`), and **33 unit tests** added on top of `SafetyIntelligenceEngineTest`. However, it removed `SafetyDecisionRepository`, removed `HomePage` safety intelligence/check-in integration, bypassed invitation consent in `FamilyDashboardActivity`, added static/demo auth bypasses (`StaticLoginHelper`, `SessionManager`), introduced blocking audio/upload delays into SOS dispatch, switched `google-services.json` to a different Firebase project (`empowher-c7f43`), and introduced conflicting color palettes and bottom-navigation IDs.

**Quantitative File Breakdown (`origin/main` vs `empowher-ui-sms-update`)**:
- Identical in both branches: **151** files
- Modified in both branches: **85** files
- Renamed across branches: **1** file (`SambaNovaApiService.java` -> `GroqApiService.java`)
- Exclusive to `origin/main`: **33** files
- Exclusive to `empowher-ui-sms-update`: **56** files
- Total diff entries (`git diff --name-status origin/main empowher-ui-sms-update`): **175**

---

## 2. Structural, Architectural & Security Findings

### 2.1 Features Exclusive to `origin/main`
1. **Safety Intelligence Persistence & Home Integration**: `SafetyDecisionRepository.java` and `HomePage.java` integration (`updateSafetyStatusUI`, `applySafetyDecisionToUI`, `showSafetyIntelligenceDetailsDialog`, `checkActiveCheckInStatus`). *(Note: `SafetyIntelligenceEngine`, `SafetyContext`, `SafetyDecision`, `SafetyRuleConfig`, `SafetySignal`, and `SafetyIntelligenceEngineTest` still exist in `empowher-ui-sms-update`, but are disconnected from the UI and persistence).*
2. **Consent-Based Email Invitations & Granular Permissions UI**: Original `FamilyDashboardActivity.showInviteMemberDialog()` with `CirclePermissions` checkboxes + TTL duration selector (`24h`, `7d`, permanent).
3. **Architecture & Firebase Rules Documentation**: `app/firebase_family_circle_rules_and_architecture.md`, `app/firebase_privacy_and_security_rules.md`, `app/firebase_safety_intelligence_rules.md`, `app/firebase_smart_checkin_rules_and_functions.md`, `docs/PROJECT_OVERVIEW.md`, and WoShield-aligned `README.md`.
4. **Removed Dependencies in `app/build.gradle`**: `play-services-auth:20.7.0`, `places:3.3.0`, `googleid:1.1.0`, `firebase-messaging:23.4.1`, `androidx.credentials:1.2.1`, `facebook-login:16.1.3`.
5. **Legacy/Unused Classes**: `AudioThreatDetector.java` (stub `analyzeAudio()`), `BackgroundVoiceService.java` (empty TODO stub), `ContactsActivity.java`, `GeofenceBroadcastReceiver.java`, `WebViewActivity.java`, `SambaNova*`.

### 2.2 Features Exclusive to `empowher-ui-sms-update`
1. **NightShift Navigator**: `NightPlanActivity`, `NightPlanEngine`, `NightAiPlanService`, `NightSafetyAiModel`, `NightOwlMathematicalRouter`, `NightOwlCsvRepository`, `NightOwlRecord`, `OfflineNightMapView`, `RoadMapAdapter`, `RoadMapStep`, plus Leaflet assets (`assets/leaflet.js`, `leaflet.css`, `nightshift_leaflet_map.html`, `nightowl_seed_records.csv`).
2. **Offline Emergency Queue & Movement Telemetry**: `OfflineEmergencyManager`, `MovementTrailTracker`, `LocationBreadcrumb`, `AudioEvidenceRecorder`.
3. **Offline P2P Wi-Fi/BLE Mesh**: `OfflineMeshSosManager`, `NearbySosAlertActivity`.
4. **Telephony & Validation Helpers**: `EmergencyLocationHelper`, `EmergencyMessageFormatter`, `EmergencyContactValidator`, `SmsStatusReceiver`, upgraded `SmsHelper` (subscription resolution, multipart tracking, immutable `PendingIntent`).
5. **Offline Semantic Safe-Place Search & Seeding**: `OfflineSemanticSearchEngine`, `NearbySafePlace`, `NearbySafePlaceAdapter`, `NearbySeedHelper`, redesigned `Nearby_Safe` bottom-sheet UI.
6. **Groq AI Companion**: `GroqApiService`, `GroqChatRequest`, `GroqChatResponse`, `GroqSafetyService` with local rule-based fallback.
7. **Simulated Incoming Call Screen**: `IncomingCallActivity` with ringtone, vibration, call timer, and TTS deterrent script launched by `FakeCallActivity`.
8. **Session & Static Login**: `SessionManager`, `StaticLoginHelper` *(must be hardened/removed for production per Phase 7)*.
9. **Release Signing Config & ProGuard**: `app/build.gradle` `signingConfigs.release` (`keystore.properties`), `minifyEnabled true`, `shrinkResources true`, updated `app/proguard-rules.pro`.

### 2.3 Modified Implementations & Overlapping/Duplicate Logic
- **Multiple Competing SOS Dispatch Paths**:
  1. `origin/main` `EmergencyHelper.dispatchSOS()` dispatches immediately after GPS fetch (good), without durable offline queue or `SmsStatusReceiver`.
  2. `empowher` `EmergencyHelper.dispatchFullEmergency()` **blocks SOS dispatch for 4.5s audio recording + up to 3.5s Cloudinary upload** (violating immediate-SOS rule!), hardcodes fallback `21.14580, 79.08820`, ignores `isSosDispatching` entry guard, and delegates to `OfflineEmergencyManager`.
  3. `NightPlanActivity.executeJourneySosWithVoiceRecording()` has its own independent Handler timer that **waits 5s to record audio** before calling `OfflineEmergencyManager.dispatchAlert()` directly, bypassing `CheckInRepository` and `SafetyIntelligenceEngine`.
  4. `BuzzerTimerService.triggerFallbackSms()`, `SurakshaService.triggerEmergencyResponse()`, `LoginActivity.sendOfflineAlerts()`, and `SignupActivity.sendEmergencySms()` each construct SMS messages and call `SmsHelper` independently instead of going through one authoritative `EmergencyDispatcher`.
- **Duplicate Journey/Check-in Systems**: `RoutineActivity` + `SmartCheckInActivity` + `CheckInScheduler` + `CheckInDeadlineReceiver` + `SafetyIntelligenceEngine` vs `NightPlanActivity`'s standalone `Handler` watchdog.
- **Duplicate Safe-Place Models & Maps**: `SafePlace`/`SafeStopsActivity`/`SafePlaceRepository` vs `NearbySafePlace`/`Nearby_Safe` vs `NightOwlRecord`/`NightOwlCsvRepository` vs `MapsActivity` + `OfflineNightMapView` + `nightshift_leaflet_map.html`.
- **Duplicate Voice/Evidence Recording**: `AudioEvidenceRecorder` (`.m4a` + Base64 data URI), `VoiceHelp` (`.3gp`), `VideoRecordingService` (Camera + Mic `.mp4`), `SurakshaService` (10s `.3gp` in `start10SecondRecording` vs `EmergencyHelper`), and `origin/main` `AudioThreatDetector` (stub).
- **Duplicate AI Companion & Routing Services**: `GroqSafetyService` (Retrofit) vs `NightAiPlanService` (raw `HttpURLConnection` calling OpenAI + Groq) vs `NightPlanEngine` (hardcoded OSRM/Open-Meteo HTTP calls) vs `NightSafetyAiModel` (Open-Meteo HTTP call).
- **Duplicate / Conflicting User Session & Contact Storage**: `FirebaseAuth` vs `SessionManager` vs `DemoDataSeeder.DEMO_UID`; `emergency_contacts` JSON in `PreferenceManager` vs `cached_family_wards` vs Firebase `circle_members` / `user_wards`.

### 2.4 Removed Classes & Dependent Functionality Check
| Removed in `empowher-ui-sms-update` | Callers / Dependencies Found |
|---|---|
| `SafetyDecisionRepository.java` | Was used by `HomePage` (`updateSafetyStatusUI`, `showSafetyIntelligenceDetailsDialog`). Leaves `SafetyIntelligenceEngine` orphaned from UI & Firebase. **Must restore & integrate.** |
| `AudioThreatDetector.java` | Unfinished 5s sampling stub with empty `analyzeAudio()`. No active callers in either branch. **Retire/drop after verifying `SurakshaService` covers voice detection.** |
| `BackgroundVoiceService.java` | Empty `Service` with `// TODO`. Registered in `origin/main` manifest, unused. **Drop.** |
| `ContactsActivity.java` | Legacy `ListView` dialer superseded by `EmergencyContactActivity`. No callers. **Drop.** |
| `GeofenceBroadcastReceiver.java` | Manifest-registered in `origin/main`, no `GeofencingClient` registration exists anywhere in codebase. **Drop or replace with proper corridor monitoring.** |
| `WebViewActivity.java` | Loaded `https://chat.openai.com/`, superseded by `ChatBotActivity`. No callers. **Drop.** |
| `SambaNova*` (4 classes) | Replaced by `Groq*` (and removed hardcoded SambaNova API key from `ChatBotActivity`). **Keep retired.** |

### 2.5 Missing Dependencies, Broken Navigation & Manifest Issues
1. **Missing `FileProvider` in `AndroidManifest.xml`**: `VoiceHelp.java` calls `FileProvider.getUriForFile(this, getPackageName() + ".provider", file)` (`res/xml/provider_paths.xml` exists), but `<provider>` is missing from `AndroidManifest.xml` in both branches — tapping Send crashes `VoiceHelp`.
2. **Removed Gradle Dependencies Needed for Unified Scope**: `firebase-messaging:23.4.1` (FCM push notifications required in Phase 4/5) was removed in `empowher`. Room & WorkManager (Phase 4) are not yet in `app/build.gradle`.
3. **Broken / Inconsistent Navigation**:
   - `bottom_nav_menu.xml` in `origin/main` defines 4 tabs (`nav_home`, `nav_journey`, `nav_circle`, `nav_profile`); `empowher` changed it to 5 tabs (`nav_home`, `nav_map`, `nav_services`, `nav_guardian`, `nav_ai`) **dropping Profile** from bottom navigation and labeling `nav_home` `"Night Plan"`.
   - `HomePage` and `NightPlanActivity` are the only activities hosting `BottomNavigationView`; `MapsActivity`, `Nearby_Safe`, `FamilyDashboardActivity`, `ProfileActivity`, `BookActivity` lack unified primary navigation.
   - In `HomePage.java` (`origin/main` vs `empowher`), `btn_maps` was renamed `btn_safety_map`, and `SafetyDecision` card/Active Check-In status banner was removed from `HomePage.java` logic even though `layout_home_pending_checkin` still exists in `activity_home_page.xml`!
4. **Manifest Issues**:
   - `BuzzerActivity` is `android:exported="true"` with custom action `com.example.woshield.ALERT_TRIGGERED` — any external app can launch the emergency buzzer screen.
   - `SurakshaService` uses `foregroundServiceType="microphone"`, `BuzzerTimerService` uses `specialUse`, while `VideoRecordingService` & `PowerButtonService` have no `foregroundServiceType` and are started as plain background services (violates Android 8+/14 rules).
   - `OfflineMeshSosManager` broadcasts `ACTION_NEARBY_SOS_RECEIVED` without package restriction or permission; `IncomingCallActivity` hardcodes `screenOrientation="portrait"`.
   - `android:icon="@drawable/wo"` vs `roundIcon="@mipmap/ic_launcher_round"` vs `applogo.png` branding inconsistency.
   - `android:allowBackup="true"` exposes app SharedPreferences (including local contacts/session/offline queue) unless scoped properly in `backup_rules.xml` / `data_extraction_rules.xml`.
5. **Runtime Bug in `VideoRecordingService.java`**: Calls `Thread.sleep(10000)` on the **main thread** inside `onCreate()`, causing ANR and failing camera capture without surface preview.
6. **Dead Auth Guard in `PrivacyCenterActivity.java`**: Checks `privacyRepo.getCurrentUserId() == null`, which can never be true because `PrivacyRepository` falls back to `DemoDataSeeder.DEMO_UID`.

### 2.6 Firebase Configuration & Schema Inconsistencies
1. **Conflicting Firebase Projects (`app/google-services.json`)**:
   - `origin/main`: `project_id = "woshield-bc86f"`, `project_number = "437436107746"`, `storage_bucket = "woshield-bc86f.firebasestorage.app"`, no `firebase_url`.
   - `empowher-ui-sms-update`: `project_id = "empowher-c7f43"`, `project_number = "80553712488"`, `firebase_url = "https://empowher-c7f43-default-rtdb.firebaseio.com"`, `storage_bucket = "empowher-c7f43.firebasestorage.app"`.
   - **Resolution needed before Phase 5**: Confirm authoritative Firebase project (`woshield-bc86f` vs `empowher-c7f43`).
2. **Inconsistent RTDB Node Names & Casing**:
   - `Users/{uid}` (used by `LoginActivity`, `SignupActivity`, `ProfileActivity`, `RoutineRepository`, `SafePlaceRepository`, `CheckInRepository`, `PrivacyRepository`, `SafetyDecisionRepository`, `DemoDataSeeder`) vs **`users/{uid}`** lowercase (written by `OfflineEmergencyManager.pushLogToFirebase()`).
   - `SafePlaces` global node (`NearbySeedHelper`, `MapsActivity`) vs `Users/{uid}/safePlaces` (`SafePlaceRepository`, `DemoDataSeeder`) vs `SafeStops` (`HomePage.loadLivePublicApiData()`).
   - `alerts/{uid}` (`EmergencyHelper`, `FamilyCircleRepository`) vs `sos_alerts/{alertId}` (`OfflineEmergencyManager`) vs `emergency_logs` (`SOSLogActivity`, `SurakshaService`, `OfflineEmergencyManager`) vs `family_alerts` (in `firebase_privacy_and_security_rules.md`) vs `Alerts` (in `FamilyAlertRepository.java`? Verify `FamilyAlertRepository`!).
   - `LiveLocations/{uid}` (`WalkWithMeActivity`, `PrivacyRepository`, `FamilyCircleRepository`, `DemoDataSeeder`).
   - `DangerZones` (`BookActivity`, `DangerZoneApprovalActivity`, `MapsActivity`, `Nearby_Safe`, `NearbySeedHelper`).
   - `circle_members/{ownerUid}/{memberUid}` and `user_wards/{memberUid}/{wardUid}` (`FamilyCircleRepository`).
3. **No Committed Security Rules**: Rules exist only as Markdown snippets (`app/firebase_*.md`) on `origin/main` (none in `empowher-ui-sms-update`, and no `database.rules.json` or `storage.rules` at repo root).

### 2.7 Security Vulnerabilities & Hardcoded Credentials/Data
| Severity | Location | Finding |
|---|---|---|
| **CRITICAL** | `CloudinaryHelper.java` (both branches) | Hardcoded Cloudinary `cloud_name` (`dbbzoslvi`), `api_key` (`494619973816772`), and **`api_secret` (`dRQWFKcja5X5Xp9QBCgDWOXqSKA`)** in Java source. |
| **CRITICAL** | `origin/main` `ChatBotActivity.java` | Hardcoded SambaNova API key (`60d2ca34-6828-4b27-a652-95f51e3a8898`) — removed in `empowher`, must not be reintroduced. |
| **CRITICAL** | `StaticLoginHelper.java`, `LoginActivity.java`, `SessionManager.java` | Hardcoded credentials (`admin@woshield.com`/`admin123`, `user@woshield.com`/`user123`) and unauthenticated `DemoDataSeeder.prepareAndLaunch` direct access to Home, Family, and Admin dashboards. |
| **CRITICAL** | `FamilyCircleRepository.java`, `CheckInRepository.java`, `PrivacyRepository.java`, `RoutineRepository.java`, `SafePlaceRepository.java`, `OfflineEmergencyManager.java` | Unauthenticated fallback to `DEMO_UID` (`"demo_woshield_user"`) and `"ananya.sharma@woshield.org"`; `OfflineEmergencyManager` falls back to hardcoded phone `"+91 9529811731"`. |
| **HIGH** | `AndroidManifest.xml` (both branches) | Hardcoded Google Maps API key (`AIzaSyAUNJ5FmWdAgQfhamkOO524HlXVAJmYibs`) without manifest placeholder externalization/restriction verification. |
| **HIGH** | `OfflineMeshSosManager.java` | Unauthenticated UDP broadcast (`255.255.255.255`/`239.255.255.250`) leaks victim name/phone/GPS; incoming UDP JSON lacks authentication/replay-window persistence and passes untrusted `alert.mapUrl` straight to `Intent.ACTION_VIEW, Uri.parse(alert.mapUrl)`. |
| **HIGH** | `DangerZoneApprovalActivity.java`, `AdminDashboard.java` | No server-enforced or client-verified Firebase custom-claim admin guard; `BookActivity` trusts user-entered email without UID ownership. |
| **HIGH** | `SOSLogActivity.java` | Queries global `emergency_logs` across all users instead of authenticated user's own alerts/authorized wards. |
| **MEDIUM** | `GroqSafetyService.java`, `NightAiPlanService.java` | Placeholder keys (`YOUR_GROQ_API_KEY`, `YOUR_OPENAI_API_KEY`) hardcoded in class constants; `HttpLoggingInterceptor.Level.BODY` logs request/response bodies including auth headers/user queries if enabled in release. |
| **MEDIUM** | `EmergencyHelper.java`, `MapsActivity.java`, `Nearby_Safe.java`, `NightPlanActivity.java`, `NightPlanEngine.java`, `NightOwlMathematicalRouter.java`, `OfflineNightMapView.java`, `RoadMapAdapter.java`, `DemoDataSeeder.java`, `NearbySeedHelper.java`, `HomePage.java` | Hardcoded Pune (`18.46225, 73.864972`) and Nagpur (`21.14580, 79.08820`) coordinates, hardcoded OSRM/Open-Meteo Nagpur URLs, hardcoded `"PCR Van #09"`/`etaMinutes = 2.1`, and `NightPlanActivity` silently shifting user origin >35km from destination and fabricating `"100% ILLUMINATED"` / `"99.4%"` route steps. |
| **MEDIUM** | `NightOwlCsvRepository.java`, `NightOwlRecord.java`, `Nearby_Safe.java` | CSV parser drops `source_url`, `last_verified_at`, `is_synthetic`, `coordinate_precision`, and `coordinate_note`; `Nearby_Safe` defaults null evidence status to `"KNOWN"` even though CSV records are largely `"unknown"`/`"probable"` approximate landmarks. |
| **MEDIUM** | `BookActivity.java`, `NearbySeedHelper.java`, `AudioEvidenceRecorder.java` | Unencrypted Base64 audio stored directly in RTDB (`sos_alerts` / `emergency_logs`), `NearbySeedHelper` auto-writes demo seed data directly into shared Firebase `SafePlaces`/`DangerZones` nodes on launch. |

### 2.8 Existing Tests & Baseline Execution
Executed on `empowher-ui-sms-update` (`7253958`) via `.\gradlew.bat testDebugUnitTest --rerun-tasks --no-daemon` (JDK 17):
- **`BUILD SUCCESSFUL`** (39 tests executed, 0 failures, 0 errors, 0 skipped):
  - `SafetyIntelligenceEngineTest`: 14 passed (covers SOS priority, missed check-in, unavailable/stale/poor-accuracy GPS, jitter filtering, sustained deviation, unexpected delay, deduplication, arrival).
  - `EmergencyContactValidatorTest`: 7 passed.
  - `EmergencyMessageFormatterTest`: 6 passed.
  - `GeneralSafetyScopeTest`: 3 passed *(asserts `"empowher"` absent and SafeVaani scope — needs alignment with unified WoShield branding/scope)*.
  - `NearbySeedHelperTest`: 3 passed.
  - `SessionManagerTest`: 3 passed.
  - `StaticLoginHelperTest`: 3 passed *(tests hardcoded static credentials — must be removed/replaced when `StaticLoginHelper` is removed in Phase 7)*.
- **Untested Critical Flows**: EmergencyDispatcher/outbox queue, retry & deduplication, SMS delivery status handling, BLE/UDP packet validation & replay protection, Family permissions & revocation, Privacy session expiry, Safe-place verification/expiry metadata, NightShift destination selection & real-GPS handling, Firebase Security Rules, UI/instrumentation tests.

---

## 3. UI & Theme Comparison
- `origin/main` uses a consistent **WoShield** light-surface palette (Warm Ivory `#FFF7F0` / white `#FFFFFF`, Royal Violet `#6D4AFF`, Midnight Slate `#243047`, semantic green/amber/red) with 4-item bottom nav (`Home`, `Journey`, `Safety Circle`, `Profile`).
- `empowher-ui-sms-update` rebrands strings to **SafeVaani** and mixes three discordant palettes in `values/colors.xml` (plum/magenta `ws_*`, yellow/orange `#FDDB10`/`#CC4E08` overriding `royal_violet`/`bottom_nav_bg`, and dark navy `#0A0D16` in `OfflineNightMapView`/Leaflet) with a 5-item bottom nav (`Night Plan`, `City Map`, `Services`, `Guardians`, `AI Help`) that drops `Profile`.
- **Phase 8 Direction**: Standardize back to **WoShield** branding, white background (`#FFFFFF` / clean soft surface), **one primary accent color** (`#6D4AFF` Royal Violet), semantic status colors, and unified 5-tab bottom nav (`Home`, `Journey`, `Family Circle`, `Community`, `Profile`) with clean sub-navigation to NightShift, Smart Check-In, Safe Stops, Privacy Center, and Safety Companion.

---

## 4. File-by-File Merge Decision Matrix

Legend:
- **KEEP `main`** — Retain `origin/main` (`5c9e790`) implementation.
- **TAKE `empowher`** — Adopt from `empowher-ui-sms-update` (`7253958`), then harden/refactor in Phases 3–8.
- **MERGE** — Combine strengths from both branches (specific rules noted).
- **DROP** — Remove obsolete/redundant file (verify zero callers first).
- **IDENTICAL** — Byte-identical across both branches (keep and refactor into modular architecture as needed).

### 4.1 Files Exclusive to `origin/main` (33 files)

| File | Category | Decision | Rationale & Phase Action |
|---|---|---|---|
| `.agents/rules/git_commit.md` | Agent Rule | **KEEP `main` (review)** | Keep branch clean; note project commit preference. |
| `AGENTS.md` | Agent Doc | **KEEP `main` (review)** | Retain repository guidance. |
| `app/firebase_family_circle_rules_and_architecture.md` | Firebase Docs | **KEEP `main`** | Merge into unified `database.rules.json` & `FIREBASE_SCHEMA.md` (Phase 5). |
| `app/firebase_privacy_and_security_rules.md` | Firebase Docs | **KEEP `main`** | Merge into `database.rules.json` & `storage.rules` (Phase 5). |
| `app/firebase_safety_intelligence_rules.md` | Firebase Docs | **KEEP `main`** | Merge into `database.rules.json` & `FIREBASE_SCHEMA.md` (Phase 5). |
| `app/firebase_smart_checkin_rules_and_functions.md` | Firebase Docs | **KEEP `main`** | Merge into `database.rules.json` & Cloud Functions spec (Phase 5). |
| `docs/PROJECT_OVERVIEW.md` | Docs | **KEEP `main`** | Supersede/update in Phase 10 (`UNIFIED_ARCHITECTURE.md`). |
| `app/src/main/java/com/example/woshield/SafetyDecisionRepository.java` | Intelligence | **KEEP `main`** | Restore Firebase persistence for `SafetyDecision` & Smart Check-In dispatch; remove any unauthenticated fallback. |
| `app/src/main/java/com/example/woshield/AudioThreatDetector.java` | Voice (Stub) | **DROP** | Unimplemented `analyzeAudio()` stub; zero callers; superseded by `SurakshaService` + `AudioEvidenceRecorder`. |
| `app/src/main/java/com/example/woshield/BackgroundVoiceService.java` | Voice (Stub) | **DROP** | Empty TODO `Service`; zero callers; superseded by `SurakshaService`. |
| `app/src/main/java/com/example/woshield/ContactsActivity.java` | Legacy UI | **DROP** | Obsolete `ListView` dialer replaced by `EmergencyContactActivity`. |
| `app/src/main/java/com/example/woshield/GeofenceBroadcastReceiver.java` | Legacy Receiver | **DROP** | Unused receiver with no geofence registration; corridor checks handled by `SafetyIntelligenceEngine`. |
| `app/src/main/java/com/example/woshield/WebViewActivity.java` | Legacy UI | **DROP** | Hardcoded ChatGPT WebView replaced by `ChatBotActivity`. |
| `app/src/main/java/com/example/woshield/SambaNovaApiService.java` | Legacy AI | **DROP (Renamed)** | Replaced by `GroqApiService.java` (renamed in `empowher`). |
| `app/src/main/java/com/example/woshield/SambaNovaRequest.java` | Legacy AI | **DROP** | Replaced by `GroqChatRequest.java`. |
| `app/src/main/java/com/example/woshield/SambaNovaResponse.java` | Legacy AI | **DROP** | Replaced by `GroqChatResponse.java`. |
| `app/src/main/java/com/example/woshield/SambaNovaService.java` | Legacy AI | **DROP** | Replaced by `GroqSafetyService.java`. |
| `app/src/main/res/color/bottom_nav_color_selector.xml` | Resource | **KEEP `main`** | Restore clean active/inactive selector for unified white/accent bottom nav. |
| `app/src/main/res/drawable/activity_main.xml` | Drawable | **DROP** | Legacy unused resource. |
| `app/src/main/res/drawable/background.jpg` | Drawable | **DROP** | Legacy raster background superseded by Material white surfaces. |
| `app/src/main/res/drawable/bg_view.xml` | Drawable | **DROP** | Unused legacy shape. |
| `app/src/main/res/drawable/contact_icon.xml` | Drawable | **DROP** | Superseded by `emergency_contact.xml` / vector icons. |
| `app/src/main/res/drawable/edit_text_border.xml` | Drawable | **KEEP `main` (verify)** | Keep if used by `activity_contacts` removal only, else drop after layout audit. |
| `app/src/main/res/drawable/facebook.png` | Drawable | **DROP** | Facebook login SDK removed unless re-enabled. |
| `app/src/main/res/drawable/feedback_icon.xml` | Drawable | **DROP** | Unused legacy icon. |
| `app/src/main/res/drawable/google.png` | Drawable | **DROP** | Unused legacy login asset. |
| `app/src/main/res/drawable/how_to_use.xml` | Drawable | **DROP** | Unused legacy icon. |
| `app/src/main/res/drawable/img.png` | Drawable | **DROP** | Unused legacy raster image. |
| `app/src/main/res/drawable/input_bg.xml` | Drawable | **KEEP `main` (verify)** | Check `activity_login` / `activity_signup` / `feedback2` usage before dropping. |
| `app/src/main/res/drawable/shape1.xml` | Drawable | **DROP** | Unused legacy shape. |
| `app/src/main/res/layout/activity_contacts.xml` | Layout | **DROP** | Paired with dropped `ContactsActivity`. |
| `app/src/main/res/layout/activity_web_view.xml` | Layout | **DROP** | Paired with dropped `WebViewActivity`. |
| `app/src/main/res/values-night/colors.xml` | Resource | **KEEP `main` (update)** | Keep clean dark tokens aligned with unified Theme (Phase 8). |

### 4.2 Files Exclusive to `empowher-ui-sms-update` (56 files + 1 rename)

| File | Category | Decision | Rationale & Phase Action |
|---|---|---|---|
| `.idea/deviceManager.xml` | IDE Local | **DROP** | Local Android Studio device state; should not be tracked. |
| `app/src/main/assets/leaflet.css` | Asset | **TAKE `empowher`** | Needed by `nightshift_leaflet_map.html` offline/hybrid Leaflet map. |
| `app/src/main/assets/leaflet.js` | Asset | **TAKE `empowher`** | Needed by `nightshift_leaflet_map.html`. |
| `app/src/main/assets/nightowl_seed_records.csv` | Asset | **TAKE `empowher` (harden)** | Preserve CSV dataset; ensure parser reads all 16 columns (`source_url`, `last_verified_at`, `coordinate_precision`, `coordinate_note`, `evidence_status`) and never displays `unknown` as verified. |
| `app/src/main/assets/nightshift_leaflet_map.html` | Asset | **TAKE `empowher` (harden)** | Keep for NightShift map view; ensure no hardcoded center assumptions and safe JS escaping. |
| `app/src/main/java/com/example/woshield/AudioEvidenceRecorder.java` | Evidence | **TAKE `empowher` (refactor)** | Use for async post-SOS evidence recording (never blocking SOS dispatch); add explicit consent/indicator & cleanup. |
| `app/src/main/java/com/example/woshield/EmergencyContactValidator.java` | Emergency | **TAKE `empowher`** | Clean input validation for contacts; expand E.164 / formatting checks as needed. |
| `app/src/main/java/com/example/woshield/EmergencyLocationHelper.java` | Emergency | **TAKE `empowher`** | Bounded 4s `getCurrentLocation` + `getLastLocation` fallback; integrate into unified `LocationManager` & `EmergencyDispatcher`. |
| `app/src/main/java/com/example/woshield/EmergencyMessageFormatter.java` | Emergency | **TAKE `empowher`** | Pure ASCII GSM-7 SMS formatter & number normalizer; consolidate all SMS formatting here. |
| `app/src/main/java/com/example/woshield/GroqApiService.java` | AI Companion | **TAKE `empowher`** | Replaces `SambaNovaApiService.java`. |
| `app/src/main/java/com/example/woshield/GroqChatRequest.java` | AI Companion | **TAKE `empowher`** | Groq chat request DTO. |
| `app/src/main/java/com/example/woshield/GroqChatResponse.java` | AI Companion | **TAKE `empowher`** | Groq chat response DTO. |
| `app/src/main/java/com/example/woshield/GroqSafetyService.java` | AI Companion | **TAKE `empowher` (harden)** | Rebrand prompt to WoShield, externalize API key to `BuildConfig` / backend proxy, disable BODY HTTP logging in release. |
| `app/src/main/java/com/example/woshield/IncomingCallActivity.java` | Safety Tool | **TAKE `empowher` (polish)** | High-value discreet escape UI; remove hardcoded fallback `"Dad (Rajesh Sharma)"` / fake number or allow user-configured caller preset, remove hardcoded orientation lock if needed. |
| `app/src/main/java/com/example/woshield/LocationBreadcrumb.java` | Location | **TAKE `empowher`** | Useful trajectory model; ensure only stored/shared with explicit consent or active SOS. |
| `app/src/main/java/com/example/woshield/MovementTrailTracker.java` | Location | **TAKE `empowher` (harden)** | Remove hardcoded `"(Maharashtra)"` string fallback; integrate with `SafetyIntelligenceEngine` GPS accuracy/jitter filtering. |
| `app/src/main/java/com/example/woshield/NearbySafePlace.java` | Safe Places | **TAKE `empowher` (unify)** | Merge metadata fields (source URL, verification status, last verified, operating hours, contact, expiry) into unified `SafePlace` model (Phase 3/4). |
| `app/src/main/java/com/example/woshield/NearbySafePlaceAdapter.java` | UI Adapter | **TAKE `empowher` (update)** | Display verification badges (`VERIFIED` / `UNVERIFIED` / `PROBABLE`) transparently. |
| `app/src/main/java/com/example/woshield/NearbySeedHelper.java` | Seed Helper | **TAKE `empowher` (gate/fix)** | Must NOT auto-write fake data into shared Firebase `SafePlaces`/`DangerZones` in production or hardcode `18.46225, 73.864972` silently. Restrict seeding to debug/explicit admin/sample setup with unverified/synthetic flags. |
| `app/src/main/java/com/example/woshield/NearbySosAlertActivity.java` | Community/Mesh | **TAKE `empowher` (harden)** | Validate `alert` coordinates/fields and use safe URI construction before launching Maps/dialer. |
| `app/src/main/java/com/example/woshield/NightAiPlanService.java` | NightShift | **TAKE `empowher` (harden)** | Remove hardcoded OpenAI/Groq key constants; ensure optional cloud AI never fabricates verification or overrides deterministic safety rules. |
| `app/src/main/java/com/example/woshield/NightOwlCsvRepository.java` | NightShift | **TAKE `empowher` (upgrade)** | Parse all 16 CSV columns (`source_url`, `last_verified_at`, `is_synthetic`, `coordinate_precision`, `coordinate_note`) and expose required Module 4 fields. |
| `app/src/main/java/com/example/woshield/NightOwlMathematicalRouter.java` | NightShift | **TAKE `empowher` (harden)** | Fix destination resolution so unknown destinations don't fabricate fake coordinates; clarify offline math fallback limitations. |
| `app/src/main/java/com/example/woshield/NightOwlRecord.java` | NightShift | **TAKE `empowher` (upgrade)** | Add `sourceUrl`, `lastVerifiedAt`, `expiresAt`, `contactPhone`, `coordinatePrecision`, `coordinateNote`, `isSynthetic`. |
| `app/src/main/java/com/example/woshield/NightPlanActivity.java` | NightShift | **TAKE `empowher` (major refactor)** | Remove hardcoded `21.14580, 79.08820` origin & `"Gayatri Nagar"` default; remove 35km synthetic origin teleport; remove fake 2s animation & fabricated `"100% ILLUMINATED"`/`"99.4%"` steps; wire watchdog to unified `CheckInRepository` + `SafetyIntelligenceEngine` + `EmergencyDispatcher`; align UI with WoShield theme. |
| `app/src/main/java/com/example/woshield/NightPlanEngine.java` | NightShift | **TAKE `empowher` (harden)** | Replace hardcoded Nagpur OSRM/Open-Meteo URLs with user's actual GPS + destination coordinates; never fabricate night bus departures when offline/unverified. |
| `app/src/main/java/com/example/woshield/NightSafetyAiModel.java` | NightShift | **TAKE `empowher` (harden)** | Feed live permission-granted GPS & real Firebase hazards/verified havens; surface limitations clearly when feeds are cached/unavailable. |
| `app/src/main/java/com/example/woshield/OfflineEmergencyManager.java` | Emergency | **TAKE `empowher` (major refactor)** | Evolve into unified `EmergencyDispatcher` + Room/durable `PendingEmergencyEvent` outbox + WorkManager sync; remove hardcoded `"+91 9529811731"`, `"Nagpur, Maharashtra"`, `"PCR Van #09"`, `DEMO_UID` fallback, and `users` lowercase node bug; enforce deduplication & retry tracking. |
| `app/src/main/java/com/example/woshield/OfflineMeshSosManager.java` | Offline Mesh | **TAKE `empowher` (security harden)** | Define explicit versioned packet format with HMAC/nonce/replay-window persistence; stop leaking victim full name/phone over open Wi-Fi broadcast; sanitize `mapUrl` (ignore untrusted URLs, construct Maps URI from validated lat/lon); fix `unregisterHardwareStateReceiver()`; avoid launching Settings dialogs from background SOS; document realistic hardware/network limits. |
| `app/src/main/java/com/example/woshield/OfflineNightMapView.java` | NightShift | **TAKE `empowher` (fix)** | Compute viewport bounding box dynamically from user GPS + route points instead of hardcoding Nagpur bounds (`21.00..21.25`). |
| `app/src/main/java/com/example/woshield/OfflineSemanticSearchEngine.java` | NightShift | **TAKE `empowher`** | Strong offline TF-IDF + regex search over safe-place records; ensure unknown status visibly marks unverified. |
| `app/src/main/java/com/example/woshield/RoadMapAdapter.java` | NightShift UI | **TAKE `empowher` (fix)** | Remove hardcoded `21.1458, 79.0882` fallback in click listener; handle missing coords gracefully. |
| `app/src/main/java/com/example/woshield/RoadMapStep.java` | NightShift UI | **TAKE `empowher`** | Step model for NightShift itinerary. |
| `app/src/main/java/com/example/woshield/SessionManager.java` | Auth | **MERGE / REFACTOR** | Strip static/demo auth types & `DEMO_UID` fallback; keep single authoritative `SessionManager` backed by `FirebaseAuth` UID & role lookup. |
| `app/src/main/java/com/example/woshield/SmsStatusReceiver.java` | Emergency | **TAKE `empowher`** | Crucial SMS sent vs delivered tracking; integrate with durable emergency outbox status updates (avoid background Toast spam on part failures). |
| `app/src/main/java/com/example/woshield/StaticLoginHelper.java` | Auth (Insecure) | **DROP (Phase 7)** | Hardcoded `"admin123"` / `"user123"` credentials violate Phase 7 & Non-Negotiable Rule 6. Remove from production code and tests. |
| `app/src/main/res/drawable/applogo.png` | Drawable | **TAKE (review branding)** | Standardize app branding to `WoShield` (`wo.png` / updated vector logo). |
| `app/src/main/res/drawable/badge_rounded.xml` | Drawable | **TAKE `empowher`** | Useful rounded badge drawable; align colors with WoShield palette. |
| `app/src/main/res/drawable/bg_icon_badge.xml` | Drawable | **TAKE `empowher`** | Icon container background; align colors. |
| `app/src/main/res/drawable/bg_sos_banner.xml` | Drawable | **TAKE `empowher`** | SOS banner background. |
| `app/src/main/res/drawable/ic_call_end.xml` | Drawable | **TAKE `empowher`** | Used by `IncomingCallActivity`. |
| `app/src/main/res/drawable/ic_navigation.xml` | Drawable | **TAKE `empowher`** | Used by navigation actions & notifications. |
| `app/src/main/res/drawable/ic_search.xml` | Drawable | **TAKE `empowher`** | Used by `Nearby_Safe` semantic search. |
| `app/src/main/res/drawable/shape_circle_node.xml` | Drawable | **TAKE `empowher`** | Used by `item_road_map_step.xml`. |
| `app/src/main/res/layout/activity_incoming_call.xml` | Layout | **TAKE `empowher`** | UI for `IncomingCallActivity`. |
| `app/src/main/res/layout/activity_nearby_sos_alert.xml` | Layout | **TAKE `empowher`** | UI for `NearbySosAlertActivity`. |
| `app/src/main/res/layout/activity_night_plan.xml` | Layout | **TAKE `empowher` (restyle)** | Restyle to white background + WoShield accent & unified bottom nav. |
| `app/src/main/res/layout/dialog_safe_place_navigate.xml` | Layout | **TAKE `empowher` (restyle)** | Restyle + show verification status & source timestamp clearly. |
| `app/src/main/res/layout/item_nearby_safe_place.xml` | Layout | **TAKE `empowher` (restyle)** | Show verified/unverified badge cleanly. |
| `app/src/main/res/layout/item_road_map_step.xml` | Layout | **TAKE `empowher` (restyle)** | Restyle to unified WoShield theme. |
| `app/src/test/java/com/example/woshield/EmergencyContactValidatorTest.java` | Unit Test | **TAKE `empowher`** | Keep & maintain. |
| `app/src/test/java/com/example/woshield/EmergencyMessageFormatterTest.java` | Unit Test | **TAKE `empowher`** | Keep & maintain. |
| `app/src/test/java/com/example/woshield/GeneralSafetyScopeTest.java` | Unit Test | **TAKE `empowher` (update)** | Update assertions for WoShield unified branding/scope. |
| `app/src/test/java/com/example/woshield/NearbySeedHelperTest.java` | Unit Test | **TAKE `empowher` (update)** | Update alongside `NearbySeedHelper` refactoring. |
| `app/src/test/java/com/example/woshield/SessionManagerTest.java` | Unit Test | **TAKE `empowher` (update)** | Update to enforce real `FirebaseAuth` UID session semantics. |
| `app/src/test/java/com/example/woshield/StaticLoginHelperTest.java` | Unit Test | **DROP (Phase 7)** | Remove when `StaticLoginHelper` is removed. |

### 4.3 Modified Files Present in Both Branches (85 files)

| File | Category | Decision | Rationale & Phase Action |
|---|---|---|---|
| `.gitignore` | Config | **TAKE `empowher`** | Adds `keystore.properties`, `*.jks`, `*.keystore` exclusions. |
| `.idea/deploymentTargetSelector.xml` | IDE | **KEEP `main` (or ignore)** | Avoid committing user-specific IDE target churn. |
| `README.md` | Docs | **MERGE (Phase 10)** | Start from `origin/main` comprehensive WoShield structure and update to reflect actual unified features, tests, and limitations. |
| `app/.gitignore` | Config | **TAKE `empowher`** | Ignores `/release` and `*.apk` so binaries aren't committed. |
| `app/build.gradle` | Build | **MERGE** | Keep `origin/main` `firebase-messaging` (and `places`/`play-services-auth` if used, or clean unused), add `empowher` `swiperefreshlayout` + `signingConfigs.release` + `minifyEnabled`/`shrinkResources`, add Room + WorkManager + `BuildConfig` API key injection (Phase 4/7). |
| `app/google-services.json` | Firebase | **HOLD / VERIFY** | Divergent Firebase projects (`woshield-bc86f` vs `empowher-c7f43`). Must verify intended project before committing. |
| `app/proguard-rules.pro` | Build | **TAKE `empowher` (extend)** | Keep Gson/Retrofit/Firebase RTDB/Cloudinary rules; add rules for Room/WorkManager/FCM models. |
| `app/src/main/AndroidManifest.xml` | Manifest | **MERGE** | Combine `origin/main` WoShield theme + activities with `empowher` `NightPlanActivity`, `NearbySosAlertActivity`, `IncomingCallActivity`, `BuzzerTimerService`, `SmsStatusReceiver`, BLE/Wi-Fi permissions; remove dropped activities (`ContactsActivity`, `WebViewActivity`, `BackgroundVoiceService`, `GeofenceBroadcastReceiver`); add `<provider>` for `FileProvider`; restrict `BuzzerActivity` export; secure `VideoRecordingService`/`PowerButtonService` foreground types. |
| `app/src/main/java/com/example/woshield/AdminDashboard.java` | Admin | **MERGE** | Keep `empowher` clean logout (`clearSession` + `signOut`), enforce Firebase admin role verification on entry, add safe-place verification & community report moderation entry points. |
| `app/src/main/java/com/example/woshield/BuzzerActivity.java` | Emergency | **MERGE** | Keep `empowher`'s `SmsHelper.getSavedEmergencyNumbers(this)` reuse; integrate with `EmergencyDispatcher` & `BuzzerTimerService`. |
| `app/src/main/java/com/example/woshield/BuzzerTimerService.java` | Emergency | **MERGE** | Keep `empowher`'s package-scoped intents (`.setPackage(...)`) and `EmergencyLocationHelper` + `EmergencyMessageFormatter` + `SmsHelper`, then route through `EmergencyDispatcher` so Firebase + outbox + SMS all stay unified. |
| `app/src/main/java/com/example/woshield/ChatAdapter.java` | Safety Companion | **KEEP `main`** | Retains explicit `textColor` (`white` / `midnight_slate`) alongside bubble drawables (`empowher` dropped `setTextColor` leaving comments). |
| `app/src/main/java/com/example/woshield/ChatBotActivity.java` | Safety Companion | **TAKE `empowher` (harden)** | Keeps Groq multi-turn companion + offline fallback (and removes `origin/main` hardcoded SambaNova key); add WoShield branding + clear emergency disclaimer + immediate SOS shortcut. |
| `app/src/main/java/com/example/woshield/CheckInDeadlineReceiver.java` | Check-In | **MERGE** | Keep `origin/main` + `empowher` routing, update brand string to WoShield, and route missed-checkin escalation through unified `EmergencyDispatcher` + `SafetyIntelligenceEngine`. |
| `app/src/main/java/com/example/woshield/ContactAdapter.java` | Emergency | **TAKE `empowher`** | Uses `optString` safely and `holder.getAdapterPosition()` with `NO_POSITION` guard to fix RecyclerView index bugs. |
| `app/src/main/java/com/example/woshield/DemoDataSeeder.java` | Demo/Debug | **MERGE (gate to debug)** | Remove hardcoded demo bypasses from production (`BuildConfig.DEBUG` guard only if retained for dev). Do not hardcode user identities/coordinates into operational flows. |
| `app/src/main/java/com/example/woshield/EmergencyContactActivity.java` | Emergency | **TAKE `empowher`** | Fixes index/editing bugs and enforces `EmergencyContactValidator`. |
| `app/src/main/java/com/example/woshield/EmergencyHelper.java` | Emergency | **MERGE (refactor to `EmergencyDispatcher`)** | Keep `origin/main`'s immediate non-blocking SOS dispatch & `isSosDispatching` mutex + `empowher`'s `OfflineEmergencyManager`/`MovementTrailTracker` integration; **remove** the 4.5s+3.5s audio/Cloudinary blocking delay and hardcoded Nagpur fallback (`21.14580, 79.08820`). |
| `app/src/main/java/com/example/woshield/FakeCallActivity.java` | Safety Tool | **TAKE `empowher` (harden)** | Preserves caller/delay chips, glow animation, and `IncomingCallActivity` launch; externalize preset caller strings & remove hardcoded fake phone numbers if personal. |
| `app/src/main/java/com/example/woshield/FamilyCircleRepository.java` | Family | **KEEP `main` (extend carefully)** | Restore `origin/main` strict `auth.getCurrentUser()` guard (rejecting unauthenticated access instead of `"ananya.sharma@woshield.org"` fallback); carefully govern any direct emergency contact link without granting unsolicited `CirclePermissions`. |
| `app/src/main/java/com/example/woshield/FamilyDashboardActivity.java` | Family | **MERGE** | Keep `origin/main`'s email invitation flow with granular `CirclePermissions` checkboxes + TTL expiry; merge `empowher`'s `onRemoveMember` UX, relationship display, and offline local caching only for authenticated user's synced roster (not bypassing consent). |
| `app/src/main/java/com/example/woshield/FamilyDashboardAdapter.java` | Family UI | **TAKE `empowher` (align)** | Keeps relationship/phone display + explicit remove button while respecting `CirclePermissions` visibility & stale-location warnings. |
| `app/src/main/java/com/example/woshield/FamilyMember.java` | Family Model | **KEEP `main`** | Retains `"Protected on WoShield Network"` string. |
| `app/src/main/java/com/example/woshield/Helpline.java` | Companion | **TAKE `empowher`** | Adds `112`, `101`, `14567`, `1930` handlers alongside `1091`, `181`, `100`, `108`, `1098`. |
| `app/src/main/java/com/example/woshield/HomePage.java` | UI / Core | **MERGE** | Restore `origin/main`'s `SafetyDecisionRepository` status card + `CheckInRepository` pending check-in banner + WoShield theme + hold/tap immediate SOS; integrate NightShift Navigator shortcut, voice protection status, and offline mesh status cleanly; remove hardcoded Nagpur weather/OSRM calls from Home. |
| `app/src/main/java/com/example/woshield/LoginActivity.java` | Auth | **MERGE (harden)** | Keep `empowher`'s `SmsHelper` + `EmergencyLocationHelper` + `EmergencyMessageFormatter` for Offline SOS; **remove** `StaticLoginHelper` static passwords and `DemoDataSeeder` dashboard bypass cards from production login. |
| `app/src/main/java/com/example/woshield/MapsActivity.java` | Navigation | **MERGE** | Keep `empowher`'s `OfflineNightMapView` fallback, `DangerZones` status-colored markers, and listener cleanup in `onDestroy()`; **remove** hardcoded `USER_LAT`/`USER_LON` (`21.14580, 79.08820`) and hardcoded Pune/Nagpur fallback routines/safe places; integrate `SafetyIntelligenceEngine` corridor monitoring. |
| `app/src/main/java/com/example/woshield/Nearby_Safe.java` | Safe Places | **MERGE (harden)** | Keep `empowher`'s Material bottom-sheet UI, Google Maps direction launch, and `OfflineSemanticSearchEngine` fallback; remove hardcoded `DEFAULT_LAT`/`DEFAULT_LON` fallback, mark CSV/unverified records transparently, and integrate verified Firebase `safePlaces` (or Places API when configured). |
| `app/src/main/java/com/example/woshield/PrivacyMemberAdapter.java` | Privacy UI | **TAKE `empowher`** | Graceful phone/email display fallback. |
| `app/src/main/java/com/example/woshield/ProfileActivity.java` | Profile | **MERGE** | Keep `FirebaseAuth` guard, unified user profile/session info, and clean logout. |
| `app/src/main/java/com/example/woshield/RoutineActivity.java` | Journey | **MERGE** | Gate with authenticated session (no unauthenticated demo bypass in prod). |
| `app/src/main/java/com/example/woshield/RoutineFormActivity.java` | Journey | **MERGE** | Gate with authenticated session. |
| `app/src/main/java/com/example/woshield/SOSLog.java` | Emergency Model | **TAKE `empowher` (clean)** | Keep rich telemetry fields (`alertId`, `triggerSource`, `movementTrail`, `contactsAlerted`, `syncedFromOffline`); remove hardcoded `"PCR Van #09"` & `2.1` ETA defaults. |
| `app/src/main/java/com/example/woshield/SOSLogAdapter.java` | UI Adapter | **TAKE `empowher`** | Safe timestamp parsing preventing `NumberFormatException` crashes. |
| `app/src/main/java/com/example/woshield/SafePlace.java` | Model | **MERGE (extend)** | Combine `origin/main` ownership/trusted fields with `empowher` timestamp, plus Phase 3 Module 4 metadata (`sourceUrl`, `verificationStatus`, `verifiedAt`, `operatingHours`, `contactPhone`, `expiresAt`). |
| `app/src/main/java/com/example/woshield/SafePlaceAdapter.java` | UI Adapter | **TAKE `empowher` (extend)** | Keeps direct Navigate action button; add visible verification status badge. |
| `app/src/main/java/com/example/woshield/SafeStopsActivity.java` | Safe Places | **MERGE** | Keeps `empowher` Google Maps navigation dialog & `Nearby_Safe` link while enforcing authenticated UID and verification metadata. |
| `app/src/main/java/com/example/woshield/SecuritySuggestionsActivity.java` | Companion | **TAKE `empowher`** | Adds commute/transit & medical/senior guidelines cleanly. |
| `app/src/main/java/com/example/woshield/ShakeDetector.java` | Emergency | **TAKE `empowher`** | Adds null-sensor guard and `unregisterSensor()` to prevent sensor leaks. |
| `app/src/main/java/com/example/woshield/SignupActivity.java` | Auth | **TAKE `empowher` (harden)** | Removes hardcoded `"9975819201"` shake SMS target, adds `onDestroy` sensor unregistration, routes shake alert through unified `EmergencyDispatcher` + `FirebaseAuth` session. |
| `app/src/main/java/com/example/woshield/SmsHelper.java` | Emergency | **TAKE `empowher`** | Major reliability upgrade (default SMS subId, multipart intents, `SmsStatusReceiver`, normalized validation). |
| `app/src/main/java/com/example/woshield/SplashActivity.java` | Launch | **TAKE `empowher` (harden)** | Prevents Handler memory leaks on `onDestroy()` and routes via unified `SessionManager` (without static/demo auth). |
| `app/src/main/java/com/example/woshield/SurakshaService.java` | Voice AI | **MERGE** | Keep `empowher`'s `MovementTrailTracker` + `EmergencyMessageFormatter` + `SmsHelper`; ensure SOS dispatch does NOT wait for 4.5s audio/upload, add configurable sensitivity/consent/phrases & optional cloud verification without suppressing manual SOS. |
| `app/src/main/java/com/example/woshield/SurakshaVoiceAI.java` | Voice AI | **TAKE `empowher` (extend)** | Adds medical emergency & ambulance phrases; add configurable phrases, sensitivity, confidence, and explanation output (Module 2). |
| `app/src/main/java/com/example/woshield/WalkWithMeActivity.java` | Journey | **MERGE** | Enforce explicit `FirebaseAuth` UID & active `SharingSession` consent before publishing to `LiveLocations/{uid}`. |
| `app/src/main/java/com/example/woshield/WoShieldApplication.java` | Application | **TAKE `empowher` (harden)** | Keeps safe `MapsInitializer` fallback and network flush callback; gate `OfflineMeshSosManager.startMeshReceiver()` behind explicit user opt-in + runtime permissions. |
| `app/src/main/res/drawable/bg.xml` | Drawable | **KEEP `main` (restyle)** | Restyle to white/WoShield palette. |
| `app/src/main/res/drawable/bot_bubble_bg.xml` | Drawable | **KEEP `main` (restyle)** | Light theme contrast matching `ChatAdapter`. |
| `app/src/main/res/drawable/circle_red.xml` | Drawable | **KEEP `main`** | Clean semantic emergency red. |
| `app/src/main/res/drawable/fake_call.jpg` | Drawable | **TAKE `empowher`** | Compressed 46 KB vs 138 KB (smaller APK, verify visual quality). |
| `app/src/main/res/drawable/rounded_edittext.xml` | Drawable | **KEEP `main`** | Matches light white/border Material styling. |
| `app/src/main/res/drawable/user_bubble_bg.xml` | Drawable | **KEEP `main`** | Matches `#6D4AFF` WoShield accent. |
| `app/src/main/res/layout/activity_admin_dashboard.xml` | Layout | **KEEP `main` (extend)** | Consistent white/WoShield palette; add Safe Place verification & moderation cards. |
| `app/src/main/res/layout/activity_buzzer.xml` | Layout | **MERGE** | Keep `origin/main` WoShield clean styling + `empowher` layout improvements. |
| `app/src/main/res/layout/activity_chat_bot.xml` | Layout | **MERGE** | White/WoShield theme + clear emergency disclaimer header. |
| `app/src/main/res/layout/activity_danger_zone_approval.xml` | Layout | **KEEP `main`** | Consistent WoShield theme. |
| `app/src/main/res/layout/activity_emergency_contact.xml` | Layout | **MERGE** | Clean WoShield theme + validation hints. |
| `app/src/main/res/layout/activity_fake_call.xml` | Layout | **TAKE `empowher` (restyle)** | Caller/delay selector chips & countdown UI restyled to white/WoShield palette. |
| `app/src/main/res/layout/activity_helpline.xml` | Layout | **TAKE `empowher` (restyle)** | Includes `112`, `101`, `14567`, `1930` cards restyled to WoShield theme. |
| `app/src/main/res/layout/activity_home_page.xml` | Layout | **MERGE (Phase 8)** | Unify around Phase 8 primary dashboard (SOS control, safety status, active journey, voice protection, quick shortcuts, trusted contacts, recent emergency activity) with white background + `#6D4AFF`. |
| `app/src/main/res/layout/activity_login.xml` | Layout | **KEEP `main` (clean)** | Remove `cardNavUserDashboard`/`cardNavFamilyDashboard`/`cardNavAdminDashboard`/`btnSeedDemoData` demo bypass cards from production UI. |
| `app/src/main/res/layout/activity_maps.xml` | Layout | **MERGE** | Include `OfflineNightMapView` toggle & clean WoShield styling. |
| `app/src/main/res/layout/activity_nearby_safe.xml` | Layout | **TAKE `empowher` (restyle)** | Material map + search + bottom sheet restyled to WoShield white/accent theme. |
| `app/src/main/res/layout/activity_privacy_center.xml` | Layout | **KEEP `main` (verify 2-line diff)** | Consistent WoShield light theme. |
| `app/src/main/res/layout/activity_profile.xml` | Layout | **KEEP `main` (restyle)** | Consistent WoShield light theme + bottom nav integration. |
| `app/src/main/res/layout/activity_safe_stops.xml` | Layout | **TAKE `empowher` (restyle)** | Includes `btn_empty_find_safe_places` shortcut; align palette. |
| `app/src/main/res/layout/activity_security_suggestions.xml` | Layout | **KEEP `main`** | Clean WoShield theme. |
| `app/src/main/res/layout/activity_signup.xml` | Layout | **KEEP `main`** | Clean WoShield theme. |
| `app/src/main/res/layout/activity_sos_logs.xml` | Layout | **KEEP `main`** | Clean WoShield theme. |
| `app/src/main/res/layout/activity_splash.xml` | Layout | **KEEP `main` (update)** | WoShield branding. |
| `app/src/main/res/layout/activity_voice_help.xml` | Layout | **KEEP `main`** | Clean WoShield theme. |
| `app/src/main/res/layout/activity_walk_with_me.xml` | Layout | **KEEP `main` (extend)** | Add journey start/stop, duration & consent indicator. |
| `app/src/main/res/layout/dialog_invite_member.xml` | Layout | **KEEP `main`** | Retains email + granular `CirclePermissions` checkboxes + duration selector (instead of `empowher` consent bypass). |
| `app/src/main/res/layout/feedback2.xml` | Layout | **KEEP `main` (improve)** | Clean WoShield theme; replace raw email input with authenticated UID + structured report fields. |
| `app/src/main/res/layout/item_chat_message.xml` | Layout | **KEEP `main`** | Clean chat bubble item. |
| `app/src/main/res/layout/item_contact.xml` | Layout | **KEEP `main`** | Clean contact row. |
| `app/src/main/res/layout/item_danger_zone.xml` | Layout | **KEEP `main` (extend)** | Add credibility, expiry & evidence summary fields for Admin moderation. |
| `app/src/main/res/layout/item_family_member.xml` | Layout | **MERGE** | Combine `origin/main` permissions/status layout with `empowher` remove button & relationship subtitle. |
| `app/src/main/res/layout/item_guideline.xml` | Layout | **KEEP `main`** | Clean WoShield theme. |
| `app/src/main/res/layout/item_privacy_member.xml` | Layout | **TAKE `empowher` (restyle)** | Minor phone/email layout update aligned to WoShield colors. |
| `app/src/main/res/layout/item_safe_place.xml` | Layout | **TAKE `empowher` (restyle)** | Includes `btn_navigate_place` button + verification status badge. |
| `app/src/main/res/layout/item_sos_log.xml` | Layout | **KEEP `main` (extend)** | Show alert ID, sync/delivery status & trigger source. |
| `app/src/main/res/menu/bottom_nav_menu.xml` | Menu | **MERGE (Phase 8)** | Standardize 5 primary tabs: `Home`, `Journey`, `Family Circle`, `Community`, `Profile`. |
| `app/src/main/res/values-night/themes.xml` | Theme | **KEEP `main` (update)** | Consistent single WoShield accent theme. |
| `app/src/main/res/values/colors.xml` | Theme | **KEEP `main` (extend)** | Retain clean WoShield 3-color palette (white + `#6D4AFF` Royal Violet + `#243047` Midnight Slate + semantic status colors); add `confidence_*` tokens cleanly without yellow/magenta conflicts. |
| `app/src/main/res/values/strings.xml` | Strings | **MERGE** | Use **WoShield** app name (`origin/main`) while keeping generalized safety/NightShift strings (`empowher`, removing `facebook_app_id` placeholders if unused). |
| `app/src/main/res/values/themes.xml` | Theme | **KEEP `main` (extend)** | `Theme.WoShield` as primary white-surface Material 3 theme; keep `Widget.Woshield.*` component styles. |

### 4.4 Identical Shared Files Across Both Branches (151 files)

All 151 identical files remain intact from `origin/main` (and will be refactored into the modular package structure and security-hardened in Phases 3–8):

- **IDE & Gradle Wrapper (16)**: `.idea/.gitignore`, `.idea/.name`, `.idea/AndroidProjectSystem.xml`, `.idea/compiler.xml`, `.idea/gradle.xml`, `.idea/migrations.xml`, `.idea/misc.xml`, `.idea/runConfigurations.xml`, `.idea/vcs.xml`, `build.gradle`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`, `gradlew`, `gradlew.bat`, `settings.gradle` -> **KEEP**.
- **Java Classes (38)** — **KEEP (harden in Phases 3–7)**:
  - *Intelligence Engine*: `SafetyContext.java`, `SafetyDecision.java`, `SafetyIntelligenceEngine.java`, `SafetyRuleConfig.java`, `SafetySignal.java`
  - *Smart Check-In & Routines*: `CheckIn.java`, `CheckInRepository.java` *(remove `DEMO_UID` fallback)*, `CheckInScheduler.java`, `Routine.java`, `RoutineAdapter.java`, `RoutineReminderReceiver.java`, `RoutineRepository.java` *(remove `DEMO_UID` fallback)*, `RoutineScheduler.java`, `SmartCheckInActivity.java`
  - *Family Circle & Privacy*: `CircleInvitation.java`, `CirclePermissions.java`, `FamilyAlert.java`, `FamilyAlertRepository.java` *(audit RTDB path casing)*, `PrivacyActivityLog.java`, `PrivacyActivityLogAdapter.java`, `PrivacyCenterActivity.java`, `PrivacyRepository.java` *(remove `DEMO_UID` fallback)*, `SharingSession.java`, `SharingSessionAdapter.java`
  - *Community, Auth, Evidence & Core*: `BookActivity.java` *(require UID + validation)*, `ChatMessage.java`, `CloudinaryHelper.java` *(remove hardcoded API secret/key!)*, `DangerZoneAdapter.java`, `DangerZoneApprovalActivity.java` *(require admin auth)*, `Dataholder.java`, `Guideline.java`, `GuidelineAdapter.java`, `PowerButtonService.java` *(fix lifecycle/FG service)*, `SOSLogActivity.java` *(scope to UID)*, `SafePlaceRepository.java` *(remove `DEMO_UID` fallback)*, `User.java`, `VideoRecordingService.java` *(fix main-thread `Thread.sleep(10000)` ANR + storage security)*, `VoiceHelp.java` *(add `FileProvider` in manifest)*, `BuzzerAlarmReceiver.java`
- **Test (1)**: `app/src/test/java/com/example/woshield/SafetyIntelligenceEngineTest.java` -> **KEEP & EXPAND**.
- **Resources & XML (96)**:
  - *Animation (1)*: `app/src/main/res/anim/fade_in.xml` -> **KEEP**
  - *Drawables (54)*: `add_contacts.xml`, `badge_emergency.xml`, `badge_routine.xml`, `badge_safe.xml`, `baseline_call_24.xml`, `chat_icon.xml`, `emergency.xml`, `emergency_contact.xml`, `fake_siren.xml`, `gif_splash.gif`, `helpline.xml`, `ic_add.xml`, `ic_alert_triangle.xml`, `ic_arrow_back.xml`, `ic_assistance_hand.xml`, `ic_check_circle.xml`, `ic_chevron_right.xml`, `ic_close_circle.xml`, `ic_delete.xml`, `ic_delete_sweep.xml`, `ic_edit.xml`, `ic_email.xml`, `ic_emergency_sos.xml`, `ic_family_group.xml`, `ic_history.xml`, `ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_location_pin.xml`, `ic_mail.xml`, `ic_nav_circle.xml`, `ic_nav_home.xml`, `ic_nav_journey.xml`, `ic_nav_profile.xml`, `ic_password.xml`, `ic_phone.xml`, `ic_routine.xml`, `ic_safe_stop.xml`, `ic_shield_lock.xml`, `ic_shield_logo.xml`, `ic_smart_checkin.xml`, `ic_time.xml`, `ic_trusted_star.xml`, `logo.png`, `logout.xml`, `logout_icon.xml`, `map_icon.xml`, `maps_icon.xml`, `nearby_safe.xml`, `profile_icon.xml`, `rounded_corner.xml`, `safe_zone.xml`, `security_icon.xml`, `shape_dot_purple.xml`, `siren_play.xml`, `siren_stop.xml`, `user.xml`, `voice.xml`, `wo.png` (58 items) -> **KEEP** (audit unused legacy icons during Phase 8).
  - *Layouts (11)*: `activity_family_dashboard.xml`, `activity_routine.xml`, `activity_routine_form.xml`, `activity_smart_check_in.xml`, `dialog_edit_permissions.xml`, `dialog_safe_place_form.xml`, `dialog_start_sharing.xml`, `item_family_alert.xml`, `item_privacy_log.xml`, `item_routine.xml`, `item_sharing_session.xml` -> **KEEP** (restyle to unified WoShield palette if needed).
  - *Menus (1)*: `home_menu.xml` -> **KEEP**
  - *Mipmaps & Raw & Values & XML (22)*: `mipmap-anydpi-v26/ic_launcher*.xml`, `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher*.webp` (17), `raw/siren.wav`, `values/dimens.xml`, `values/ic_launcher_background.xml`, `xml/backup_rules.xml`, `xml/data_extraction_rules.xml`, `xml/provider_paths.xml` -> **KEEP** (configure `backup_rules.xml` & `data_extraction_rules.xml` in Phase 7 to exclude sensitive prefs/queues).

---

## 5. Unresolved Issues Requiring Confirmation Before Phase 2–10 Execution

1. **Intended Firebase Project (`app/google-services.json`)**: `origin/main` points to `woshield-bc86f`, while `empowher-ui-sms-update` points to `empowher-c7f43`. Confirm which project should be active in `integration/woshield-unified`.
2. **Stale Local `main` vs `origin/main`**: Local `main` is at `eb3c4d9`, while `origin/main` is at `5c9e790`. Confirm creating `integration/woshield-unified` directly from `origin/main` (`5c9e790`) while leaving original `main` and `empowher-ui-sms-update` intact.
3. **Commit Message Format on `integration/woshield-unified`**: `AGENTS.md` on `origin/main` enforces empty commit messages (`--allow-empty-message -m ""`), while Master Prompt Rule 14 specifies small, logical commits. Confirm whether commits on `integration/woshield-unified` should use descriptive logical messages or empty commit messages.
4. **Demo / Debug Seeding Policy**: Phase 7 mandates removing static login credentials (`StaticLoginHelper`) and demo auth from production builds. Confirm whether `DemoDataSeeder` should be completely removed or restricted strictly to `BuildConfig.DEBUG` with real `FirebaseAuth` anonymous/authenticated accounts.
5. **Cloud Functions & Real-Device Testing Scope**: Local environment has JDK 17, Android SDK, Firebase CLI (`firebase`), and 2 Android emulators (`Resizable_Experimental`, `rohits`), with **0 physical Android devices attached**. Real-device BLE/SIM-SMS testing will require a connected physical device, and any Firebase Cloud Functions / API key proxy deployment requires target Firebase Blaze/CLI credentials.

---

## 6. Post-Audit Execution Summary (Decisions A1–A4 Applied)

| Audit Decision Item | Final Resolution Executed on `integration/woshield-unified` |
|---|---|
| **A1 — Firebase Project & Database** | Originally integrated with `woshield-bc86f` and subsequently connected to active project **`woshield-48a63`** (`app/google-services.json`, `storage_bucket = woshield-48a63.firebasestorage.app`, `.firebaserc`) with full Cloud Firestore support (`firestore.rules`, `firestore.indexes.json`, `firebase.json`, `FIREBASE_SCHEMA.md`, `functions/index.js`, Android BOM `35.1.0` / `firebase-firestore`, and ESP32 hardware firmware). |
| **A2 — Integration Base** | Created `integration/woshield-unified` directly from `origin/main` (`5c9e7905`); preserved `main` and `empowher-ui-sms-update` untouched without force-push. |
| **A3 — Logical Commits** | Executed small, descriptive per-phase commits across Phases 1–10 on `integration/woshield-unified`. |
| **A4 — Demo Seeding & Auth** | Deleted `StaticLoginHelper.java` & `StaticLoginHelperTest.java`; gated `DemoDataSeeder` & debug cards strictly behind `BuildConfig.DEBUG && DemoDataSeeder.isDemoMode(...)`; removed shared Firebase auto-seeding (`NearbySeedHelper.seedIfEmpty` disabled in production). |

