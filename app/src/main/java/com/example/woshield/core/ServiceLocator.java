package com.example.woshield.core;

import android.content.Context;

import androidx.annotation.NonNull;

import com.example.woshield.auth.AuthService;
import com.example.woshield.auth.FirebaseAuthService;
import com.example.woshield.auth.UserSessionManager;
import com.example.woshield.emergency.EmergencyDispatchService;
import com.example.woshield.emergency.EmergencyDispatcher;

/**
 * Single authoritative service locator ensuring there are never duplicate session managers,
 * location managers, or competing emergency dispatch pipelines.
 */
public final class ServiceLocator {

    private static volatile ServiceLocator instance;

    private final AuthService authService;
    private final UserSessionManager sessionManager;
    private final LocationManager locationManager;
    private volatile EmergencyDispatchService emergencyDispatchService;

    private ServiceLocator(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        this.authService = new FirebaseAuthService();
        this.sessionManager = new UserSessionManager(appContext, authService);
        this.locationManager = new UnifiedLocationManager(appContext);
        this.emergencyDispatchService = new EmergencyDispatcher(appContext, locationManager, sessionManager);
    }

    public static ServiceLocator getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (ServiceLocator.class) {
                if (instance == null) {
                    instance = new ServiceLocator(context);
                }
            }
        }
        return instance;
    }

    public AuthService getAuthService() {
        return authService;
    }

    public UserSessionManager getSessionManager() {
        return sessionManager;
    }

    public LocationManager getLocationManager() {
        return locationManager;
    }

    public EmergencyDispatchService getEmergencyDispatcher() {
        return emergencyDispatchService;
    }

    public void setEmergencyDispatcherForTest(@NonNull EmergencyDispatchService dispatcher) {
        this.emergencyDispatchService = dispatcher;
    }
}
