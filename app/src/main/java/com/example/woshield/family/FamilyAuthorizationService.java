package com.example.woshield.family;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.CirclePermissions;
import com.example.woshield.FamilyMember;

/**
 * Authoritative contract for Family Circle permissions, expiry checks, and ward access.
 */
public interface FamilyAuthorizationService {

    boolean isMemberAuthorizedForLocation(@Nullable String observerUid, @NonNull FamilyMember targetMember, long nowMs);

    boolean isMemberAuthorizedForAlerts(@Nullable String observerUid, @NonNull FamilyMember targetMember, long nowMs);

    boolean hasActiveSharePermission(@Nullable String actorUid, @Nullable String ownerUid, @Nullable CirclePermissions permissions, long nowMs);
}
