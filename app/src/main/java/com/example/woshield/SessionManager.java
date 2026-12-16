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
    public static final String AUTH_STATIC = "static";
    public static final String AUTH_FIREBASE = "firebase";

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
        String safeRole = StaticLoginHelper.ROLE_ADMIN.equalsIgnoreCase(role)
                ? StaticLoginHelper.ROLE_ADMIN
                : StaticLoginHelper.ROLE_USER;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putBoolean(KEY_IS_LOGGED_IN, true)
                .putString(KEY_USER_EMAIL, email != null ? email.trim() : "")
                .putString(KEY_USER_ROLE, safeRole)
                .putString(KEY_AUTH_TYPE, authType != null ? authType : AUTH_STATIC)
                .commit();
    }

    public static boolean isLoggedIn(Context context) {
        if (context == null) {
            return false;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_IS_LOGGED_IN, false)) {
            return true;
        }
        try {
            return FirebaseAuth.getInstance().getCurrentUser() != null;
        } catch (IllegalStateException ignored) {
            return false;
        }
    }

    public static String getUserRole(Context context) {
        if (context == null) {
            return StaticLoginHelper.ROLE_USER;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_USER_ROLE, StaticLoginHelper.ROLE_USER);
    }

    public static String getUserEmail(Context context) {
        if (context == null) {
            return "";
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_USER_EMAIL, "");
    }

    public static void clearSession(Context context) {
        if (context == null) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    /**
     * Resolves the landing Activity class from login state and role.
     */
    public static Class<?> resolveLandingActivity(boolean loggedIn, String role) {
        if (!loggedIn) {
            return LoginActivity.class;
        }
        if (StaticLoginHelper.ROLE_ADMIN.equalsIgnoreCase(role)) {
            return AdminDashboard.class;
        }
        return HomePage.class;
    }

    public static Intent createLandingIntent(Context context) {
        Class<?> target = resolveLandingActivity(isLoggedIn(context), getUserRole(context));
        return new Intent(context, target);
    }

    /**
     * Checks whether the user is signed in via Firebase, static session, or active demo mode.
     */
    public static boolean isAuthenticated(Context context) {
        return isLoggedIn(context) || (context != null && DemoDataSeeder.isDemoMode(context));
    }

    /**
     * Resolves an active Firebase UID when signed in, falling back to the shared demo UID
     * for static-login or demo sessions so SafeVaani repositories operate seamlessly.
     */
    public static String resolveUid(Context context) {
        try {
            com.google.firebase.auth.FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user != null) {
                return user.getUid();
            }
        } catch (IllegalStateException ignored) {
        }
        return DemoDataSeeder.DEMO_UID;
    }
}
