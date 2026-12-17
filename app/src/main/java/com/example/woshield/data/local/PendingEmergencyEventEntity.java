package com.example.woshield.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

/**
 * Durable local emergency outbox & audit entity persisted before any network or optional upload occurs.
 */
@Entity(tableName = "pending_emergency_events")
public class PendingEmergencyEventEntity {

    public static final String DISPATCH_PENDING = "PENDING";
    public static final String DISPATCH_LOCAL_SENT = "DISPATCHED_LOCAL";
    public static final String DISPATCH_SYNCED = "SYNCED";
    public static final String DISPATCH_FAILED = "FAILED";

    public static final String SMS_NOT_SENT = "NOT_SENT";
    public static final String SMS_QUEUED = "QUEUED";
    public static final String SMS_SENT = "SENT";
    public static final String SMS_DELIVERED = "DELIVERED";
    public static final String SMS_FAILED = "FAILED";
    public static final String SMS_NO_CONTACTS = "NO_CONTACTS";
    public static final String SMS_PERMISSION_MISSING = "PERMISSION_MISSING";

    public static final String CLOUD_PENDING = "PENDING";
    public static final String CLOUD_SYNCED = "SYNCED";
    public static final String CLOUD_FAILED = "FAILED";

    @PrimaryKey
    @NonNull
    public String alertId;

    public String ownerUid;
    public String triggerSource;
    public String reason;
    public double latitude;
    public double longitude;
    public float accuracyMeters;
    public boolean hasValidLocation;
    public long timestampMs;
    public String dispatchStatus;
    public String smsDeliveryStatus;
    public String cloudSyncStatus;
    public int retryCount;
    public String evidenceRef;
    public int contactsAlerted;
    public String errorMessage;
    public long updatedAtMs;

    public PendingEmergencyEventEntity() {
        this.alertId = "";
        this.dispatchStatus = DISPATCH_PENDING;
        this.smsDeliveryStatus = SMS_NOT_SENT;
        this.cloudSyncStatus = CLOUD_PENDING;
    }

    @Ignore
    public PendingEmergencyEventEntity(
            @NonNull String alertId,
            String ownerUid,
            String triggerSource,
            String reason,
            double latitude,
            double longitude,
            float accuracyMeters,
            boolean hasValidLocation,
            long timestampMs,
            String evidenceRef) {
        this.alertId = alertId;
        this.ownerUid = ownerUid;
        this.triggerSource = triggerSource;
        this.reason = reason;
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracyMeters = accuracyMeters;
        this.hasValidLocation = hasValidLocation;
        this.timestampMs = timestampMs;
        this.dispatchStatus = DISPATCH_PENDING;
        this.smsDeliveryStatus = SMS_NOT_SENT;
        this.cloudSyncStatus = CLOUD_PENDING;
        this.retryCount = 0;
        this.evidenceRef = evidenceRef;
        this.contactsAlerted = 0;
        this.updatedAtMs = timestampMs;
    }
}
