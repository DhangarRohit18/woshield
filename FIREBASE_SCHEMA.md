# WoShield Unified Firebase Schema & Security Architecture

## 1. Selected Firebase Project
- **Project ID**: `woshield-bc86f` (from `app/google-services.json`, confirmed as primary WoShield Firebase project).
- **Storage Bucket**: `woshield-bc86f.firebasestorage.app`.
- **Important Setup Note**: `app/google-services.json` from `origin/main` does not embed a `"firebase_url"` entry in `project_info`. Ensure the Realtime Database instance is initialized in the `woshield-bc86f` Firebase Console (and re-download `app/google-services.json` or supply the database URL if connecting to a non-default regional RTDB shard).

---

## 2. Realtime Database Schema (`database.rules.json`)

Every sensitive node is anchored on `auth.uid` ownership or explicit permission checks in `circle_members/{ownerUid}/{memberUid}/permissions`. Root defaults to `.read: false, .write: false`.

### A. User-Owned Hierarchy: `Users/{uid}`
- `name`, `email`, `phone`, `profilePhotoUrl`, `fcmToken`, `createdAt`, `updatedAt`
- `role`: `"user"` by default. Security Rules strictly prohibit clients from upgrading `role` to `"admin"` unless the Firebase Auth ID token carries the server-signed custom claim `auth.token.admin === true` (provisioned by Cloud Function `setAdminRole`).
- `Users/{uid}/routines/{routineId}`: Commute/exercise schedules (`RoutineRepository`). Owner-only read/write, indexed on `["active", "category"]`.
- `Users/{uid}/safePlaces/{placeId}`: Personal safe havens (`SafePlaceRepository`) with lat/lng bounds check (`[-90..90]`, `[-180..180]`) and verification metadata.
- `Users/{uid}/checkIns/{checkInId}`: Smart check-in records (`CheckInRepository`, `FamilyCircleRepository`). Readable by owner or authorized guardians with `permissions/canViewCheckInStatus === true`; indexed on `["status", "deadlineTimestamp", "createdAt"]`.
- `Users/{uid}/sharing_sessions/{sessionId}`: Time-bounded temporary sharing sessions (`PrivacyRepository`). Owner-only read/write, indexed on `["status", "expiresAt"]`.
- `Users/{uid}/privacy_logs/{logId}`: Privacy audit trail (`PrivacyRepository`). Owner-only read/write, indexed on `["timestamp", "eventType"]`.
- `Users/{uid}/safety_decisions/{decisionId}`: Deterministic Safety Intelligence Engine evaluations (`SafetyDecisionRepository`). Owner-only read/write, indexed on `["timestamp", "decisionLevel"]`.

### B. Emergency & Live Tracking Nodes
- `emergencyAlerts/{alertId}`: Canonical outbox-synced SOS alerts written idempotently by `EmergencyOutboxSyncWorker` using deterministic `alertId` keys. Requires `newData.ownerUid === auth.uid`, validated `triggerSource`, `timestamp`, and optional coordinate bounds. Readable by owner or guardians with `canReceiveSosAlerts === true`. Indexed on `["ownerUid", "timestamp", "status"]`.
- `alerts/{uid}/{alertId}`: Per-user SOS feed (`SOSLogActivity`, `FamilyAlertRepository`, `EmergencyOutboxSyncWorker`). Owner can write; authorized guardians with `canAcknowledgeAlerts === true` may update `status`, `acknowledgedAt`, `acknowledgedBy`, `resolvedAt`. Indexed on `["timestamp", "status"]`.
- `emergencyContacts/{uid}`: Owner-only emergency contact backups.
- `LiveLocations/{uid}`: Active GPS beacon written by owner (`WalkWithMeActivity`) with strict coordinate bounds. Readable only by owner or authorized guardians with `canViewLiveLocation === true`.
- `journeys/{journeyId}` & `checkIns/{checkInId}`: Top-level indexed collections (`ownerUid`, `status`, `deadlineTimestamp`) enabling scheduled Cloud Function fallback (`escalateOverdueCheckIns`).
- `evidence/{evidenceId}`: Metadata pointing to Firebase Storage or uploaded URL, owner-writable and owner/SOS-guardian readable.

### C. Family Circle & Permissions
- `invitations/{inviteId}` & `invitations_by_email/{sanitizedEmail}/{inviteId}`: Invite records (`FamilyCircleRepository`). Readable by sender, recipient UID, or authenticated email matching `recipientEmail`.
- `circle_members/{ownerUid}/{memberUid}`: Authoritative Family Circle permission grant (`canReceiveSosAlerts`, `canAcknowledgeAlerts`, `canViewLiveLocation`, `canViewCheckInStatus`). Owner controls permissions and membership; invitees may only join via an accepted invitation matching `senderUid` and `recipientEmail`, and either party may revoke membership.
- `user_wards/{guardianUid}/{wardUid}`: Guardian's protected-ward index (`FamilyCircleRepository`), writable by either participant to support mutual accept/revoke.

### D. Community Governance & Public Safety Data
- `SafePlaces/{placeId}`: Platform safe places (`NightOwlRecord` / `SafePlace`). Readable by authenticated users; **writable only when `auth.token.admin === true`**, carrying `verificationStatus`, `sourceUrl`, `lastVerifiedAt`, and `expiresAt`. Indexed on `["verificationStatus", "category"]`.
- `DangerZones/{zoneId}`: Community danger zones (`MapsActivity`, `Nearby_Safe`, `DangerZoneApprovalActivity`). Indexed on `["status", "timestamp"]`. Authenticated users may submit **new** reports only with valid coordinates and `status === "pending"`; only `auth.token.admin === true` may transition status to `"approved"` or `"rejected"`.
- `communityReports/{reportId}`: Structured moderation queue (`CommunityReportRepository`) with masked reporter aliases (`reporterAlias`), duplicate suppression metadata, and TTL expiry.
- `notifications/{uid}/{notificationId}`: User-scoped alert inbox populated by `fanoutSosToFamilyCircle`.

---

## 3. Firebase Storage Rules (`storage.rules`)
- Default deny on all unmatched paths (`/{allPaths=**}`).
- `evidence/{uid}/{fileName}`: Strictly owner-only read, write, and delete (`request.auth.uid == uid`), capped at **25 MB**, restricted to `audio/*`, `video/*`, `image/*`, or `application/octet-stream`.
- `ProfilePictures/{fileName}`: Signed-in read for Family Circle display; write/delete restricted to owner (`fileName == request.auth.uid + '.jpg'`), max **5 MB**, `image/*`.

---

## 4. Privileged Backend Operations (`functions/index.js`)
Client checks (such as RTDB string `"role": "admin"` checks) are never sufficient on their own for privileged authority. `functions/index.js` implements four backend functions enforcing security server-side:
1. `fanoutSosToFamilyCircle`: Listens to `/emergencyAlerts/{alertId}` creation, filters `/circle_members/{ownerUid}` by `permissions.canReceiveSosAlerts === true`, writes per-guardian notification records, and sends high-priority FCM push notifications.
2. `escalateOverdueCheckIns`: Runs every 5 minutes on `/checkIns`, escalating overdue active sessions beyond their deadline + grace period even if the user's phone loses connectivity or battery.
3. `setAdminRole`: Callable gated on `request.auth.token.admin === true` that mints Firebase Auth custom claims (`admin: true|false`) and mirrors `/Users/{uid}/role`.
4. `safetyCompanionProxy`: Verified Firebase ID token HTTP proxy keeping `GROQ_API_KEY` on Firebase server secrets instead of shipping API credentials in the APK.
