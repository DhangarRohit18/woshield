package com.example.woshield.emergency;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.preference.PreferenceManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.example.woshield.EmergencyMessageFormatter;
import com.example.woshield.OfflineMeshSosManager;
import com.example.woshield.SOSLog;
import com.example.woshield.SmsHelper;
import com.example.woshield.auth.UserSessionManager;
import com.example.woshield.core.AppExecutors;
import com.example.woshield.core.LocationManager;
import com.example.woshield.data.local.PendingEmergencyEventEntity;
import com.example.woshield.data.local.SafetyAuditLogEntity;
import com.example.woshield.data.local.WoShieldDatabase;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Single authoritative emergency dispatcher across all triggers (Hold/Tap SOS, Voice AI,
 * Power Button, Shake, Buzzer Countdown, Check-In Escalation, NightShift Watchdog, Offline SOS).
 *
 * Guarantees immediate SMS + durable Room outbox persistence without waiting for AI, audio
 * recording, remote uploads, or route computations.
 */
public class EmergencyDispatcher implements EmergencyDispatchService {

    private static final String TAG = "EmergencyDispatcher";
    private static final String WORK_SYNC_OUTBOX = "woshield_emergency_outbox_sync";

    private final Context appContext;
    private final LocationManager locationManager;
    private final UserSessionManager sessionManager;
    private final DuplicateAlertSuppressor suppressor;
    private final WoShieldDatabase database;
    private final AppExecutors executors;

    public EmergencyDispatcher(
            @NonNull Context context,
            @NonNull LocationManager locationManager,
            @NonNull UserSessionManager sessionManager) {
        this(context, locationManager, sessionManager, new DuplicateAlertSuppressor(),
                WoShieldDatabase.getInstance(context), AppExecutors.getInstance());
    }

    public EmergencyDispatcher(
            @NonNull Context context,
            @NonNull LocationManager locationManager,
            @NonNull UserSessionManager sessionManager,
            @NonNull DuplicateAlertSuppressor suppressor,
            @NonNull WoShieldDatabase database,
            @NonNull AppExecutors executors) {
        this.appContext = context.getApplicationContext();
        this.locationManager = locationManager;
        this.sessionManager = sessionManager;
        this.suppressor = suppressor;
        this.database = database;
        this.executors = executors;
    }

    @Override
    public void dispatchEmergency(@NonNull EmergencyRequest request, @Nullable DispatchCallback callback) {
        final long nowMs = System.currentTimeMillis();
        final String activeUid = sessionManager.getActiveUid();
        final String ownerKey = activeUid != null ? activeUid : "local_unauthenticated";
        final String alertId = AlertIdGenerator.nextAlertId(ownerKey, request.triggerSource, nowMs);

        if (suppressor.shouldSuppress(ownerKey, request.triggerSource, nowMs, alertId)) {
            Log.i(TAG, "Suppressed duplicate emergency trigger for source=" + request.triggerSource);
            if (callback != null) {
                callback.onDispatched(new DispatchResult(
                        alertId,
                        true,
                        false,
                        false,
                        0,
                        request.knownLatitude,
                        request.knownLongitude,
                        request.hasKnownLocation,
                        "Duplicate emergency trigger suppressed within cooldown window"));
            }
            return;
        }

        if (request.hasKnownLocation
                && locationManager.isValidCoordinate(request.knownLatitude, request.knownLongitude)) {
            finalizeAndDispatch(
                    alertId,
                    ownerKey,
                    request,
                    request.knownLatitude,
                    request.knownLongitude,
                    request.accuracyMeters,
                    true,
                    nowMs,
                    callback);
            return;
        }

        locationManager.getBestAvailableLocation((Location location, boolean isStale, @Nullable String note) -> {
            boolean hasValid = location != null
                    && locationManager.isValidCoordinate(location.getLatitude(), location.getLongitude());
            double lat = hasValid ? location.getLatitude() : 0.0;
            double lon = hasValid ? location.getLongitude() : 0.0;
            float acc = location != null ? location.getAccuracy() : 0f;
            finalizeAndDispatch(alertId, ownerKey, request, lat, lon, acc, hasValid, System.currentTimeMillis(), callback);
        });
    }

    private void finalizeAndDispatch(
            @NonNull String alertId,
            @NonNull String ownerUid,
            @NonNull EmergencyRequest request,
            double lat,
            double lon,
            float accuracyMeters,
            boolean hasValidLocation,
            long timestampMs,
            @Nullable DispatchCallback callback) {

        final PendingEmergencyEventEntity event = new PendingEmergencyEventEntity(
                alertId,
                ownerUid,
                request.triggerSource,
                request.reason,
                lat,
                lon,
                accuracyMeters,
                hasValidLocation,
                timestampMs,
                request.evidenceRef
        );

        String smsBody = EmergencyMessageFormatter.buildEmergencyMessage(
                buildHeader(request.triggerSource),
                request.reason != null ? request.reason : "Emergency triggered",
                "AlertID:" + alertId,
                lat,
                lon,
                hasValidLocation,
                request.evidenceRef
        );

        // Dispatch SMS immediately — never waits for Room disk flush completion, AI, or Firebase sync
        SmsHelper.SmsDispatchResult smsResult = SmsHelper.sendEmergencyAlertToSavedContacts(appContext, smsBody, alertId);
        event.contactsAlerted = smsResult.queuedCount;
        if (smsResult.permissionMissing) {
            event.smsDeliveryStatus = PendingEmergencyEventEntity.SMS_PERMISSION_MISSING;
        } else if (smsResult.noContacts) {
            event.smsDeliveryStatus = PendingEmergencyEventEntity.SMS_NO_CONTACTS;
        } else if (smsResult.hasQueuedAny()) {
            event.smsDeliveryStatus = PendingEmergencyEventEntity.SMS_QUEUED;
        } else {
            event.smsDeliveryStatus = PendingEmergencyEventEntity.SMS_FAILED;
        }
        event.dispatchStatus = PendingEmergencyEventEntity.DISPATCH_LOCAL_SENT;
        event.updatedAtMs = System.currentTimeMillis();

        // Broadcast offline P2P mesh ONLY when explicitly opted in by user
        if (request.allowMeshBroadcast) {
            dispatchOfflineMeshIfEnabled(alertId, request, lat, lon, timestampMs);
        }

        // Persist durable outbox event + audit entry asynchronously, then push immediately & enqueue WorkManager fallback
        final java.util.List<java.util.Map<String, String>> notifiedContacts =
                EmergencyOutboxSyncWorker.buildNotifiedContacts(appContext);
        executors.diskIO().execute(() -> {
            try {
                database.pendingEmergencyDao().upsert(event);
                database.safetyAuditLogDao().upsert(new SafetyAuditLogEntity(
                        "audit_" + alertId,
                        ownerUid,
                        "EMERGENCY",
                        "DISPATCH_" + request.triggerSource,
                        "alertId=" + alertId + ", sms=" + event.smsDeliveryStatus + ", gps=" + hasValidLocation,
                        timestampMs,
                        timestampMs + TimeUnit.DAYS.toMillis(90),
                        false
                ));
            } catch (Exception e) {
                Log.e(TAG, "Failed persisting pending emergency event to Room outbox", e);
            }
            executors.networkIO().execute(() -> {
                try {
                    EmergencyOutboxSyncWorker.pushEventToFirestoreBlocking(appContext, event, smsBody, notifiedContacts);
                    database.pendingEmergencyDao().updateCloudSync(
                            event.alertId,
                            PendingEmergencyEventEntity.CLOUD_SYNCED,
                            PendingEmergencyEventEntity.DISPATCH_SYNCED,
                            event.retryCount,
                            null,
                            System.currentTimeMillis());
                } catch (Exception syncEx) {
                    Log.w(TAG, "Immediate Firestore SOS push deferred to WorkManager: " + syncEx.getMessage());
                    scheduleCloudOutboxSync();
                }
            });
        });

        String summary = buildSummary(alertId, smsResult, hasValidLocation);
        if (callback != null) {
            callback.onDispatched(new DispatchResult(
                    alertId,
                    false,
                    smsResult.permissionMissing,
                    smsResult.noContacts,
                    smsResult.queuedCount,
                    lat,
                    lon,
                    hasValidLocation,
                    summary
            ));
        }
    }

    private void dispatchOfflineMeshIfEnabled(
            @NonNull String alertId,
            @NonNull EmergencyRequest request,
            double lat,
            double lon,
            long timestampMs) {
        try {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(appContext);
            if (!prefs.getBoolean("offline_mesh_enabled", false)) {
                return;
            }
            SOSLog log = new SOSLog(String.valueOf(timestampMs), request.reason, lat, lon,
                    request.evidenceRef != null ? request.evidenceRef : "");
            log.alertId = alertId;
            log.triggerSource = request.triggerSource;
            OfflineMeshSosManager.broadcastSosAlert(appContext, log);
        } catch (Exception e) {
            Log.w(TAG, "Offline mesh dispatch error: " + e.getMessage());
        }
    }

    @Override
    public void flushPendingOutbox() {
        scheduleCloudOutboxSync();
    }

    private void scheduleCloudOutboxSync() {
        try {
            Constraints constraints = new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build();
            OneTimeWorkRequest syncRequest = new OneTimeWorkRequest.Builder(EmergencyOutboxSyncWorker.class)
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                    .build();
            WorkManager.getInstance(appContext)
                    .enqueueUniqueWork(WORK_SYNC_OUTBOX, ExistingWorkPolicy.APPEND_OR_REPLACE, syncRequest);
        } catch (Exception e) {
            Log.w(TAG, "Unable to enqueue WorkManager emergency outbox sync", e);
        }
    }

    @NonNull
    @Override
    public List<PendingEmergencyEventEntity> getRecentHistoryBlocking(@Nullable String ownerUid, int limit) {
        try {
            if (ownerUid == null || ownerUid.trim().isEmpty()) {
                return database.pendingEmergencyDao().getRecentAll(limit);
            }
            return database.pendingEmergencyDao().getRecentForUser(ownerUid, limit);
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private static String buildHeader(@Nullable String triggerSource) {
        if (triggerSource == null) {
            return "WOSHIELD EMERGENCY SOS!";
        }
        String norm = triggerSource.toUpperCase();
        if (norm.contains("ASSIST")) {
            return "WOSHIELD ASSISTANCE NEEDED";
        }
        if (norm.contains("CHECKIN") || norm.contains("OVERDUE")) {
            return "WOSHIELD CHECK-IN ESCALATION!";
        }
        if (norm.contains("VOICE")) {
            return "WOSHIELD VOICE SHIELD ALERT!";
        }
        return "WOSHIELD EMERGENCY SOS!";
    }

    private static String buildSummary(String alertId, SmsHelper.SmsDispatchResult smsResult, boolean hasValidLocation) {
        String locText = hasValidLocation ? "GPS attached" : "GPS unavailable";
        if (smsResult.permissionMissing) {
            return "Alert " + alertId + " queued (" + locText + "; SMS permission missing)";
        }
        if (smsResult.noContacts) {
            return "Alert " + alertId + " queued (" + locText + "; no contacts saved)";
        }
        return "Alert " + alertId + " dispatched to " + smsResult.queuedCount + " contact(s) (" + locText + ")";
    }
}
