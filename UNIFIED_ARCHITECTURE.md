# WoShield Unified Platform Architecture (`UNIFIED_ARCHITECTURE.md`)

WoShield is a native Java 8 Android XML safety application combining immediate multi-channel emergency dispatch, acoustic AI monitoring, deterministic safety rules evaluation, NightShift route analysis, consent-gated Family Circle monitoring, privacy controls, community moderation, and durable Room + WorkManager offline resilience.

---

## 1. High-Level Package & Dependency Structure

To preserve existing manifest and layout component names while isolating domain responsibilities cleanly behind single authoritative implementations, `com.example.woshield` organizes shared contracts and engines under modular subpackages accessed via `ServiceLocator`:

```
com.example.woshield/
├── core/
│   ├── AppExecutors.java                  # Shared single-disk-IO and network executors
│   ├── LocationManager.java               # Authoritative location acquisition contract
│   ├── UnifiedLocationManager.java        # Bounded FusedLocation getCurrentLocation + getLastLocation fallback & NaN/0-coord guards
│   ├── ResultCallback.java                # Generic typed async callback
│   └── ServiceLocator.java                # Singleton owner for AuthService, UserSessionManager, LocationManager, EmergencyDispatchService
├── auth/
│   ├── AuthService.java                   # FirebaseAuth contract
│   ├── FirebaseAuthService.java           # Single Firebase Authentication adapter
│   ├── UserSessionManager.java            # Single authoritative UID / role / authentication check
│   └── PermissionValidator.java           # Runtime OS permission & time-injected CirclePermissions validator
├── data/local/
│   ├── WoShieldDatabase.java              # Room v1 database ("woshield_local.db", schema exported)
│   ├── PendingEmergencyEventEntity.java   # Outbox & SMS sent/delivered state model
│   ├── PendingEmergencyDao.java           # Outbox upsert, SMS status update & cloud sync queries
│   ├── ReplayGuardEntity.java             # Offline packet deduplication & rate-window record
│   ├── ReplayGuardDao.java                # Idempotent packet insert & expiry pruning
│   ├── SafetyAuditLogEntity.java          # Privacy & safety audit trail entity
│   └── SafetyAuditLogDao.java             # Audit persistence & TTL pruning
├── emergency/
│   ├── EmergencyDispatchService.java      # Authoritative SOS dispatch interface
│   ├── EmergencyDispatcher.java           # Non-blocking SOS coordinator (Local Room -> SMS -> Mesh -> WorkManager sync)
│   ├── EmergencyOutboxSyncWorker.java     # WorkManager idempotent sync to emergencyAlerts/{alertId} & alerts/{uid}/{alertId}
│   ├── DuplicateAlertSuppressor.java      # Cooldown & hierarchical override (Manual SOS never blocked)
│   ├── AlertIdGenerator.java              # Deterministic collision-resistant `ws_<ts>_<tag>_<hash>_<nonce>` IDs
│   └── MeshPacketValidator.java           # WOSHIELD_OFFLINE_SOS_V1 codec, SHA-256 digest, 120s window, rate limiter & URL sanitizer
├── voice/
│   ├── VoiceThreatEngine.java             # Contract for acoustic threat analysis & false-positive feedback
│   ├── VoiceProtectionConfig.java         # User-configurable triggers, sensitivity & cloud analysis flag
│   └── VoicePredictionResult.java         # Structured threat category, confidence & explanation payload
├── intelligence/
│   ├── SafetyDecisionService.java         # Contract for deterministic safety evaluation
│   └── UnifiedSafetyIntelligenceEngine.java # Bridge over non-downgrading `SafetyIntelligenceEngine`
├── checkin/
│   ├── CheckInService.java                # Smart check-in lifecycle & journey evaluation contract
│   └── SmartCheckInManager.java           # CheckInRepository + CheckInScheduler + Intelligence escalation bridge
├── family/
│   ├── FamilyAuthorizationService.java    # Contract for family guardian/ward membership & permissions
│   └── FirebaseFamilyAuthorizationService.java # Firebase-backed authorization queries via FamilyCircleRepository
├── community/
│   └── CommunityReportRepository.java     # Privacy-masked danger-zone submissions, 150m duplicate suppression & expiry
├── admin/
│   └── AdminModerationService.java        # Admin report moderation, safe-place verification & aggregate counts
├── notifications/
│   └── WoShieldFirebaseMessagingService.java # FCM token sync & high-priority SOS/Circle push alerts
└── ui/components/
    └── BottomNavController.java           # Unified 5-tab navigation controller across Home, Journey, Circle, Community, Profile
```

---

## 2. Single Authoritative Implementations (No Competing Pipelines)

1. **Emergency Dispatch (`EmergencyDispatcher`)**:
   - All manual hold-to-SOS, 3x Power Button (`PowerButtonService`), Shake (`ShakeDetector`), Siren Timer expiration (`BuzzerTimerService`), Voice AI threat (`SurakshaService`), Chatbot quick-SOS (`ChatBotActivity`), Login offline SOS (`LoginActivity`), Signup shake SOS (`SignupActivity`), and Smart Check-In escalation (`SmartCheckInManager`) converge on `ServiceLocator.getInstance(context).getEmergencyDispatcher()`.
   - Legacy helpers (`EmergencyHelper`, `OfflineEmergencyManager`) delegate into `EmergencyDispatcher`.
   - **Never waits** for AI analysis, audio recording, video upload, or map routing: it assigns a unique `alertId`, persists a `PendingEmergencyEventEntity` row in Room, fans out multipart SMS immediately via `SmsHelper`, optionally broadcasts an anonymized packet via `OfflineMeshSosManager`, and enqueues `EmergencyOutboxSyncWorker`.
2. **Authentication & Session (`FirebaseAuthService` & `UserSessionManager` / `SessionManager`)**:
   - Uses Firebase Authentication UID (`getCurrentUid()`) across repositories (`CheckInRepository`, `PrivacyRepository`, `RoutineRepository`, `SafePlaceRepository`, `FamilyCircleRepository`, `SafetyDecisionRepository`, `CommunityReportRepository`).
   - Debug demo fallback is strictly disabled in release builds (`BuildConfig.DEBUG && DemoDataSeeder.isDemoMode(...)`).
3. **Location Acquisition (`UnifiedLocationManager`)**:
   - Wraps bounded `FusedLocationProviderClient` resolution and strict coordinate validity filtering (`isValidLatLng`, rejecting `0,0`, `NaN`, infinite, and out-of-range latitude/longitude values).

---

## 3. End-to-End Emergency & Outbox Flow

```mermaid
flowchart LR
    Trigger["SOS / Power / Shake / Voice / Timer / Check-In"] --> Suppressor["DuplicateAlertSuppressor (Manual SOS never suppressed)"]
    Suppressor --> IdGen["AlertIdGenerator (`ws_...`)"]
    IdGen --> Room[("Room PendingEmergencyDao (Durable Outbox)")]
    Room --> Sms["SmsHelper -> SmsStatusReceiver (SENT vs DELIVERED vs FAILED)"]
    Room --> Mesh["OfflineMeshSosManager (WOSHIELD_OFFLINE_SOS_V1 UDP/BLE)"]
    Room --> Worker["WorkManager EmergencyOutboxSyncWorker (Connected constraint)"]
    Worker --> FS[("Cloud Firestore emergencyAlerts/{alertId} & Users/{uid}/alerts/{alertId}")]
    Pendant["ESP32-S3 Pendant Hardware SOS"] --> FS
    FS --> CF["Cloud Function fanoutSosToFamilyCircle"]
    CF --> FCM["WoShieldFirebaseMessagingService -> Authorized Guardians"]
```

---

## 4. Application Modules Summary

| Module | Primary Screens & Classes | Core Guarantees |
|---|---|---|
| **1. Emergency Core** | `HomePage`, `BuzzerActivity`, `BuzzerTimerService`, `PowerButtonService`, `EmergencyDispatcher`, `EmergencyOutboxSyncWorker`, `SmsHelper`, `SmsStatusReceiver`, `SOSLogActivity` | Immediate non-blocking dispatch, durable local Room persistence, SENT vs DELIVERED tracking, duplicate suppression without silencing Manual SOS. |
| **2. Suraksha Voice AI & Evidence** | `SurakshaService`, `SurakshaVoiceAI`, `VoiceThreatEngine`, `AudioEvidenceRecorder`, `VideoRecordingService`, `VoiceHelp` | Configurable distress keywords & sensitivity, on-device fallback classification, confidence/explanation output, manual SOS always overrides AI, recording gated behind explicit consent & runtime permissions. |
| **3. Safety Intelligence Engine** | `SafetyIntelligenceEngine`, `UnifiedSafetyIntelligenceEngine`, `SafetyDecisionRepository`, `SafetyContext`, `SafetyDecision`, `SafetyRuleConfig` | Deterministic, non-downgrading rules hierarchy; GPS accuracy & staleness checks; 3-sample sustained route deviation; configurable arrival grace periods; deduplicated warnings. |
| **4. NightShift Navigator** | `NightPlanActivity`, `NightPlanEngine`, `NightSafetyAiModel`, `NightOwlMathematicalRouter`, `NightOwlCsvRepository`, `NightOwlRecord`, `OfflineNightMapView`, `MapsActivity`, `SafeStopsActivity`, `Nearby_Safe` | Live permission-granted GPS only (no hardcoded default origin); user-selected destination (`null` if unresolved); real hazard circles from Firebase; explicit provenance labels (`VERIFIED`, `PROBABLE`, `OUTDATED`, `UNVERIFIED`). |
| **5. Walk With Me & Smart Check-In** | `WalkWithMeActivity`, `SmartCheckInActivity`, `SmartCheckInManager`, `RoutineActivity`, `RoutineFormActivity`, `CheckInScheduler`, `CheckInDeadlineReceiver` | UID-authenticated time-bounded sharing sessions, atomic check-in state transitions (`STATUS_PENDING` -> terminal state), alarm deadline + grace escalation. |
| **6. Family Guardian Circle** | `FamilyDashboardActivity`, `FamilyCircleRepository`, `FamilyAlertRepository`, `FirebaseFamilyAuthorizationService`, `PermissionValidator`, `CirclePermissions`, `CircleInvitation` | Consent-based email invitations, time-expiring & granular per-member permissions, mutual membership revocation, instant emergency acknowledgement & ward monitoring. |
| **7. Community Safety Network** | `BookActivity`, `Nearby_Safe`, `CommunityReportRepository`, `OfflineMeshSosManager`, `NearbySosAlertActivity`, `MeshPacketValidator` | Privacy-masked reporter aliases, 150m duplicate zone detection, TTL expiry, admin moderation states (`pending`/`approved`/`rejected`), hardened nearby Wi-Fi/BLE SOS packets with replay/rate guards. |
| **8. Privacy Center** | `PrivacyCenterActivity`, `PrivacyRepository`, `SharingSession`, `PrivacyActivityLog`, `SafetyAuditLogDao` | Per-member permission controls, temporary TTL sharing sessions, one-tap global sharing revocation, local audio cache clearing, expiring audit trail. |
| **9. Safety Companion** | `ChatBotActivity`, `GroqSafetyService`, `SecuritySuggestionsActivity`, `Helpline`, `FakeCallActivity`, `IncomingCallActivity` | Groq LLM API (via `BuildConfig` / `safetyCompanionProxy`) + deterministic offline guidance fallback, prominent emergency disclaimers, non-blocking quick SOS button, 112/100/108/1091/1098/14567/1930 dialing. |
| **10. Admin Governance** | `AdminDashboard`, `DangerZoneApprovalActivity`, `AdminModerationService`, `functions/index.js` | Scoped community danger-zone review, safe-place verification metadata management, aggregate platform statistics (`auth.token.admin == true` enforcement in Firestore rules), without automatic access to private location histories or evidence. |

---

## 5. UI & Navigation Unification

All five primary top-level tabs share one cohesive white (`#FFFFFF`) surface and **Royal Violet** (`#6D4AFF`) primary accent theme via `BottomNavController.bind(activity, bottomNav, currentTabId)`:
1. **`Home`** (`HomePage`) -> prominent hold/tap SOS, live Safety Intelligence card, active Check-In banner, background Voice Shield toggle, quick safety tool grid, trusted contacts count, SOS logs.
2. **`Journey`** (`NightPlanActivity`) -> real-GPS NightShift corridor radar, ETA watchdog, and safe-stop overlay (with `RoutineActivity`, `MapsActivity`, `WalkWithMeActivity`, `SmartCheckInActivity` reachable via shortcuts).
3. **`Family Circle`** (`FamilyDashboardActivity`) -> ward cards, live alerts strip, pending invite banner, granular permission sharing manager.
4. **`Community`** (`Nearby_Safe`) -> interactive safety map + offline semantic safe-haven finder + moderation overlays (`BookActivity` for community reporting).
5. **`Profile`** (`ProfileActivity`) -> authenticated profile editor and direct gateway to `PrivacyCenterActivity`.
