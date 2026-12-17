package com.example.woshield.data.local;

import androidx.annotation.NonNull;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

/**
 * DAO for durable packet replay detection.
 */
@Dao
public interface ReplayGuardDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertIfNew(@NonNull ReplayGuardEntity entity);

    @Query("SELECT * FROM replay_guards WHERE packetId = :packetId LIMIT 1")
    ReplayGuardEntity findById(@NonNull String packetId);

    @Query("SELECT COUNT(*) FROM replay_guards WHERE senderFingerprint = :senderFingerprint AND receivedAtMs >= :sinceMs")
    int countRecentFromSender(@NonNull String senderFingerprint, long sinceMs);

    @Query("DELETE FROM replay_guards WHERE expiresAtMs < :nowMs")
    void pruneExpired(long nowMs);
}
