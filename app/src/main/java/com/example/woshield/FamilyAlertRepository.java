package com.example.woshield;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.HashMap;
import java.util.Map;

/**
 * Repository for querying, managing, and acknowledging safety alerts in the Family Dashboard.
 */
public class FamilyAlertRepository {
    private static final String TAG = "FamilyAlertRepo";

    private final FirebaseFirestore firestore;
    private final FirebaseAuth auth;

    public interface AlertCallback<T> {
        void onSuccess(T result);
        void onError(String errorMessage);
    }

    public FamilyAlertRepository() {
        this.firestore = FirebaseFirestore.getInstance();
        this.auth = FirebaseAuth.getInstance();
    }

    /**
     * Acknowledges an active alert atomically, recording the family member's identity and timestamp.
     */
    public void acknowledgeAlert(@NonNull String wardUid,
                                 @NonNull String alertId,
                                 @Nullable AlertCallback<Void> callback) {
        FirebaseUser currentUser = auth.getCurrentUser();
        String ackBy = currentUser != null
                ? (currentUser.getDisplayName() != null && !currentUser.getDisplayName().isEmpty()
                ? currentUser.getDisplayName() : currentUser.getEmail())
                : "Family Member";

        DocumentReference alertRef = firestore.collection("Users")
                .document(wardUid)
                .collection("alerts")
                .document(alertId);
        long now = System.currentTimeMillis();

        Map<String, Object> updates = new HashMap<>();
        updates.put("status", FamilyAlert.STATUS_ACKNOWLEDGED);
        updates.put("acknowledgedAt", now);
        updates.put("acknowledgedBy", ackBy != null ? ackBy : "Family Member");

        alertRef.update(updates)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "Alert acknowledged: " + alertId + " by " + ackBy);
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Failed acknowledging alert", e);
                    if (callback != null) callback.onError(e.getMessage());
                });
    }

    /**
     * Resolves an alert atomically.
     */
    public void resolveAlert(@NonNull String wardUid,
                             @NonNull String alertId,
                             @Nullable AlertCallback<Void> callback) {
        DocumentReference alertRef = firestore.collection("Users")
                .document(wardUid)
                .collection("alerts")
                .document(alertId);

        Map<String, Object> updates = new HashMap<>();
        updates.put("status", FamilyAlert.STATUS_RESOLVED);
        updates.put("resolvedAt", System.currentTimeMillis());

        alertRef.update(updates)
                .addOnSuccessListener(aVoid -> {
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
    }
}
