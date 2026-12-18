package com.example.woshield.auth;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.example.woshield.CirclePermissions;

/**
 * Authoritative validator for Android runtime permissions, family sharing permissions,
 * and sharing session expiration.
 */
public final class PermissionValidator {

    private PermissionValidator() {
    }

    public static boolean hasPermission(@NonNull Context context, @NonNull String permission) {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasLocationPermission(@NonNull Context context) {
        return hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                || hasPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION);
    }

    public static boolean hasSmsPermission(@NonNull Context context) {
        return hasPermission(context, Manifest.permission.SEND_SMS);
    }

    public static boolean hasAudioRecordPermission(@NonNull Context context) {
        return hasPermission(context, Manifest.permission.RECORD_AUDIO);
    }

    public static boolean hasBlePermissions(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)
                    && hasPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE)
                    && hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT);
        }
        return hasPermission(context, Manifest.permission.BLUETOOTH);
    }

    public static boolean isOwnerOrAuthorized(@Nullable String actorUid, @Nullable String ownerUid,
                                              @Nullable CirclePermissions permissions, long nowMs) {
        if (actorUid == null || actorUid.trim().isEmpty() || ownerUid == null || ownerUid.trim().isEmpty()) {
            return false;
        }
        if (actorUid.equals(ownerUid)) {
            return true;
        }
        if (permissions == null) {
            return false;
        }
        long expiry = permissions.getExpiresAt();
        return expiry <= 0 || expiry > nowMs;
    }

    public static boolean canViewLiveLocation(@Nullable String actorUid, @Nullable String ownerUid,
                                              @Nullable CirclePermissions permissions, long nowMs) {
        if (!isOwnerOrAuthorized(actorUid, ownerUid, permissions, nowMs)) {
            return false;
        }
        if (actorUid != null && actorUid.equals(ownerUid)) {
            return true;
        }
        return permissions != null && permissions.isCanViewLocationAt(nowMs);
    }

    public static boolean canReceiveSosAlerts(@Nullable String actorUid, @Nullable String ownerUid,
                                              @Nullable CirclePermissions permissions, long nowMs) {
        if (!isOwnerOrAuthorized(actorUid, ownerUid, permissions, nowMs)) {
            return false;
        }
        if (actorUid != null && actorUid.equals(ownerUid)) {
            return true;
        }
        return permissions != null && permissions.isCanReceiveSosAt(nowMs);
    }

    public static boolean canViewRoutines(@Nullable String actorUid, @Nullable String ownerUid,
                                          @Nullable CirclePermissions permissions, long nowMs) {
        if (!isOwnerOrAuthorized(actorUid, ownerUid, permissions, nowMs)) {
            return false;
        }
        if (actorUid != null && actorUid.equals(ownerUid)) {
            return true;
        }
        return permissions != null && (permissions.isCanViewJourneyAt(nowMs) || permissions.isCanReceiveRoutineUpdatesAt(nowMs));
    }
}
