package com.example.woshield.auth;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.User;
import com.example.woshield.core.ResultCallback;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

/**
 * Authoritative Firebase Authentication implementation with RTDB role lookup.
 */
public class FirebaseAuthService implements AuthService {

    private final FirebaseAuth firebaseAuth;
    private final DatabaseReference usersRef;

    public FirebaseAuthService() {
        this.firebaseAuth = FirebaseAuth.getInstance();
        this.usersRef = FirebaseDatabase.getInstance().getReference("Users");
    }

    @Override
    public boolean isAuthenticated() {
        try {
            return firebaseAuth.getCurrentUser() != null;
        } catch (IllegalStateException ignored) {
            return false;
        }
    }

    @Nullable
    @Override
    public String getCurrentUid() {
        try {
            FirebaseUser user = firebaseAuth.getCurrentUser();
            return user != null ? user.getUid() : null;
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    @Nullable
    @Override
    public String getCurrentEmail() {
        try {
            FirebaseUser user = firebaseAuth.getCurrentUser();
            return user != null ? user.getEmail() : null;
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    @Override
    public void signInWithEmail(@NonNull String email, @NonNull String password, @NonNull ResultCallback<String> callback) {
        firebaseAuth.signInWithEmailAndPassword(email.trim(), password)
                .addOnCompleteListener(task -> {
                    if (!task.isSuccessful() || firebaseAuth.getCurrentUser() == null) {
                        callback.onError(task.getException() != null ? task.getException().getMessage() : "Authentication failed");
                        return;
                    }
                    String uid = firebaseAuth.getCurrentUser().getUid();
                    usersRef.child(uid).child("role").addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull DataSnapshot snapshot) {
                            String role = snapshot.getValue(String.class);
                            callback.onSuccess(role != null ? role : UserSessionManager.ROLE_USER);
                        }

                        @Override
                        public void onCancelled(@NonNull DatabaseError error) {
                            callback.onSuccess(UserSessionManager.ROLE_USER);
                        }
                    });
                });
    }

    @Override
    public void registerWithEmail(@NonNull String name, @NonNull String email, @NonNull String password, @NonNull ResultCallback<String> callback) {
        firebaseAuth.createUserWithEmailAndPassword(email.trim(), password)
                .addOnCompleteListener(task -> {
                    if (!task.isSuccessful() || firebaseAuth.getCurrentUser() == null) {
                        callback.onError(task.getException() != null ? task.getException().getMessage() : "Registration failed");
                        return;
                    }
                    String uid = firebaseAuth.getCurrentUser().getUid();
                    User user = new User(name.trim(), email.trim(), UserSessionManager.ROLE_USER);
                    usersRef.child(uid).setValue(user)
                            .addOnSuccessListener(unused -> callback.onSuccess(uid))
                            .addOnFailureListener(e -> callback.onError(e.getMessage()));
                });
    }

    @Override
    public void sendPasswordReset(@NonNull String email, @NonNull ResultCallback<Void> callback) {
        firebaseAuth.sendPasswordResetEmail(email.trim())
                .addOnSuccessListener(callback::onSuccess)
                .addOnFailureListener(e -> callback.onError(e.getMessage()));
    }

    @Override
    public void signOut() {
        try {
            firebaseAuth.signOut();
        } catch (IllegalStateException ignored) {
        }
    }
}
