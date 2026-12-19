package com.example.woshield.auth;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.AdminDashboard;
import com.example.woshield.BuildConfig;
import com.example.woshield.DemoDataSeeder;
import com.example.woshield.HomePage;
import com.example.woshield.LoginActivity;

/**
 * Authoritative session state manager backed by FirebaseAuth UID and persisted role metadata.
 * Unauthenticated callers never receive synthetic or fallback UIDs in production builds.
 */
public final class UserSessionManager {

    public static final String PREFS_NAME = "woshield_session";
    public static final String AUTH_FIREBASE = "firebase";
    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_USER = "user";

    private static final String KEY_IS_LOGGED_IN = "is_logged_in";
    private static final String KEY_USER_EMAIL = "user_email";
    private static final String KEY_USER_ROLE = "user_role";
    private static final String KEY_AUTH_TYPE = "auth_type";

    private final Context appContext;
    private final AuthService authService;

    public UserSessionManager(@NonNull Context context, @NonNull AuthService authService) {
        this.appContext = context.getApplicationContext();
        this.authService = authService;
    }

    public boolean isSessionActive() {
        if (authService.isAuthenticated()) {
            return true;
        }
        return BuildConfig.DEBUG && DemoDataSeeder.isDemoMode(appContext);
    }

    @Nullable
    public String getActiveUid() {
        String uid = authService.getCurrentUid();
        if (uid != null && !uid.trim().isEmpty()) {
            return uid;
        }
        if (BuildConfig.DEBUG && DemoDataSeeder.isDemoMode(appContext)) {
            return DemoDataSeeder.DEMO_UID;
        }
        return null;
    }

    @NonNull
    public String getActiveEmail() {
        String email = authService.getCurrentEmail();
        if (email != null && !email.trim().isEmpty()) {
            return email;
        }
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_USER_EMAIL, "");
    }

    @NonNull
    public String getRole() {
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_USER_ROLE, ROLE_USER);
    }

    public boolean isAdmin() {
        return isSessionActive() && ROLE_ADMIN.equalsIgnoreCase(getRole());
    }

    public void saveSession(@Nullable String email, @Nullable String role, @Nullable String authType) {
        String safeRole = ROLE_ADMIN.equalsIgnoreCase(role) ? ROLE_ADMIN : ROLE_USER;
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putBoolean(KEY_IS_LOGGED_IN, true)
                .putString(KEY_USER_EMAIL, email != null ? email.trim() : "")
                .putString(KEY_USER_ROLE, safeRole)
                .putString(KEY_AUTH_TYPE, authType != null ? authType : AUTH_FIREBASE)
                .commit();
    }

    public void clearSession() {
        authService.signOut();
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    public static Class<?> resolveLandingActivity(boolean authenticated, @Nullable String role) {
        if (!authenticated) {
            return LoginActivity.class;
        }
        return ROLE_ADMIN.equalsIgnoreCase(role) ? AdminDashboard.class : HomePage.class;
    }
}
