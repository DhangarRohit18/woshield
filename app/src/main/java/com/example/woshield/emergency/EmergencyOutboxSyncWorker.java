package com.example.woshield.emergency;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.woshield.EmergencyContactStore;
import com.example.woshield.EmergencyContactValidator;
import com.example.woshield.EmergencyMessageFormatter;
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

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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

        boolean allSucceeded = true;
        List<Map<String, String>> savedContacts = buildNotifiedContacts(appContext);

        for (PendingEmergencyEventEntity event : pending) {
            try {
                pushEventToFirestoreBlocking(appContext, event, null, savedContacts);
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

    /**
     * Pushes a mobile SOS alert immediately (or via WorkManager retry) to Cloud Firestore
     * across {@code emergencyAlerts/{alertId}}, {@code Users/{uid}/alerts/{alertId}}, and
     * {@code LiveLocations/{uid}} so the Family Circle and Website Command Portals receive an
     * instant real-time popup and wake-up alarm.
     */
    public static void pushEventToFirestoreBlocking(
            @NonNull Context appContext,
            @NonNull PendingEmergencyEventEntity event,
            @Nullable String optionalSmsBody,
            @Nullable List<Map<String, String>> optionalContacts) throws Exception {
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser == null) {
            throw new IllegalStateException("No signed-in Firebase user for Firestore SOS sync");
        }

        String uid = currentUser.getUid();
        String userEmail = currentUser.getEmail() != null ? currentUser.getEmail().trim() : "";
        String userName = currentUser.getDisplayName() != null && !currentUser.getDisplayName().trim().isEmpty()
                ? currentUser.getDisplayName().trim()
                : (!userEmail.isEmpty() ? userEmail.split("@")[0] : "WoShield User");

        List<Map<String, String>> notifiedContacts = optionalContacts != null
                ? optionalContacts
                : buildNotifiedContacts(appContext);

        String smsMessage = (optionalSmsBody != null && !optionalSmsBody.trim().isEmpty())
                ? optionalSmsBody
                : EmergencyMessageFormatter.buildEmergencyMessage(
                        "WOSHIELD EMERGENCY SOS!",
                        event.reason != null ? event.reason : "Emergency triggered",
                        "AlertID:" + event.alertId,
                        event.latitude,
                        event.longitude,
                        event.hasValidLocation,
                        event.evidenceRef);

        String formattedTime = new SimpleDateFormat("MMM dd, yyyy | hh:mm a", Locale.US)
                .format(new Date(event.timestampMs > 0 ? event.timestampMs : System.currentTimeMillis()));
        String mapUrl = EmergencyMessageFormatter.hasValidCoordinates(event.latitude, event.longitude)
                ? String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", event.latitude, event.longitude)
                : "";

        Map<String, Object> alertPayload = buildFirebaseAlertPayload(event, uid);
        alertPayload.put("userId", uid);
        alertPayload.put("userName", userName);
        alertPayload.put("userEmail", userEmail);
        alertPayload.put("emotion", resolveEmotionLabel(event.triggerSource));
        alertPayload.put("threatLevel", "High");
        alertPayload.put("confidence", 99.0);
        alertPayload.put("isEmergency", true);
        alertPayload.put("formattedTime", formattedTime);
        alertPayload.put("mapUrl", mapUrl);
        alertPayload.put("smsMessage", smsMessage);
        alertPayload.put("notifiedContacts", notifiedContacts);
        if (event.evidenceRef != null && !event.evidenceRef.isEmpty()) {
            alertPayload.put("audioUrl", event.evidenceRef);
        }

        FirebaseFirestore db = FirebaseFirestore.getInstance();
        Tasks.await(
                db.collection("emergencyAlerts").document(event.alertId)
                        .set(alertPayload, SetOptions.merge()),
                10, TimeUnit.SECONDS);

        SOSLog compatLog = new SOSLog(
                String.valueOf(event.timestampMs),
                buildLogDetail(event),
                event.latitude,
                event.longitude,
                event.evidenceRef != null ? event.evidenceRef : ""
        );
        compatLog.alertId = event.alertId;
        compatLog.id = event.alertId;
        compatLog.userId = uid;
        compatLog.userName = userName;
        compatLog.userEmail = userEmail;
        compatLog.formattedTime = formattedTime;
        compatLog.status = "ACTIVE";
        compatLog.triggerSource = event.triggerSource;
        compatLog.emotion = resolveEmotionLabel(event.triggerSource);
        compatLog.reason = event.reason != null ? event.reason : buildLogDetail(event);
        compatLog.threatLevel = "High";
        compatLog.confidence = 99.0;
        compatLog.isEmergency = true;
        compatLog.mapUrl = mapUrl;
        compatLog.smsMessage = smsMessage;
        compatLog.contactsAlerted = notifiedContacts;
        compatLog.syncedFromOffline = true;

        Tasks.await(
                db.collection("Users").document(uid)
                        .collection("alerts").document(event.alertId)
                        .set(compatLog, SetOptions.merge()),
                10, TimeUnit.SECONDS);

        if (event.hasValidLocation
                && EmergencyMessageFormatter.hasValidCoordinates(event.latitude, event.longitude)) {
            Map<String, Object> locPayload = new HashMap<>();
            locPayload.put("ownerUid", uid);
            locPayload.put("latitude", event.latitude);
            locPayload.put("longitude", event.longitude);
            locPayload.put("accuracyMeters", event.accuracyMeters);
            locPayload.put("alertId", event.alertId);
            locPayload.put("isEmergency", true);
            locPayload.put("status", "ACTIVE");
            locPayload.put("updatedAt", System.currentTimeMillis());
            Tasks.await(
                    db.collection("LiveLocations").document(uid)
                            .set(locPayload, SetOptions.merge()),
                    10, TimeUnit.SECONDS);
        }
    }

    @NonNull
    public static List<Map<String, String>> buildNotifiedContacts(@NonNull Context context) {
        List<Map<String, String>> list = new ArrayList<>();
        for (JSONObject obj : EmergencyContactStore.loadContacts(context)) {
            if (obj == null) {
                continue;
            }
            String name = obj.optString("name", "").trim();
            String number = obj.optString("number", "").trim();
            if (EmergencyContactValidator.validateMobileNumber(number) == null) {
                Map<String, String> item = new HashMap<>();
                item.put("name", name.isEmpty() ? "Emergency Contact" : name);
                item.put("phone", number);
                item.put("number", number);
                item.put("relationship", "Emergency Contact");
                list.add(item);
            }
        }
        return list;
    }

    @NonNull
    private static String resolveEmotionLabel(@Nullable String triggerSource) {
        if (triggerSource == null) {
            return "Emergency SOS";
        }
        String upper = triggerSource.toUpperCase(Locale.US);
        if (upper.contains("VOICE")) {
            return "Voice SOS (Threat Detected)";
        }
        if (upper.contains("HARDWARE")) {
            return "Hardware Pendant SOS";
        }
        if (upper.contains("CHECKIN") || upper.contains("OVERDUE")) {
            return "Missed Check-In SOS";
        }
        if (upper.contains("POWER") || upper.contains("SHAKE")) {
            return "Discreet Trigger SOS";
        }
        return "Emergency SOS";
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
