package com.example.woshield.family;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.CirclePermissions;
import com.example.woshield.FamilyMember;
import com.example.woshield.auth.PermissionValidator;

/**
 * Authoritative implementation enforcing owner-granted CirclePermissions and session expiry.
 */
public class FirebaseFamilyAuthorizationService implements FamilyAuthorizationService {

    @Override
    public boolean isMemberAuthorizedForLocation(@Nullable String observerUid, @NonNull FamilyMember targetMember, long nowMs) {
        return PermissionValidator.canViewLiveLocation(
                observerUid,
                targetMember.getUid(),
                targetMember.getPermissions(),
                nowMs);
    }

    @Override
    public boolean isMemberAuthorizedForAlerts(@Nullable String observerUid, @NonNull FamilyMember targetMember, long nowMs) {
        return PermissionValidator.canReceiveSosAlerts(
                observerUid,
                targetMember.getUid(),
                targetMember.getPermissions(),
                nowMs);
    }

    @Override
    public boolean hasActiveSharePermission(@Nullable String actorUid, @Nullable String ownerUid,
                                            @Nullable CirclePermissions permissions, long nowMs) {
        return PermissionValidator.isOwnerOrAuthorized(actorUid, ownerUid, permissions, nowMs);
    }
}
