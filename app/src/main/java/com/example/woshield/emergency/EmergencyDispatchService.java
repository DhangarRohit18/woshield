package com.example.woshield.emergency;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.data.local.PendingEmergencyEventEntity;

import java.util.List;

/**
 * Authoritative contract for WoShield emergency dispatching, deduplication, and offline outbox sync.
 */
public interface EmergencyDispatchService {

    final class EmergencyRequest {
        public final String triggerSource;
        public final String reason;
        public final String checkInId;
        public final String evidenceRef;
        public final double knownLatitude;
        public final double knownLongitude;
        public final float accuracyMeters;
        public final boolean hasKnownLocation;
        public final boolean allowMeshBroadcast;

        public EmergencyRequest(
                @NonNull String triggerSource,
                @NonNull String reason,
                @Nullable String checkInId,
                @Nullable String evidenceRef,
                double knownLatitude,
                double knownLongitude,
                float accuracyMeters,
                boolean hasKnownLocation,
                boolean allowMeshBroadcast) {
            this.triggerSource = triggerSource;
            this.reason = reason;
            this.checkInId = checkInId;
            this.evidenceRef = evidenceRef;
            this.knownLatitude = knownLatitude;
            this.knownLongitude = knownLongitude;
            this.accuracyMeters = accuracyMeters;
            this.hasKnownLocation = hasKnownLocation;
            this.allowMeshBroadcast = allowMeshBroadcast;
        }

        public static EmergencyRequest quickSos(@NonNull String triggerSource, @NonNull String reason) {
            return new EmergencyRequest(triggerSource, reason, null, null, 0.0, 0.0, 0f, false, true);
        }
    }

    final class DispatchResult {
        public final String alertId;
        public final boolean duplicateSuppressed;
        public final boolean smsPermissionMissing;
        public final boolean noContactsSaved;
        public final int smsQueuedCount;
        public final double latitude;
        public final double longitude;
        public final boolean hasValidLocation;
        public final String statusSummary;

        public DispatchResult(
                @NonNull String alertId,
                boolean duplicateSuppressed,
                boolean smsPermissionMissing,
                boolean noContactsSaved,
                int smsQueuedCount,
                double latitude,
                double longitude,
                boolean hasValidLocation,
                @NonNull String statusSummary) {
            this.alertId = alertId;
            this.duplicateSuppressed = duplicateSuppressed;
            this.smsPermissionMissing = smsPermissionMissing;
            this.noContactsSaved = noContactsSaved;
            this.smsQueuedCount = smsQueuedCount;
            this.latitude = latitude;
            this.longitude = longitude;
            this.hasValidLocation = hasValidLocation;
            this.statusSummary = statusSummary;
        }
    }

    interface DispatchCallback {
        void onDispatched(@NonNull DispatchResult result);

        void onError(@NonNull String errorMessage);
    }

    void dispatchEmergency(@NonNull EmergencyRequest request, @Nullable DispatchCallback callback);

    void flushPendingOutbox();

    @NonNull
    List<PendingEmergencyEventEntity> getRecentHistoryBlocking(@Nullable String ownerUid, int limit);
}
