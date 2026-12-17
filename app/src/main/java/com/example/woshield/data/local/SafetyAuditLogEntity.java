package com.example.woshield.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

/**
 * Local privacy, consent, and safety audit log entry with retention expiry support.
 */
@Entity(tableName = "safety_audit_logs")
public class SafetyAuditLogEntity {

    @PrimaryKey
    @NonNull
    public String logId;

    public String ownerUid;
    public String category;
    public String action;
    public String details;
    public long timestampMs;
    public long expiresAtMs;
    public boolean synced;

    public SafetyAuditLogEntity() {
        this.logId = "";
    }

    @Ignore
    public SafetyAuditLogEntity(@NonNull String logId, String ownerUid, String category, String action,
                                String details, long timestampMs, long expiresAtMs, boolean synced) {
        this.logId = logId;
        this.ownerUid = ownerUid;
        this.category = category;
        this.action = action;
        this.details = details;
        this.timestampMs = timestampMs;
        this.expiresAtMs = expiresAtMs;
        this.synced = synced;
    }
}
