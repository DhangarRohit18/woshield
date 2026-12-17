package com.example.woshield.community;

import android.location.Location;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.Dataholder;
import com.example.woshield.core.ResultCallback;
import com.example.woshield.core.UnifiedLocationManager;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Community safety reporting repository (Module 7) enforcing Firebase UID ownership,
 * reporter privacy masking, duplicate zone detection, and report expiry.
 */
public class CommunityReportRepository {

    public static final String NODE_DANGER_ZONES = "DangerZones";
    public static final String NODE_COMMUNITY_REPORTS = "communityReports";
    private static final float DUPLICATE_RADIUS_METERS = 150f;
    private static final long DEFAULT_REPORT_TTL_MS = TimeUnit.DAYS.toMillis(14);

    private final DatabaseReference rootRef;
    private final FirebaseAuth auth;

    public CommunityReportRepository() {
        this.rootRef = FirebaseDatabase.getInstance().getReference();
        this.auth = FirebaseAuth.getInstance();
    }

    public void submitDangerZoneReport(
            @NonNull String titleOrDesc,
            @NonNull String details,
            double latitude,
            double longitude,
            @Nullable String evidenceUrl,
            @NonNull ResultCallback<String> callback) {

        FirebaseUser user = auth.getCurrentUser();
        if (user == null) {
            callback.onError("Authentication required to submit community reports.");
            return;
        }
        if (!UnifiedLocationManager.isValidLatLng(latitude, longitude)) {
            callback.onError("Valid coordinates are required.");
            return;
        }

        String uid = user.getUid();
        rootRef.child(NODE_DANGER_ZONES).limitToLast(100).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                for (DataSnapshot ds : snapshot.getChildren()) {
                    Double existingLat = ds.child("latitude").getValue(Double.class);
                    Double existingLng = ds.child("longitude").getValue(Double.class);
                    String status = ds.child("status").getValue(String.class);
                    if (existingLat != null && existingLng != null && !"rejected".equalsIgnoreCase(status)) {
                        float[] dist = new float[1];
                        Location.distanceBetween(latitude, longitude, existingLat, existingLng, dist);
                        if (dist[0] <= DUPLICATE_RADIUS_METERS) {
                            callback.onError("A community danger report already exists within 150m of this spot.");
                            return;
                        }
                    }
                }

                String key = rootRef.child(NODE_COMMUNITY_REPORTS).push().getKey();
                if (key == null) {
                    callback.onError("Unable to generate report key.");
                    return;
                }

                long now = System.currentTimeMillis();
                long expiresAt = now + DEFAULT_REPORT_TTL_MS;
                String maskedReporter = "Community Member #" + uid.substring(0, Math.min(6, uid.length()));

                // Compatible DangerZones entry (privacy-masked reporter identifier)
                Dataholder zone = new Dataholder(maskedReporter, titleOrDesc.trim(), details.trim(), latitude, longitude);

                Map<String, Object> reportPayload = new HashMap<>();
                reportPayload.put("reportId", key);
                reportPayload.put("ownerUid", uid);
                reportPayload.put("reporterAlias", maskedReporter);
                reportPayload.put("description", titleOrDesc.trim());
                reportPayload.put("feedback", details.trim());
                reportPayload.put("latitude", latitude);
                reportPayload.put("longitude", longitude);
                reportPayload.put("status", "pending");
                reportPayload.put("credibilityStatus", "UNVERIFIED");
                reportPayload.put("createdAtMs", now);
                reportPayload.put("expiresAtMs", expiresAt);
                reportPayload.put("serverTimestamp", ServerValue.TIMESTAMP);
                if (evidenceUrl != null && !evidenceUrl.trim().isEmpty()) {
                    reportPayload.put("evidenceUrl", evidenceUrl.trim());
                }

                Map<String, Object> fanout = new HashMap<>();
                fanout.put(NODE_DANGER_ZONES + "/" + key, zone);
                fanout.put(NODE_COMMUNITY_REPORTS + "/" + key, reportPayload);

                rootRef.updateChildren(fanout)
                        .addOnSuccessListener(unused -> callback.onSuccess(key))
                        .addOnFailureListener(e -> callback.onError(e.getMessage()));
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                callback.onError(error.getMessage());
            }
        });
    }
}
