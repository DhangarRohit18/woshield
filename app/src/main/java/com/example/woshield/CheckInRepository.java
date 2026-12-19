package com.example.woshield;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.EventListener;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

/**
 * Data access and atomic state-transition repository for Woshield Check-In records in Cloud Firestore.
 * Target path: Users/{uid}/checkIns/{checkInId}
 */
public class CheckInRepository {
    private static final String TAG = "CheckInRepository";
    private static final String COLLECTION_USERS = "Users";
    private static final String COLLECTION_CHECK_INS = "checkIns";

    private final FirebaseFirestore firestore;
    private final FirebaseAuth auth;

    public interface RepositoryCallback<T> {
        void onSuccess(T result);
        void onError(String errorMessage);
    }

    public CheckInRepository() {
        this.firestore = FirebaseFirestore.getInstance();
        this.auth = FirebaseAuth.getInstance();
    }

    @Nullable
    private String getCurrentUserId() {
        FirebaseUser user = auth.getCurrentUser();
        return user != null ? user.getUid() : null;
    }

    private CollectionReference getUserCheckInsCollection(String uid) {
        return firestore.collection(COLLECTION_USERS).document(uid).collection(COLLECTION_CHECK_INS);
    }

    /**
     * Creates a new CheckIn record.
     * Prevents duplicate active check-ins for the same routine/event.
     */
    public void createCheckIn(@NonNull CheckIn checkIn, @Nullable RepositoryCallback<CheckIn> callback) {
        String uid = getCurrentUserId();
        if (uid == null) {
            if (callback != null) callback.onError("User not authenticated.");
            return;
        }

        checkIn.setOwnerUid(uid);

        CollectionReference userCheckIns = getUserCheckInsCollection(uid);
        userCheckIns.whereEqualTo("status", CheckIn.STATUS_PENDING).get()
                .addOnSuccessListener(snapshot -> {
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        CheckIn existing = ds.toObject(CheckIn.class);
                        if (existing != null && !existing.isExpired()) {
                            if ((existing.getRoutineId() != null && existing.getRoutineId().equals(checkIn.getRoutineId()))
                                    || (checkIn.getRoutineId() == null && existing.getRoutineId() == null)) {
                                Log.d(TAG, "Reusing existing pending check-in: " + existing.getCheckInId());
                                if (callback != null) callback.onSuccess(existing);
                                return;
                            }
                        }
                    }

                    String id = checkIn.getCheckInId();
                    if (id == null || id.isEmpty()) {
                        id = userCheckIns.document().getId();
                        checkIn.setCheckInId(id);
                    }

                    long now = System.currentTimeMillis();
                    checkIn.setCreatedAt(now);
                    checkIn.setUpdatedAt(now);

                    userCheckIns.document(id).set(checkIn)
                            .addOnSuccessListener(aVoid -> {
                                Log.d(TAG, "Check-in created: " + checkIn.getCheckInId());
                                if (callback != null) callback.onSuccess(checkIn);
                            })
                            .addOnFailureListener(e -> {
                                Log.e(TAG, "Failed to create check-in", e);
                                if (callback != null) callback.onError(e.getMessage());
                            });
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
    }

    /**
     * Atomically transitions a check-in response (I'M SAFE, ASSISTANCE, SOS).
     * Prevents race conditions with deadline timeout workers or concurrent taps.
     */
    public void respondCheckIn(@NonNull String checkInId,
                               @NonNull String targetStatus,
                               @NonNull String responseNote,
                               double latitude,
                               double longitude,
                               @Nullable RepositoryCallback<CheckIn> callback) {
        String uid = getCurrentUserId();
        if (uid == null) {
            if (callback != null) callback.onError("User not authenticated.");
            return;
        }

        DocumentReference itemRef = getUserCheckInsCollection(uid).document(checkInId);

        firestore.runTransaction(transaction -> {
            DocumentSnapshot snapshot = transaction.get(itemRef);
            CheckIn current = snapshot.exists() ? snapshot.toObject(CheckIn.class) : null;
            if (current == null) {
                throw new IllegalStateException("Updated record unavailable.");
            }

            if (!current.canTransitionTo(targetStatus)) {
                Log.w(TAG, "Invalid state transition requested from " + current.getStatus() + " to " + targetStatus);
                throw new IllegalStateException("Check-in has already been resolved or expired.");
            }

            long now = System.currentTimeMillis();
            current.setStatus(targetStatus);
            current.setResponse(responseNote);
            current.setRespondedAt(now);
            if (latitude != 0.0 || longitude != 0.0) {
                current.setLatitude(latitude);
                current.setLongitude(longitude);
            }
            current.setUpdatedAt(now);

            transaction.set(itemRef, current);
            return current;
        }).addOnSuccessListener(updated -> {
            if (callback != null) callback.onSuccess(updated);
        }).addOnFailureListener(e -> {
            Log.e(TAG, "Transaction error responding to check-in", e);
            if (callback != null) callback.onError(e.getMessage());
        });
    }

    /**
     * Atomically marks a check-in as missed when deadline expires.
     */
    public void markMissed(@NonNull String checkInId,
                           @NonNull String escalationStatus,
                           @Nullable RepositoryCallback<CheckIn> callback) {
        String uid = getCurrentUserId();
        if (uid == null) {
            if (callback != null) callback.onError("User not authenticated.");
            return;
        }

        DocumentReference itemRef = getUserCheckInsCollection(uid).document(checkInId);

        firestore.runTransaction(transaction -> {
            DocumentSnapshot snapshot = transaction.get(itemRef);
            CheckIn current = snapshot.exists() ? snapshot.toObject(CheckIn.class) : null;
            if (current == null) {
                throw new IllegalStateException("Check-in was already resolved before deadline.");
            }

            if (!CheckIn.STATUS_PENDING.equals(current.getStatus())) {
                throw new IllegalStateException("Check-in was already resolved before deadline.");
            }

            if (System.currentTimeMillis() < current.getDeadlineAt() - 1000) {
                throw new IllegalStateException("Deadline has not expired yet.");
            }

            current.setStatus(CheckIn.STATUS_MISSED);
            current.setEscalationStatus(escalationStatus);
            current.setUpdatedAt(System.currentTimeMillis());

            transaction.set(itemRef, current);
            return current;
        }).addOnSuccessListener(updated -> {
            if (callback != null) callback.onSuccess(updated);
        }).addOnFailureListener(e -> {
            if (callback != null) callback.onError(e.getMessage());
        });
    }

    /**
     * Fetches current pending check-in if one exists.
     */
    public void getPendingCheckIn(@NonNull RepositoryCallback<CheckIn> callback) {
        String uid = getCurrentUserId();
        if (uid == null) {
            callback.onError("User not authenticated.");
            return;
        }

        getUserCheckInsCollection(uid)
                .whereEqualTo("status", CheckIn.STATUS_PENDING)
                .get()
                .addOnSuccessListener(snapshot -> {
                    CheckIn latestPending = null;
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        CheckIn item = ds.toObject(CheckIn.class);
                        if (item != null) {
                            if (latestPending == null || item.getCreatedAt() > latestPending.getCreatedAt()) {
                                latestPending = item;
                            }
                        }
                    }
                    callback.onSuccess(latestPending);
                })
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    /**
     * Fetches a specific check-in by ID.
     */
    public void getCheckInById(@NonNull String checkInId, @NonNull RepositoryCallback<CheckIn> callback) {
        String uid = getCurrentUserId();
        if (uid == null) {
            callback.onError("User not authenticated.");
            return;
        }

        getUserCheckInsCollection(uid).document(checkInId).get()
                .addOnSuccessListener(snapshot -> {
                    CheckIn item = snapshot != null ? snapshot.toObject(CheckIn.class) : null;
                    if (item != null) {
                        callback.onSuccess(item);
                    } else {
                        callback.onError("Check-in not found.");
                    }
                })
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    /**
     * Attaches a real-time Firestore snapshot listener to a check-in.
     */
    @Nullable
    public ListenerRegistration attachCheckInListener(@NonNull String checkInId,
                                                      @NonNull EventListener<DocumentSnapshot> listener) {
        String uid = getCurrentUserId();
        if (uid == null) return null;
        return getUserCheckInsCollection(uid).document(checkInId).addSnapshotListener(listener);
    }
}
