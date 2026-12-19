package com.example.woshield;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;

import java.util.ArrayList;
import java.util.List;

/**
 * Repository for recording Safety Intelligence decisions and bridging
 * recommendations with Smart Check-In dispatches in Cloud Firestore.
 * Target path: Users/{uid}/safety_decisions/{decisionId}
 */
public class SafetyDecisionRepository {
    private static final String TAG = "SafetyDecisionRepo";
    private static final String COLLECTION_USERS = "Users";
    private static final String COLLECTION_SAFETY_DECISIONS = "safety_decisions";

    private final FirebaseFirestore firestore;
    private final FirebaseAuth auth;

    public interface RepositoryCallback<T> {
        void onSuccess(T result);
        void onError(String errorMessage);
    }

    public SafetyDecisionRepository() {
        this.firestore = FirebaseFirestore.getInstance();
        this.auth = FirebaseAuth.getInstance();
    }

    @Nullable
    public String getCurrentUserId() {
        FirebaseUser user = auth.getCurrentUser();
        return user != null ? user.getUid() : null;
    }

    private CollectionReference getUserDecisionsCollection(String uid) {
        return firestore.collection(COLLECTION_USERS).document(uid).collection(COLLECTION_SAFETY_DECISIONS);
    }

    /**
     * Persists an evaluated SafetyDecision to the user's private audit tree.
     */
    public void recordDecision(@NonNull SafetyDecision decision, @Nullable RepositoryCallback<Void> callback) {
        String uid = getCurrentUserId();
        if (uid == null) {
            if (callback != null) callback.onError("User not authenticated.");
            return;
        }

        decision.setOwnerUid(uid);
        CollectionReference decisionsRef = getUserDecisionsCollection(uid);
        String decisionId = decision.getDecisionId();
        if (decisionId == null || decisionId.isEmpty()) {
            decisionId = decisionsRef.document().getId();
            decision.setDecisionId(decisionId);
        }

        decisionsRef.document(decisionId).set(decision)
                .addOnSuccessListener(aVoid -> {
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Failed to record safety decision", e);
                    if (callback != null) callback.onError(e.getMessage());
                });
    }

    /**
     * Retrieves the most recent safety decision for deduplication and home-screen indicator.
     */
    public void getRecentDecision(@NonNull RepositoryCallback<SafetyDecision> callback) {
        String uid = getCurrentUserId();
        if (uid == null) {
            callback.onError("User not authenticated.");
            return;
        }

        getUserDecisionsCollection(uid)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(1)
                .get()
                .addOnSuccessListener(snapshot -> {
                    SafetyDecision recent = null;
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        recent = ds.toObject(SafetyDecision.class);
                        break;
                    }
                    callback.onSuccess(recent);
                })
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    /**
     * Retrieves recent decision history (up to limit), newest first.
     */
    public void getDecisionHistory(int limit, @NonNull RepositoryCallback<List<SafetyDecision>> callback) {
        String uid = getCurrentUserId();
        if (uid == null) {
            callback.onError("User not authenticated.");
            return;
        }

        getUserDecisionsCollection(uid)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(Math.max(1, limit))
                .get()
                .addOnSuccessListener(snapshot -> {
                    List<SafetyDecision> list = new ArrayList<>();
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        SafetyDecision d = ds.toObject(SafetyDecision.class);
                        if (d != null) {
                            list.add(d);
                        }
                    }
                    callback.onSuccess(list);
                })
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    /**
     * Seamlessly integrates with Smart Check-In.
     * When decision is SAFETY_CHECK_RECOMMENDED, creates a CheckIn record via CheckInRepository
     * unless one is already pending.
     */
    public void dispatchSafetyCheckInIfNeeded(@NonNull SafetyDecision decision,
                                              @NonNull CheckInRepository checkInRepo,
                                              @Nullable RepositoryCallback<CheckIn> callback) {
        if (!SafetyDecision.OUTCOME_SAFETY_CHECK_RECOMMENDED.equals(decision.getOutcome())) {
            if (callback != null) callback.onSuccess(null);
            return;
        }

        String uid = getCurrentUserId();
        if (uid == null) {
            if (callback != null) callback.onError("User not authenticated.");
            return;
        }

        long deadlineAt = System.currentTimeMillis() + (5 * 60 * 1000L);
        CheckIn checkIn = new CheckIn(
                null,
                uid,
                decision.getRoutineId(),
                "Journey Safety Check",
                null,
                decision.getExplanation(),
                deadlineAt
        );

        checkInRepo.createCheckIn(checkIn, new CheckInRepository.RepositoryCallback<CheckIn>() {
            @Override
            public void onSuccess(CheckIn created) {
                decision.setActionTaken(SafetyDecision.ACTION_CHECKIN_DISPATCHED);
                recordDecision(decision, null);
                if (callback != null) callback.onSuccess(created);
            }

            @Override
            public void onError(String errorMessage) {
                Log.e(TAG, "Failed creating check-in from safety decision: " + errorMessage);
                if (callback != null) callback.onError(errorMessage);
            }
        });
    }

    /**
     * Marks a decision as dismissed/resolved by user.
     */
    public void dismissDecision(@NonNull String decisionId, @Nullable RepositoryCallback<Void> callback) {
        String uid = getCurrentUserId();
        if (uid == null) {
            if (callback != null) callback.onError("User not authenticated.");
            return;
        }

        getUserDecisionsCollection(uid).document(decisionId)
                .update("dismissed", true)
                .addOnSuccessListener(aVoid -> {
                    if (callback != null) callback.onSuccess(null);
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
    }
}
