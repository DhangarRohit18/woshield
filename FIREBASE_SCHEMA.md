# WoShield Unified Cloud Firestore Schema & Security Architecture

## 1. Selected Firebase Project
- **Project ID**: `woshield-48a63` (from `app/google-services.json`, active WoShield Firebase project).
- **Storage Bucket**: `woshield-48a63.firebasestorage.app`.
- **Database Engine**: **Cloud Firestore** (`(default)` database). Requires enabling Cloud Firestore in `woshield-48a63` in the Firebase Console and deploying `firestore.rules` + `firestore.indexes.json` (`firebase deploy --only firestore`).

---

## 2. Cloud Firestore Collections & Security Rules (`firestore.rules`)

Default rule at root (`/{document=**}`) denies all reads and writes. Every collection enforces authentication (`request.auth != null`), strict UID ownership, or verified guardian permissions stored under `circle_members/{ownerUid}/members/{memberUid}`.

### A. User-Owned Collections: `Users/{uid}`
- Document fields: `uid`, `name`, `email`, `phone`, `profilePhotoUrl`, `fcmToken`, `createdAt`, `updatedAt`, `role`.
- `role`: `"user"` by default. Security Rules strictly prohibit clients from setting or escalating `role` to `"admin"` unless the Firebase Auth ID token carries the server-signed custom claim `request.auth.token.admin == true` (provisioned by Cloud Function `setAdminRole`).
- Subcollections under `Users/{uid}`:
  - `Users/{uid}/routines/{routineId}`: Commute/exercise schedules (`RoutineRepository`). Owner-only read/write.
  - `Users/{uid}/safePlaces/{placeId}`: Personal safe havens (`SafePlaceRepository`) with lat/lng bounds check (`[-90..90]`, `[-180..180]`) and verification metadata.
  - `Users/{uid}/checkIns/{checkInId}`: Smart check-in records (`CheckInRepository`, `FamilyCircleRepository`). Readable by owner or authorized guardians with `permissions.canViewCheckInStatus == true`; validates string `status` and numeric `deadlineTimestamp`.
  - `Users/{uid}/sharing_sessions/{sessionId}`: Time-bounded temporary sharing sessions (`PrivacyRepository`). Owner-only read/write.
  - `Users/{uid}/privacy_logs/{logId}`: Privacy audit trail (`PrivacyRepository`). Owner-only read/write.
  - `Users/{uid}/safety_decisions/{decisionId}`: Deterministic Safety Intelligence Engine evaluations (`SafetyDecisionRepository`). Owner-only read/write.
  - `Users/{uid}/alerts/{alertId}`: Per-user SOS feed (`SOSLogActivity`, `FamilyAlertRepository`, `EmergencyOutboxSyncWorker`, ESP32-S3 pendant). Owner or authorized guardian (`canReceiveSosAlerts == true`) readable; guardians with `canAcknowledgeAlerts == true` may only update `status`, `acknowledgedAt`, `acknowledgedBy`, and `resolvedAt`.
  - `Users/{uid}/notifications/{notificationId}`: User-scoped alert inbox populated by `fanoutSosToFamilyCircle`. Owner-only read/write.
  - `Users/{uid}/pairedHardware/{hwUid}`: Links the user's phone UID (`uid`) to an ESP32 hardware Anonymous Auth UID (`hwUid`) so `SurakshaService` can listen to `Users/{hwUid}/alerts` and `Users/{hwUid}/hardwareEvents` without exposing data publicly. Owner-only read/write.
  - `Users/{uid}/hardware/{deviceId}`: Real-time hardware state synced by `hardware/woshield_pendant/woshield_pendant.ino` (`esp32_pendant`: `micRms`, `micPeakRms`, `micDistress`, `vibrationPulses`, `vibrationDetected`, `buttonState`, `lastButtonAction`, `gpsFix`, `satellites`, `latitude`/`longitude`, `preAlertActive`, `sosActive`, `wifiRssi`, `updatedAt`). Owner or guardians with `canViewLiveLocation == true` readable; owner-only write with coordinate & timestamp validation.
  - `Users/{uid}/hardwareEvents/{eventId}`: Discrete ESP32 hardware sensor/button audit log (`BOOT_ONLINE`, `MIC_PEAK`, `VIBRATION_SPIKE`, `BUTTON_SHORT_TAP_SAFE`, `PRE_ALERT_*`, `SOS_DISPATCHED`, `GPS_FIX_ACQUIRED`). Owner or SOS guardians readable; owner-only write.

### B. Emergency & Live Tracking Collections
- `emergencyAlerts/{alertId}`: Canonical outbox-synced SOS alerts written idempotently by `EmergencyOutboxSyncWorker` (Android) or the ESP32-S3 hardware pendant using deterministic `alertId` document IDs. Requires `ownerUid == request.auth.uid`, string `alertId`, string `triggerSource`, numeric `timestamp` (epoch ms), and valid optional coordinate bounds (`latitude`/`longitude`), plus optional `serverTimestamp` (`FieldValue.serverTimestamp()`), `sourceDevice` (`"ANDROID_APP"` or `"ESP32_S3_PENDANT"`), and `gpsFix`. Readable by owner or guardians with `canReceiveSosAlerts == true`.
- `emergencyContacts/{uid}`: Owner-only emergency contact backups.
- `emergency_logs/{logId}`: Owner-scoped emergency voice/trigger event logs (`SurakshaService`).
- `LiveLocations/{uid}`: Active GPS beacon written by owner (`WalkWithMeActivity`, `NightPlanActivity`, `HomePage`) with strict coordinate bounds. Readable only by owner or authorized guardians with `canViewLiveLocation == true`.
- `journeys/{journeyId}` & `checkIns/{checkInId}`: Top-level indexed collections (`ownerUid`, `status`, `deadlineTimestamp`) enabling scheduled Cloud Function fallback (`escalateOverdueCheckIns`).
- `evidence/{evidenceId}`: Metadata pointing to Firebase Storage / Cloudinary evidence uploads, owner-writable and owner/SOS-guardian readable.

### C. Family Circle & Permissions
- `invitations/{inviteId}`: Invite records (`FamilyCircleRepository`). Queried directly by `recipientEmail` + `status` (indexed in `firestore.indexes.json`). Readable by sender, recipient UID, or authenticated email matching `recipientEmail`.
- `circle_members/{ownerUid}/members/{memberUid}`: Authoritative Family Circle permission grant (`canReceiveSosAlerts`, `canAcknowledgeAlerts`, `canViewLiveLocation`, `canViewCheckInStatus`). Owner controls permissions and membership; invitees may only join via an accepted invitation matching `senderUid` and `recipientEmail`, and either party may delete membership.
- `user_wards/{guardianUid}/wards/{wardUid}`: Guardian's protected-ward index (`FamilyCircleRepository`), writable by either participant to support mutual accept/revoke.

### D. Community Governance & Public Safety Data
- `SafePlaces/{placeId}`: Platform safe places (`NightOwlRecord` / `SafePlace`). Readable by authenticated users; **writable only when `request.auth.token.admin == true`**, carrying `verificationStatus`, `sourceUrl`, `lastVerifiedAt`, and `expiresAt`.
- `DangerZones/{zoneId}`: Community danger zones (`MapsActivity`, `Nearby_Safe`, `DangerZoneApprovalActivity`). Indexed on `status + timestamp`. Authenticated users may submit **new** reports only with valid coordinates and `status == "pending"` (or unset); only `request.auth.token.admin == true` may update/moderate status to `"approved"` or `"rejected"`.
- `communityReports/{reportId}`: Structured moderation queue (`CommunityReportRepository`) with masked reporter aliases (`reporterAlias`), duplicate suppression metadata, and TTL expiry.

---

## 3. Composite Indexes (`firestore.indexes.json`)
Explicit composite indexes are defined for:
- `emergencyAlerts`: `ownerUid ASC, timestamp DESC`
- `invitations`: `recipientEmail ASC, status ASC, createdAt DESC`
- `DangerZones`: `status ASC, timestamp DESC`
- `communityReports`: `status ASC, createdAtMs DESC` and `ownerUid ASC, createdAtMs DESC`
- `checkIns`: `status ASC, deadlineTimestamp ASC`
- `sharing_sessions`: `status ASC, expiresAt ASC`
- `privacy_logs`: `eventType ASC, timestamp DESC`
- `safety_decisions`: `decisionLevel ASC, timestamp DESC`

---

## 4. Firebase Storage Rules (`storage.rules`)
- Default deny on all unmatched paths (`/{allPaths=**}`).
- `evidence/{uid}/{fileName}`: Strictly owner-only read, write, and delete (`request.auth.uid == uid`), capped at **25 MB**, restricted to `audio/*`, `video/*`, `image/*`, or `application/octet-stream`.
- `ProfilePictures/{fileName}`: Signed-in read for Family Circle display; write/delete restricted to owner (`fileName == request.auth.uid + '.jpg'`), max **5 MB**, `image/*`.

---

## 5. Privileged Backend Operations (`functions/index.js`)
Client checks are never trusted alone for privileged authority. `functions/index.js` implements four Cloud Functions v2 backend functions using `admin.firestore()`:
1. `fanoutSosToFamilyCircle`: Listens to `onDocumentCreated("emergencyAlerts/{alertId}")`, reads `circle_members/{ownerUid}/members`, filters by `permissions.canReceiveSosAlerts === true`, writes `Users/{guardianUid}/notifications/{alertId}` in a Firestore batch, and sends high-priority FCM push notifications.
2. `escalateOverdueCheckIns`: Runs every 5 minutes (`onSchedule`), queries `checkIns` where `status == "ACTIVE"`, atomically updates overdue records (and `Users/{ownerUid}/checkIns/{checkInId}`), and writes `emergencyAlerts/chk_{checkInId}` + `Users/{ownerUid}/alerts/chk_{checkInId}` even if the phone loses connectivity or battery.
3. `setAdminRole`: Callable gated on `request.auth.token.admin === true` that mints Firebase Auth custom claims (`admin: true|false`) and mirrors `Users/{targetUid}.role`.
4. `safetyCompanionProxy`: Verified Firebase ID token HTTP proxy keeping `GROQ_API_KEY` on Firebase server secrets instead of shipping API credentials in the APK.
