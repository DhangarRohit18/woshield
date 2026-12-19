package com.example.woshield;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.core.ResultCallback;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.EventListener;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.QuerySnapshot;

import java.util.HashMap;
import java.util.Map;

public class SafePlaceRepository {

    private final FirebaseFirestore firestore;
    private final FirebaseAuth mAuth;

    public SafePlaceRepository() {
        this.firestore = FirebaseFirestore.getInstance();
        this.mAuth = FirebaseAuth.getInstance();
    }

    @Nullable
    private String getCurrentUserId() {
        FirebaseUser user = mAuth.getCurrentUser();
        return user != null ? user.getUid() : null;
    }

    @Nullable
    public CollectionReference getSafePlacesCollection() {
        String uid = getCurrentUserId();
        if (uid == null) return null;
        return firestore.collection("Users").document(uid).collection("safePlaces");
    }

    @Nullable
    public ListenerRegistration listenToSafePlaces(@NonNull EventListener<QuerySnapshot> listener) {
        CollectionReference ref = getSafePlacesCollection();
        if (ref == null) return null;
        return ref.addSnapshotListener(listener);
    }

    public void saveSafePlace(@NonNull SafePlace place, @Nullable ResultCallback<Void> callback) {
        CollectionReference ref = getSafePlacesCollection();
        if (ref == null) {
            if (callback != null) callback.onError("Not signed in");
            return;
        }

        if (place.getId() == null || place.getId().isEmpty()) {
            String newKey = ref.document().getId();
            place.setId(newKey);
            place.setUserId(getCurrentUserId());
            place.setCreatedAt(System.currentTimeMillis());
        }
        place.setUpdatedAt(System.currentTimeMillis());

        ref.document(place.getId()).set(place)
                .addOnSuccessListener(unused -> {
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
    }

    public void toggleTrusted(@Nullable String placeId, boolean trusted, @Nullable ResultCallback<Void> callback) {
        CollectionReference ref = getSafePlacesCollection();
        if (ref == null || placeId == null) {
            if (callback != null) callback.onError("Invalid place or user session");
            return;
        }

        Map<String, Object> updates = new HashMap<>();
        updates.put("trusted", trusted);
        updates.put("updatedAt", System.currentTimeMillis());

        ref.document(placeId).update(updates)
                .addOnSuccessListener(unused -> {
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
    }

    public void deleteSafePlace(@Nullable String placeId, @Nullable ResultCallback<Void> callback) {
        CollectionReference ref = getSafePlacesCollection();
        if (ref == null || placeId == null) {
            if (callback != null) callback.onError("Invalid place or user session");
            return;
        }

        ref.document(placeId).delete()
                .addOnSuccessListener(unused -> {
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
    }
}
