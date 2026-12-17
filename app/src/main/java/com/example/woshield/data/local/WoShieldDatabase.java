package com.example.woshield.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

/**
 * Authoritative Room persistence layer for WoShield offline emergency outbox,
 * BLE/UDP replay protection, and privacy audit logs.
 */
@Database(
        entities = {
                PendingEmergencyEventEntity.class,
                ReplayGuardEntity.class,
                SafetyAuditLogEntity.class
        },
        version = 1,
        exportSchema = true
)
public abstract class WoShieldDatabase extends RoomDatabase {

    private static volatile WoShieldDatabase instance;

    public abstract PendingEmergencyDao pendingEmergencyDao();

    public abstract ReplayGuardDao replayGuardDao();

    public abstract SafetyAuditLogDao safetyAuditLogDao();

    public static WoShieldDatabase getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (WoShieldDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    WoShieldDatabase.class,
                                    "woshield_local.db")
                            .build();
                }
            }
        }
        return instance;
    }
}
