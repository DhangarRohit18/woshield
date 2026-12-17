package com.example.woshield.data.local;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

/**
 * Persists seen offline BLE/UDP emergency packet IDs to enforce replay protection across app restarts.
 */
@Entity(tableName = "replay_guards")
public class ReplayGuardEntity {

    @PrimaryKey
    @NonNull
    public String packetId;

    public String senderFingerprint;
    public long packetTimestampMs;
    public long receivedAtMs;
    public long expiresAtMs;

    public ReplayGuardEntity() {
        this.packetId = "";
    }

    @Ignore
    public ReplayGuardEntity(@NonNull String packetId, String senderFingerprint, long packetTimestampMs, long receivedAtMs, long expiresAtMs) {
        this.packetId = packetId;
        this.senderFingerprint = senderFingerprint;
        this.packetTimestampMs = packetTimestampMs;
        this.receivedAtMs = receivedAtMs;
        this.expiresAtMs = expiresAtMs;
    }
}
