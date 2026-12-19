# WoShield Testing & Validation Report (`TESTING_REPORT.md`)

**Branch**: `integration/woshield-unified`  
**Build Tooling**: JDK 17 (`Eclipse Adoptium jdk-17.0.20.101-hotspot` for Android/Gradle), JDK 21 (`jdk-21.0.12.101-hotspot` for Firebase Firestore Emulator), AGP `8.1.4`, Gradle `8.5`, Firebase CLI (`firebase`), Node `v24.14.1`

---

## 1. Executed Build & Static Validation Results (Post-Firestore Migration)

| Check | Command Executed | Outcome | Details |
|---|---|---|---|
| **Manifest Validation** | `.\gradlew.bat processDebugMainManifest --no-daemon` | **PASSED** | Exit code `0`; `FileProvider`, `WoShieldFirebaseMessagingService`, `BuzzerActivity` (`exported="false"`), foreground service types, and permissions merged cleanly. |
| **Debug Compilation** | `.\gradlew.bat compileDebugJavaWithJavac --no-daemon` | **PASSED** | Exit code `0`; all 33 Cloud Firestore migrated classes + Room `WoShieldDatabase` compiled cleanly with zero errors. |
| **AndroidTest Compilation** | `.\gradlew.bat compileDebugAndroidTestJavaWithJavac --no-daemon` | **PASSED** | Exit code `0`. |
| **JVM Unit Tests** | `.\gradlew.bat testDebugUnitTest --no-daemon` | **PASSED (52/52)** | **52 executed, 0 failed, 0 errors, 0 skipped** across 9 test suites (`app/build/test-results/testDebugUnitTest/TEST-*.xml`). |
| **Android Lint** | `.\gradlew.bat lintDebug --no-daemon` | **PASSED (0 Errors)** | Exit code `0`; `lint-results-debug.txt`: **`0` errors, `1138` warnings**. |
| **Firestore Security Rules (Live Emulator)** | `firebase emulators:exec --only firestore --project woshield-48a63 "node ...verify_firestore_rules.js"` | **PASSED (25/25)** | Live `cloud-firestore-emulator` returned `200` on valid owner, passwordless Anonymous Auth, and paired-hardware SOS/telemetry/events/LiveLocations/guardian-reads/admin-writes, and `403` on unauthenticated, cross-user, role-spoof, stranger, non-admin, and invalid-coordinate requests (exit code `0`). |
| **Cloud Functions & JSON Config Validation** | `node --check functions/index.js` + JSON parse checks | **PASSED** | Exit code `0`; `firebase.json`, `firestore.indexes.json`, `functions/package.json` parsed (`JSON_AND_JS_OK`) and `functions/index.js` syntax valid. |
| **Pre-Migration Instrumented Room/CSV Suite** | `am instrument -w -r -e class com.example.woshield.WoShieldOutboxInstrumentedTest ...` on `rohits` AVD (`emulator-5554`, prior commit `a4f497d`) | **PASSED (4/4 Pre-Migration)** | Executed prior to Firestore migration (`OK (4 tests)` in `1.686s`); Room schema/DAOs/CSV code unchanged since then, and post-migration `compileDebugAndroidTestJavaWithJavac` passed. Not re-run live on AVD post-migration. |

---

## 2. Unit & Emulator Rule Suite Breakdown

### A. JVM Unit Tests (`52 Passed, 0 Failed, 0 Skipped`)
- `SafetyIntelligenceEngineTest`: **14 passed, 0 failed** (`setUp` excluded) — normal transit, explicit SOS priority, explicit assistance, missed check-in escalation, unavailable GPS, stale GPS, poor GPS accuracy filtering, brief jitter vs sustained 3-sample deviation, confirmed detour suppression, grace period, unexpected delay, deduplication, arrival completion.
- `EmergencyContactValidatorTest`: **7 passed, 0 failed**.
- `EmergencyMessageFormatterTest`: **6 passed, 0 failed** — number normalization, JSON extraction/deduplication, coordinate bounds, locale-independent GSM-7 ASCII formatting, unavailable GPS handling.
- `FamilyAndPrivacySecurityTest`: **6 passed, 0 failed** (`permissionValidator_enforcesOwnerAndGranularGuardianPermissions`, `permissionValidator_andCirclePermissions_rejectExpiredGrants`, `sharingSession_transitionsToExpiredWhenDeadlinePasses`, `circleInvitation_validatesPendingAcceptAndExpiry`, `checkInTransitions_areTerminalOnceResolved`, `safetyIntelligence_explicitSosOverridesStaleGpsAndMissedCheckIn`).
- `EmergencyReliabilityTest`: **6 passed, 0 failed** (`duplicateSuppressor_blocksBurstSamePriority_butNeverBlocksManualSos`, `alertIdGenerator_generatesUniqueFirebaseSafeIds`, `pendingEmergencyEntity_distinguishesSentFromDelivered`, `locationValidator_rejectsZeroOutOfRangeAndNaN`, `meshPacketValidator_verifiesDigest_blocksReplayAndTamperAndRateLimits`, `outboxPayload_containsFirestoreRequiredFields`).
- `NightShiftAndSafePlaceTest`: **3 passed, 0 failed** (`nightOwlRecord_neverMarksSyntheticOrUnsourcedAsVerified`, `safePlaceAndNearbySafePlace_enforceEvidenceAndExpiryForVerifiedState`, `mathematicalRouter_resolvesExplicitOrMatchedDestination_returnsNullWhenUnknown`).
- `GeneralSafetyScopeTest`: **4 passed, 0 failed** (`groqSystemPrompt_targetsGeneralPersonsAndUnifiedHelplines`, `groqOfflineHelplines_coversAllEmergencyAndCivicNumbers`, `surakshaVoiceAi_detectsMedicalAssaultAndGeneralEmergencyPhrases`, `surakshaVoiceAi_detectsBullyingHarassmentAndHindiEmergencyPhrases`).
- `NearbySeedHelperTest`: **3 passed, 0 failed**.
- `SessionManagerTest`: **3 passed, 0 failed**.

### B. Live Cloud Firestore Rules Assertions (`10/10 Passed` in Emulator)
1. Unauthenticated read of `/Users/owner_1` -> **403 Denied**.
2. Owner creating `/emergencyAlerts/a1` (Android/ESP32 schema with valid coordinates) -> **200 Allowed**.
3. Authenticated owner attempting self-elevation `role: "admin"` -> **403 Denied**.
4. Unrelated user reading `/emergencyAlerts/a1` -> **403 Denied**.
5. Authenticated owner submitting out-of-range latitude (`95.0`) -> **403 Denied**.
6. Invitation creation (`pending`, `200`) -> batched acceptance (`invitations` `accepted` + `circle_members` join via `existsAfter`/`getAfter`, `200`) -> authorized guardian read of `/emergencyAlerts/a1` (**200 Allowed**).
7. Non-admin write to `/SafePlaces/sp1` -> **403 Denied**; Firebase Auth custom-claim admin (`admin: true`) write -> **200 Allowed**.

---

## 3. Mapping to All 18 Required Flow Areas

| # | Required Area | Covered By (Verified Test Method) | Status |
|---|---|---|---|
| 1 | **SOS priority over all other signals** | `SafetyIntelligenceEngineTest#testExplicitSos_neverSuppressedOrDowngraded`, `FamilyAndPrivacySecurityTest#safetyIntelligence_explicitSosOverridesStaleGpsAndMissedCheckIn`, `EmergencyReliabilityTest#duplicateSuppressor_blocksBurstSamePriority_butNeverBlocksManualSos` | Executed & Passed |
| 2 | **Missed check-in escalation** | `SafetyIntelligenceEngineTest#testMissedCheckIn_escalatesToEmergencyActive`, `FamilyAndPrivacySecurityTest#checkInTransitions_areTerminalOnceResolved` | Executed & Passed |
| 3 | **GPS unavailable** | `SafetyIntelligenceEngineTest#testUnavailableLocation_reportsUncertaintyNotDanger`, `EmergencyMessageFormatterTest#buildEmergencyMessage_handlesMissingLocationGracefully`, `EmergencyReliabilityTest#locationValidator_rejectsZeroOutOfRangeAndNaN` | Executed & Passed |
| 4 | **Stale location** | `SafetyIntelligenceEngineTest#testStaleLocation_reportsUncertainty`, `FamilyAndPrivacySecurityTest#safetyIntelligence_explicitSosOverridesStaleGpsAndMissedCheckIn` (`FamilyMember.isLocationStale()`) | Executed & Passed |
| 5 | **GPS jitter** | `SafetyIntelligenceEngineTest#testPoorGpsAccuracy_filtersJitterAndAwaitsPrecision`, `testBriefNoisyDeviation_filteredUntilSustained` | Executed & Passed |
| 6 | **Sustained route deviation** | `SafetyIntelligenceEngineTest#testSustainedDeviation_triggersSafetyCheck`, `testUserConfirmedRouteChange_suppressesDeviationWarning` | Executed & Passed |
| 7 | **Duplicate emergency dispatch** | `EmergencyReliabilityTest#duplicateSuppressor_blocksBurstSamePriority_butNeverBlocksManualSos` | Executed & Passed |
| 8 | **Emergency contact validation** | `EmergencyContactValidatorTest` (7/7 tests), `EmergencyMessageFormatterTest#normalizeDialableNumber_normalizesValidAndRejectsInvalid` | Executed & Passed |
| 9 | **SMS formatting** | `EmergencyMessageFormatterTest#buildEmergencyMessage_*`, `EmergencyReliabilityTest#pendingEmergencyEntity_distinguishesSentFromDelivered` | Executed & Passed (carrier SIM dispatch not run; see Section 4) |
| 10 | **Family permission enforcement** | `FamilyAndPrivacySecurityTest#permissionValidator_enforcesOwnerAndGranularGuardianPermissions` + live Firestore Emulator `guardianRead` check | Executed & Passed |
| 11 | **Unauthorized location access** | `FamilyAndPrivacySecurityTest#permissionValidator_enforcesOwnerAndGranularGuardianPermissions`, `permissionValidator_andCirclePermissions_rejectExpiredGrants` + live Firestore Emulator `strangerRead`/`unauthRead` checks | Executed & Passed |
| 12 | **Invitation acceptance & revocation** | `FamilyAndPrivacySecurityTest#circleInvitation_validatesPendingAcceptAndExpiry`, `permissionValidator_andCirclePermissions_rejectExpiredGrants` + live Firestore Emulator `inviteCreate`/`acceptBatch` | Executed & Passed |
| 13 | **Safe-place verification status** | `NightShiftAndSafePlaceTest#nightOwlRecord_neverMarksSyntheticOrUnsourcedAsVerified`, `safePlaceAndNearbySafePlace_enforceEvidenceAndExpiryForVerifiedState` + live Firestore Emulator `nonAdminSafePlace`/`adminSafePlace` | Executed & Passed |
| 14 | **NightShift destination selection** | `NightShiftAndSafePlaceTest#mathematicalRouter_resolvesExplicitOrMatchedDestination_returnsNullWhenUnknown` | Executed & Passed |
| 15 | **Offline event persistence** | `EmergencyReliabilityTest#outboxPayload_containsFirestoreRequiredFields` (+ pre-migration Room `WoShieldOutboxInstrumentedTest`) | Executed & Passed |
| 16 | **Retry and deduplication** | `EmergencyReliabilityTest#alertIdGenerator_generatesUniqueFirebaseSafeIds`, `outboxPayload_containsFirestoreRequiredFields` | Executed & Passed |
| 17 | **BLE / mesh packet validation** | `EmergencyReliabilityTest#meshPacketValidator_verifiesDigest_blocksReplayAndTamperAndRateLimits` | Executed & Passed (codec/replay/rate; physical radio not run) |
| 18 | **Privacy session expiry** | `FamilyAndPrivacySecurityTest#sharingSession_transitionsToExpiredWhenDeadlinePasses` | Executed & Passed |

---

## 4. Environment & Hardware Testing Limitations (Not Run Locally)

In strict accordance with verification accuracy standards, the following checks were **not** executed live in this environment and require target physical hardware or live deployed Firebase infrastructure:
1. **Physical Device & ESP32 Hardware Testing**:
   - Carrier cellular `SmsManager` `SENT` / `DELIVERED` broadcasts via real SIM card.
   - Multi-phone Bluetooth Low Energy advertising/scanning (`BluetoothLeAdvertiser` / `BluetoothLeScanner`) and physical-router UDP subnet broadcast/multicast between two phones.
   - Flashing `hardware/woshield_pendant/woshield_pendant.ino` onto a physical Seeed Studio XIAO ESP32S3 with L76K GPS and INMP441 microphone (Arduino CLI firmware compilation was not executed locally).
2. **Deployed Firebase Functions & Storage Emulator**:
   - Live Cloud Functions execution (`fanoutSosToFamilyCircle`, `escalateOverdueCheckIns`, `setAdminRole`, `safetyCompanionProxy`) and Storage Rules execution require `functions/node_modules` installation and Firebase Blaze project deployment on `woshield-48a63`.
