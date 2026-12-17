package com.example.woshield.auth;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.core.ResultCallback;

/**
 * Single authoritative authentication contract for WoShield.
 */
public interface AuthService {

    boolean isAuthenticated();

    @Nullable
    String getCurrentUid();

    @Nullable
    String getCurrentEmail();

    void signInWithEmail(@NonNull String email, @NonNull String password, @NonNull ResultCallback<String> callback);

    void registerWithEmail(@NonNull String name, @NonNull String email, @NonNull String password, @NonNull ResultCallback<String> callback);

    void sendPasswordReset(@NonNull String email, @NonNull ResultCallback<Void> callback);

    void signOut();
}
