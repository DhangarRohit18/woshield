package com.example.woshield.data.local;

import androidx.annotation.NonNull;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * Room DAO backing durable offline emergency outbox, delivery tracking, and local history.
 */
@Dao
public interface PendingEmergencyDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(@NonNull PendingEmergencyEventEntity entity);

    @Query("SELECT * FROM pending_emergency_events WHERE alertId = :alertId LIMIT 1")
    PendingEmergencyEventEntity findById(@NonNull String alertId);

    @Query("SELECT * FROM pending_emergency_events WHERE cloudSyncStatus != 'SYNCED' ORDER BY timestampMs ASC")
    List<PendingEmergencyEventEntity> getPendingCloudSyncEvents();

    @Query("SELECT * FROM pending_emergency_events WHERE ownerUid = :ownerUid ORDER BY timestampMs DESC LIMIT :limit")
    List<PendingEmergencyEventEntity> getRecentForUser(@NonNull String ownerUid, int limit);

    @Query("SELECT * FROM pending_emergency_events ORDER BY timestampMs DESC LIMIT :limit")
    List<PendingEmergencyEventEntity> getRecentAll(int limit);

    @Query("UPDATE pending_emergency_events SET smsDeliveryStatus = :status, updatedAtMs = :updatedAt WHERE alertId = :alertId")
    void updateSmsStatus(@NonNull String alertId, @NonNull String status, long updatedAt);

    @Query("UPDATE pending_emergency_events SET cloudSyncStatus = :status, dispatchStatus = :dispatchStatus, retryCount = :retryCount, errorMessage = :errorMessage, updatedAtMs = :updatedAt WHERE alertId = :alertId")
    void updateCloudSync(@NonNull String alertId, @NonNull String status, @NonNull String dispatchStatus, int retryCount, String errorMessage, long updatedAt);

    @Query("DELETE FROM pending_emergency_events WHERE timestampMs < :cutoffMs AND cloudSyncStatus = 'SYNCED'")
    void purgeOldSynced(long cutoffMs);
}
