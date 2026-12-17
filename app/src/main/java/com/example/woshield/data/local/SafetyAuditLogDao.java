package com.example.woshield.data.local;

import androidx.annotation.NonNull;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * DAO for privacy & safety audit logging with data-retention expiry pruning.
 */
@Dao
public interface SafetyAuditLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(@NonNull SafetyAuditLogEntity log);

    @Query("SELECT * FROM safety_audit_logs WHERE ownerUid = :ownerUid ORDER BY timestampMs DESC LIMIT :limit")
    List<SafetyAuditLogEntity> getRecentForUser(@NonNull String ownerUid, int limit);

    @Query("DELETE FROM safety_audit_logs WHERE expiresAtMs > 0 AND expiresAtMs < :nowMs")
    void pruneExpired(long nowMs);

    @Query("DELETE FROM safety_audit_logs WHERE ownerUid = :ownerUid")
    void deleteAllForUser(@NonNull String ownerUid);
}
