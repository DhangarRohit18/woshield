package com.example.woshield;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import com.google.firebase.auth.FirebaseAuth;

/**
 * Persists user/admin authentication state across app closes until explicit logout.
 */
public final class SessionManager {

    public static final String PREFS_NAME = "woshield_session";
    public static final String AUTH_FIREBASE = "firebase";
    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_USER = "user";

    private static final String KEY_IS_LOGGED_IN = "is_logged_in";
    private static final String KEY_USER_EMAIL = "user_email";
    private static final String KEY_USER_ROLE = "user_role";
    private static final String KEY_AUTH_TYPE = "auth_type";

    private SessionManager() {
    }

    public static void saveSession(Context context, String email, String role, String authType) {
        if (context == null) {
            return;
        }
        String safeRole = ROLE_ADMIN.equalsIgnoreCase(role) ? ROLE_ADMIN : ROLE_USER;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putBoolean(KEY_IS_LOGGED_IN, true)
                .putString(KEY_USER_EMAIL, email != null ? email.trim() : "")
                .putString(KEY_USER_ROLE, safeRole)
                .putString(KEY_AUTH_TYPE, authType != null ? authType : AUTH_FIREBASE)
                .apply();
    }

    public static boolean isLoggedIn(Context context) {
        if (context == null) {
            return false;
        }
        try {
            if (FirebaseAuth.getInstance().getCurrentUser() != null) {
                return true;
            }
        } catch (IllegalStateException ignored) {
        }
        return BuildConfig.DEBUG && DemoDataSeeder.isDemoMode(context);
    }

    public static String getUserRole(Context context) {
        if (context == null) {
            return ROLE_USER;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_USER_ROLE, ROLE_USER);
    }

    public static String getUserEmail(Context context) {
        if (context == null) {
            return "";
        }
        try {
            com.google.firebase.auth.FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user != null && user.getEmail() != null) {
                return user.getEmail();
            }
        } catch (IllegalStateException ignored) {
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_USER_EMAIL, "");
    }

    public static void clearSession(Context context) {
        if (context == null) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().clear().apply();
    }

    /**
     * Resolves the landing Activity class from login state and role.
     */
    public static Class<?> resolveLandingActivity(boolean loggedIn, String role) {
        if (!loggedIn) {
            return LoginActivity.class;
        }
        if (ROLE_ADMIN.equalsIgnoreCase(role)) {
            return AdminDashboard.class;
        }
        return HomePage.class;
    }

    public static Intent createLandingIntent(Context context) {
        Class<?> target = resolveLandingActivity(isLoggedIn(context), getUserRole(context));
        return new Intent(context, target);
    }

    /**
     * Checks whether the user has an authenticated Firebase session (or debug demo mode).
     */
    public static boolean isAuthenticated(Context context) {
        return isLoggedIn(context);
    }

    /**
     * Resolves an active Firebase UID when signed in, returning null when unauthenticated
     * (except in debug-only explicit demo mode).
     */
    public static String resolveUid(Context context) {
        try {
            com.google.firebase.auth.FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user != null) {
                return user.getUid();
            }
        } catch (IllegalStateException ignored) {
        }
        if (BuildConfig.DEBUG && context != null && DemoDataSeeder.isDemoMode(context)) {
            return DemoDataSeeder.DEMO_UID;
        }
        return null;
    }
}
