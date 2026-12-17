package com.example.woshield.admin;

import android.content.Context;

import androidx.annotation.NonNull;

import com.example.woshield.core.ResultCallback;
import com.example.woshield.core.ServiceLocator;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.Map;

/**
 * Admin governance service (Module 10) handling moderation of community danger-zone
 * reports, verification of public safe places, and aggregate platform counts without
 * exposing private user location histories, audio evidence, or family data.
 */
public class AdminModerationService {

    public static final class AggregatePlatformStats {
        public final int pendingReports;
        public final int approvedDangerZones;
        public final int rejectedReports;
        public final int verifiedSafePlaces;

        public AggregatePlatformStats(int pendingReports, int approvedDangerZones,
                                      int rejectedReports, int verifiedSafePlaces) {
            this.pendingReports = pendingReports;
            this.approvedDangerZones = approvedDangerZones;
            this.rejectedReports = rejectedReports;
            this.verifiedSafePlaces = verifiedSafePlaces;
        }
    }

    private final Context appContext;
    private final DatabaseReference rootRef;

    public AdminModerationService(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.rootRef = FirebaseDatabase.getInstance().getReference();
    }

    public boolean isAuthorizedAdmin() {
        return ServiceLocator.getInstance(appContext).getSessionManager().isAdmin();
    }

    public void moderateDangerZone(@NonNull String key, boolean approve, @NonNull ResultCallback<Void> callback) {
        if (!isAuthorizedAdmin()) {
            callback.onError("Administrator authorization required.");
            return;
        }
        String newStatus = approve ? "approved" : "rejected";
        Map<String, Object> updates = new HashMap<>();
        updates.put("DangerZones/" + key + "/status", newStatus);
        updates.put("communityReports/" + key + "/status", newStatus);
        updates.put("communityReports/" + key + "/credibilityStatus", approve ? "VERIFIED" : "REJECTED");
        updates.put("communityReports/" + key + "/moderatedAtMs", System.currentTimeMillis());

        rootRef.updateChildren(updates)
                .addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    public void verifySafePlace(
            @NonNull String placeId,
            @NonNull String sourceUrl,
            long expiresAtMs,
            @NonNull ResultCallback<Void> callback) {
        if (!isAuthorizedAdmin()) {
            callback.onError("Administrator authorization required.");
            return;
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put("verificationStatus", "VERIFIED");
        updates.put("trusted", true);
        updates.put("sourceUrl", sourceUrl.trim());
        updates.put("lastVerifiedAt", System.currentTimeMillis());
        updates.put("expiresAt", expiresAtMs);

        rootRef.child("SafePlaces").child(placeId).updateChildren(updates)
                .addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    public void fetchAggregateStats(@NonNull ResultCallback<AggregatePlatformStats> callback) {
        if (!isAuthorizedAdmin()) {
            callback.onError("Administrator authorization required.");
            return;
        }
        rootRef.child("DangerZones").limitToLast(200).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot dangerSnap) {
                int pending = 0;
                int approved = 0;
                int rejected = 0;
                for (DataSnapshot ds : dangerSnap.getChildren()) {
                    String status = ds.child("status").getValue(String.class);
                    if ("approved".equalsIgnoreCase(status)) approved++;
                    else if ("rejected".equalsIgnoreCase(status)) rejected++;
                    else pending++;
                }
                final int fp = pending;
                final int fa = approved;
                final int fr = rejected;

                rootRef.child("SafePlaces").limitToLast(200).addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot safeSnap) {
                        int verified = 0;
                        for (DataSnapshot ds : safeSnap.getChildren()) {
                            String vStatus = ds.child("verificationStatus").getValue(String.class);
                            if ("VERIFIED".equalsIgnoreCase(vStatus)) {
                                verified++;
                            }
                        }
                        callback.onSuccess(new AggregatePlatformStats(fp, fa, fr, verified));
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        callback.onSuccess(new AggregatePlatformStats(fp, fa, fr, 0));
                    }
                });
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                callback.onError(error.getMessage());
            }
        });
    }
}
