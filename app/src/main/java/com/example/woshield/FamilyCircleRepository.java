package com.example.woshield;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.EventListener;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Repository for managing consent-based circle invitations, accepted memberships,
 * granular permissions, and authorized ward observation in Cloud Firestore.
 */
public class FamilyCircleRepository {
    private static final String TAG = "FamilyCircleRepo";

    private static final String COLLECTION_INVITATIONS = "invitations";
    private static final String COLLECTION_CIRCLE_MEMBERS = "circle_members";
    private static final String SUBCOLLECTION_MEMBERS = "members";
    private static final String COLLECTION_USER_WARDS = "user_wards";
    private static final String SUBCOLLECTION_WARDS = "wards";
    private static final String COLLECTION_USERS = "Users";
    private static final String COLLECTION_LIVE_LOCATIONS = "LiveLocations";

    private final FirebaseFirestore firestore;
    private final FirebaseAuth auth;

    public interface RepositoryCallback<T> {
        void onSuccess(T result);
        void onError(String errorMessage);
    }

    public FamilyCircleRepository() {
        this.firestore = FirebaseFirestore.getInstance();
        this.auth = FirebaseAuth.getInstance();
    }

    @Nullable
    public String getCurrentUserId() {
        FirebaseUser user = auth.getCurrentUser();
        return user != null ? user.getUid() : null;
    }

    @Nullable
    public String getCurrentUserEmail() {
        FirebaseUser user = auth.getCurrentUser();
        return user != null ? user.getEmail() : null;
    }

    /**
     * Creates and dispatches a consent-based invitation to a trusted contact.
     */
    public void sendInvitation(@NonNull String recipientEmail,
                               @Nullable String recipientPhone,
                               @NonNull CirclePermissions permissions,
                               @Nullable RepositoryCallback<CircleInvitation> callback) {
        FirebaseUser currentUser = auth.getCurrentUser();
        if (currentUser == null) {
            if (callback != null) callback.onError("Authentication required.");
            return;
        }

        String senderUid = currentUser.getUid();
        String senderEmail = currentUser.getEmail() != null ? currentUser.getEmail() : "";
        String senderName = currentUser.getDisplayName() != null && !currentUser.getDisplayName().isEmpty()
                ? currentUser.getDisplayName() : senderEmail.split("@")[0];

        String cleanRecipientEmail = recipientEmail.toLowerCase(Locale.US).trim();
        if (cleanRecipientEmail.isEmpty()) {
            if (callback != null) callback.onError("Recipient email is required.");
            return;
        }

        if (cleanRecipientEmail.equalsIgnoreCase(senderEmail)) {
            if (callback != null) callback.onError("You cannot invite yourself to your own circle.");
            return;
        }

        String inviteId = firestore.collection(COLLECTION_INVITATIONS).document().getId();
        CircleInvitation invitation = new CircleInvitation(
                inviteId,
                senderUid,
                senderName,
                senderEmail,
                cleanRecipientEmail,
                recipientPhone,
                permissions
        );

        firestore.collection(COLLECTION_INVITATIONS).document(inviteId).set(invitation)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "Invitation sent successfully: " + inviteId);
                    if (callback != null) callback.onSuccess(invitation);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Failed sending invitation", e);
                    if (callback != null) callback.onError(e.getMessage());
                });
    }

    /**
     * Retrieves pending invitations addressed to the signed-in user's email.
     */
    public void getPendingInvitationsForMe(@NonNull RepositoryCallback<List<CircleInvitation>> callback) {
        String myEmail = getCurrentUserEmail();
        if (myEmail == null || myEmail.trim().isEmpty()) {
            callback.onError("User email unavailable.");
            return;
        }

        String cleanEmail = myEmail.toLowerCase(Locale.US).trim();
        firestore.collection(COLLECTION_INVITATIONS)
                .whereEqualTo("recipientEmail", cleanEmail)
                .whereEqualTo("status", CircleInvitation.STATUS_PENDING)
                .get()
                .addOnSuccessListener(snapshot -> {
                    List<CircleInvitation> results = new ArrayList<>();
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        CircleInvitation inv = ds.toObject(CircleInvitation.class);
                        if (inv != null && CircleInvitation.STATUS_PENDING.equals(inv.getStatus()) && !inv.isExpired()) {
                            results.add(inv);
                        }
                    }
                    callback.onSuccess(results);
                })
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    /**
     * Accepts a pending invitation. Establishes the authenticated bidirectional membership atomically.
     */
    public void acceptInvitation(@NonNull CircleInvitation invitation, @NonNull RepositoryCallback<Void> callback) {
        FirebaseUser currentUser = auth.getCurrentUser();
        if (currentUser == null) {
            callback.onError("Authentication required.");
            return;
        }

        String myUid = currentUser.getUid();
        String myEmail = currentUser.getEmail() != null ? currentUser.getEmail() : "";
        String myName = currentUser.getDisplayName() != null && !currentUser.getDisplayName().isEmpty()
                ? currentUser.getDisplayName() : myEmail.split("@")[0];

        String senderUid = invitation.getSenderUid();
        String inviteId = invitation.getInvitationId();

        invitation.setStatus(CircleInvitation.STATUS_ACCEPTED);
        invitation.setRecipientUid(myUid);
        invitation.setRespondedAt(System.currentTimeMillis());

        FamilyMember memberRecord = new FamilyMember(
                myUid,
                myName,
                myEmail,
                invitation.getRecipientPhone(),
                invitation.getPermissions()
        );
        memberRecord.setInvitationId(inviteId);

        FamilyMember wardRecord = new FamilyMember(
                senderUid,
                invitation.getSenderName(),
                invitation.getSenderEmail(),
                "",
                invitation.getPermissions()
        );

        WriteBatch batch = firestore.batch();
        batch.set(firestore.collection(COLLECTION_INVITATIONS).document(inviteId), invitation);
        batch.set(firestore.collection(COLLECTION_CIRCLE_MEMBERS).document(senderUid)
                .collection(SUBCOLLECTION_MEMBERS).document(myUid), memberRecord);
        batch.set(firestore.collection(COLLECTION_USER_WARDS).document(myUid)
                .collection(SUBCOLLECTION_WARDS).document(senderUid), wardRecord);

        batch.commit()
                .addOnSuccessListener(v -> callback.onSuccess(null))
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    /**
     * Rejects an invitation.
     */
    public void rejectInvitation(@NonNull CircleInvitation invitation, @NonNull RepositoryCallback<Void> callback) {
        String inviteId = invitation.getInvitationId();
        invitation.setStatus(CircleInvitation.STATUS_REJECTED);
        invitation.setRespondedAt(System.currentTimeMillis());

        firestore.collection(COLLECTION_INVITATIONS).document(inviteId).set(invitation)
                .addOnSuccessListener(aVoid -> callback.onSuccess(null))
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    /**
     * Revokes a membership atomically. Both parties immediately lose access to each other's live records.
     */
    public void revokeMembership(@NonNull String targetUid, @NonNull RepositoryCallback<Void> callback) {
        String myUid = getCurrentUserId();
        if (myUid == null) {
            callback.onError("Authentication required.");
            return;
        }

        WriteBatch batch = firestore.batch();
        batch.delete(firestore.collection(COLLECTION_CIRCLE_MEMBERS).document(myUid)
                .collection(SUBCOLLECTION_MEMBERS).document(targetUid));
        batch.delete(firestore.collection(COLLECTION_USER_WARDS).document(targetUid)
                .collection(SUBCOLLECTION_WARDS).document(myUid));
        batch.delete(firestore.collection(COLLECTION_USER_WARDS).document(myUid)
                .collection(SUBCOLLECTION_WARDS).document(targetUid));
        batch.delete(firestore.collection(COLLECTION_CIRCLE_MEMBERS).document(targetUid)
                .collection(SUBCOLLECTION_MEMBERS).document(myUid));

        batch.commit()
                .addOnSuccessListener(aVoid -> callback.onSuccess(null))
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    /**
     * Fetches all wards that the current user is authorized to monitor in the Family Dashboard.
     */
    public void getMyProtectedWards(@NonNull RepositoryCallback<List<FamilyMember>> callback) {
        String myUid = getCurrentUserId();
        if (myUid == null) {
            callback.onError("Authentication required.");
            return;
        }

        firestore.collection(COLLECTION_USER_WARDS).document(myUid).collection(SUBCOLLECTION_WARDS).get()
                .addOnSuccessListener(snapshot -> {
                    List<FamilyMember> wards = new ArrayList<>();
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        FamilyMember member = ds.toObject(FamilyMember.class);
                        if (member != null && (member.getPermissions() == null || !member.getPermissions().isExpired())) {
                            wards.add(member);
                        }
                    }
                    callback.onSuccess(wards);
                })
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    /**
     * Realtime observation of ward's live location (if authorized).
     */
    public ListenerRegistration listenToWardLocation(@NonNull String wardUid,
                                                     @NonNull EventListener<DocumentSnapshot> listener) {
        return firestore.collection(COLLECTION_LIVE_LOCATIONS).document(wardUid)
                .addSnapshotListener(listener);
    }

    /**
     * Realtime observation of ward's latest Check-In status.
     */
    public ListenerRegistration listenToWardLatestCheckIn(@NonNull String wardUid,
                                                          @NonNull EventListener<QuerySnapshot> listener) {
        return firestore.collection(COLLECTION_USERS).document(wardUid).collection("checkIns")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(1)
                .addSnapshotListener(listener);
    }

    /**
     * Realtime observation of ward's alerts (SOS, assistance, missed check-in).
     */
    public ListenerRegistration listenToWardAlerts(@NonNull String wardUid,
                                                   @NonNull EventListener<QuerySnapshot> listener) {
        return firestore.collection(COLLECTION_USERS).document(wardUid).collection("alerts")
                .limit(15)
                .addSnapshotListener(listener);
    }
}
