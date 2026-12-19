package com.example.woshield.admin;

import android.content.Context;

import androidx.annotation.NonNull;

import com.example.woshield.core.ResultCallback;
import com.example.woshield.core.ServiceLocator;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.WriteBatch;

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
    private final FirebaseFirestore firestore;

    public AdminModerationService(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.firestore = FirebaseFirestore.getInstance();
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
        WriteBatch batch = firestore.batch();

        DocumentReference zoneRef = firestore.collection("DangerZones").document(key);
        Map<String, Object> zoneUpdates = new HashMap<>();
        zoneUpdates.put("status", newStatus);
        batch.update(zoneRef, zoneUpdates);

        DocumentReference reportRef = firestore.collection("communityReports").document(key);
        Map<String, Object> reportUpdates = new HashMap<>();
        reportUpdates.put("status", newStatus);
        reportUpdates.put("credibilityStatus", approve ? "VERIFIED" : "REJECTED");
        reportUpdates.put("moderatedAtMs", System.currentTimeMillis());
        batch.set(reportRef, reportUpdates, SetOptions.merge());

        batch.commit()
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

        firestore.collection("SafePlaces").document(placeId)
                .set(updates, SetOptions.merge())
                .addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    public void fetchAggregateStats(@NonNull ResultCallback<AggregatePlatformStats> callback) {
        if (!isAuthorizedAdmin()) {
            callback.onError("Administrator authorization required.");
            return;
        }
        firestore.collection("DangerZones").limit(200).get()
                .addOnSuccessListener(dangerSnap -> {
                    int pending = 0;
                    int approved = 0;
                    int rejected = 0;
                    for (DocumentSnapshot ds : dangerSnap.getDocuments()) {
                        String status = ds.getString("status");
                        if ("approved".equalsIgnoreCase(status)) approved++;
                        else if ("rejected".equalsIgnoreCase(status)) rejected++;
                        else pending++;
                    }
                    final int fp = pending;
                    final int fa = approved;
                    final int fr = rejected;

                    firestore.collection("SafePlaces").limit(200).get()
                            .addOnSuccessListener(safeSnap -> {
                                int verified = 0;
                                for (DocumentSnapshot ds : safeSnap.getDocuments()) {
                                    String vStatus = ds.getString("verificationStatus");
                                    if ("VERIFIED".equalsIgnoreCase(vStatus)) {
                                        verified++;
                                    }
                                }
                                callback.onSuccess(new AggregatePlatformStats(fp, fa, fr, verified));
                            })
                            .addOnFailureListener(e -> callback.onSuccess(new AggregatePlatformStats(fp, fa, fr, 0)));
                })
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }
}
