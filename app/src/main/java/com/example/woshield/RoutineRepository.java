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

public class RoutineRepository {

    private final FirebaseFirestore firestore;
    private final FirebaseAuth mAuth;

    public RoutineRepository() {
        this.firestore = FirebaseFirestore.getInstance();
        this.mAuth = FirebaseAuth.getInstance();
    }

    @Nullable
    private String getCurrentUserId() {
        FirebaseUser user = mAuth.getCurrentUser();
        return user != null ? user.getUid() : null;
    }

    @Nullable
    public CollectionReference getRoutinesCollection() {
        String uid = getCurrentUserId();
        if (uid == null) return null;
        return firestore.collection("Users").document(uid).collection("routines");
    }

    @Nullable
    public ListenerRegistration listenToRoutines(@NonNull EventListener<QuerySnapshot> listener) {
        CollectionReference ref = getRoutinesCollection();
        if (ref == null) return null;
        return ref.addSnapshotListener(listener);
    }

    public void saveRoutine(@NonNull Routine routine, @Nullable ResultCallback<Void> callback) {
        CollectionReference ref = getRoutinesCollection();
        if (ref == null) {
            if (callback != null) callback.onError("Not signed in");
            return;
        }

        if (routine.getId() == null || routine.getId().isEmpty()) {
            String newKey = ref.document().getId();
            routine.setId(newKey);
            routine.setUserId(getCurrentUserId());
            routine.setCreatedAt(System.currentTimeMillis());
        }
        routine.setUpdatedAt(System.currentTimeMillis());

        ref.document(routine.getId()).set(routine)
                .addOnSuccessListener(unused -> {
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
    }

    public void toggleRoutineEnabled(@Nullable String routineId, boolean enabled, @Nullable ResultCallback<Void> callback) {
        CollectionReference ref = getRoutinesCollection();
        if (ref == null || routineId == null) {
            if (callback != null) callback.onError("Invalid routine or user session");
            return;
        }

        Map<String, Object> updates = new HashMap<>();
        updates.put("enabled", enabled);
        updates.put("updatedAt", System.currentTimeMillis());

        ref.document(routineId).update(updates)
                .addOnSuccessListener(unused -> {
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
    }

    public void deleteRoutine(@Nullable String routineId, @Nullable ResultCallback<Void> callback) {
        CollectionReference ref = getRoutinesCollection();
        if (ref == null || routineId == null) {
            if (callback != null) callback.onError("Invalid routine or user session");
            return;
        }

        ref.document(routineId).delete()
                .addOnSuccessListener(unused -> {
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
    }
}
