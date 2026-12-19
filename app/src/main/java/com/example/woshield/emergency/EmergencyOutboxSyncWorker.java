package com.example.woshield.emergency;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.woshield.SOSLog;
import com.example.woshield.data.local.PendingEmergencyDao;
import com.example.woshield.data.local.PendingEmergencyEventEntity;
import com.example.woshield.data.local.WoShieldDatabase;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * WorkManager worker that drains durable Room emergency outbox events idempotently to Firebase.
 * Uses alertId as the child key so retries never create duplicate alerts.
 */
public class EmergencyOutboxSyncWorker extends Worker {

    private static final String TAG = "EmergencyOutboxWorker";

    public EmergencyOutboxSyncWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context appContext = getApplicationContext();
        PendingEmergencyDao dao = WoShieldDatabase.getInstance(appContext).pendingEmergencyDao();
        List<PendingEmergencyEventEntity> pending = dao.getPendingCloudSyncEvents();
        if (pending == null || pending.isEmpty()) {
            return Result.success();
        }

        FirebaseUser currentUser;
        try {
            currentUser = FirebaseAuth.getInstance().getCurrentUser();
        } catch (IllegalStateException e) {
            return Result.retry();
        }

        if (currentUser == null) {
            Log.w(TAG, "User not authenticated; retaining outbox events locally until login");
            return Result.success();
        }

        String uid = currentUser.getUid();
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        boolean allSucceeded = true;

        for (PendingEmergencyEventEntity event : pending) {
            try {
                Map<String, Object> alertPayload = buildFirebaseAlertPayload(event, uid);
                Tasks.await(
                        db.collection("emergencyAlerts").document(event.alertId)
                                .set(alertPayload, SetOptions.merge()),
                        10, TimeUnit.SECONDS);

                // Keep user-scoped compatibility feed using deterministic alertId key
                SOSLog compatLog = new SOSLog(
                        String.valueOf(event.timestampMs),
                        buildLogDetail(event),
                        event.latitude,
                        event.longitude,
                        event.evidenceRef != null ? event.evidenceRef : ""
                );
                compatLog.alertId = event.alertId;
                compatLog.triggerSource = event.triggerSource;
                compatLog.syncedFromOffline = true;
                Tasks.await(
                        db.collection("Users").document(uid)
                                .collection("alerts").document(event.alertId)
                                .set(compatLog, SetOptions.merge()),
                        10, TimeUnit.SECONDS);

                dao.updateCloudSync(
                        event.alertId,
                        PendingEmergencyEventEntity.CLOUD_SYNCED,
                        PendingEmergencyEventEntity.DISPATCH_SYNCED,
                        event.retryCount,
                        null,
                        System.currentTimeMillis());
            } catch (Exception e) {
                allSucceeded = false;
                dao.updateCloudSync(
                        event.alertId,
                        PendingEmergencyEventEntity.CLOUD_FAILED,
                        event.dispatchStatus,
                        event.retryCount + 1,
                        e.getMessage(),
                        System.currentTimeMillis());
                Log.w(TAG, "Deferred outbox sync retry for alert " + event.alertId + ": " + e.getMessage());
            }
        }

        return allSucceeded ? Result.success() : Result.retry();
    }

    @NonNull
    public static Map<String, Object> buildFirebaseAlertPayload(@NonNull PendingEmergencyEventEntity event, @NonNull String ownerUid) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("alertId", event.alertId);
        payload.put("ownerUid", ownerUid);
        payload.put("triggerSource", event.triggerSource);
        payload.put("reason", event.reason);
        payload.put("latitude", event.latitude);
        payload.put("longitude", event.longitude);
        payload.put("accuracyMeters", event.accuracyMeters);
        payload.put("hasValidLocation", event.hasValidLocation);
        payload.put("timestamp", event.timestampMs);
        payload.put("timestampMs", event.timestampMs);
        payload.put("serverTimestamp", FieldValue.serverTimestamp());
        payload.put("status", "ACTIVE");
        payload.put("sourceDevice", "ANDROID_APP");
        payload.put("dispatchStatus", PendingEmergencyEventEntity.DISPATCH_SYNCED);
        payload.put("smsDeliveryStatus", event.smsDeliveryStatus);
        payload.put("contactsAlerted", event.contactsAlerted);
        payload.put("retryCount", event.retryCount);
        if (event.evidenceRef != null && !event.evidenceRef.isEmpty()) {
            payload.put("evidenceRef", event.evidenceRef);
        }
        return payload;
    }

    private static String buildLogDetail(@NonNull PendingEmergencyEventEntity event) {
        if (event.reason != null && !event.reason.trim().isEmpty()) {
            return event.triggerSource + ": " + event.reason;
        }
        return event.triggerSource;
    }
}
