package com.example.woshield;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;

import com.example.woshield.core.ServiceLocator;
import com.example.woshield.emergency.EmergencyDispatchService;

/**
 * Compatibility facade delegating emergency queueing and connectivity-driven syncing
 * to the single authoritative {@link com.example.woshield.emergency.EmergencyDispatcher}
 * backed by Room + WorkManager.
 */
public class OfflineEmergencyManager {
    private static final String TAG = "OfflineEmergencyManager";
    private static boolean isNetworkCallbackRegistered = false;

    public interface DispatchCallback {
        void onDispatched(boolean wasOnline, SOSLog log);
        void onError(String error);
    }

    public static void dispatchAlert(Context context, SOSLog log, DispatchCallback callback) {
        if (context == null) {
            if (callback != null) callback.onError("Context unavailable");
            return;
        }
        SOSLog safeLog = log != null ? log : new SOSLog();
        boolean hasKnown = safeLog.latitude != 0.0 || safeLog.longitude != 0.0;
        EmergencyDispatchService.EmergencyRequest req = new EmergencyDispatchService.EmergencyRequest(
                safeLog.triggerSource != null && !safeLog.triggerSource.isEmpty() ? safeLog.triggerSource : "SOS",
                safeLog.reason != null && !safeLog.reason.isEmpty() ? safeLog.reason : "Emergency Alert",
                null,
                safeLog.audioUrl,
                safeLog.latitude,
                safeLog.longitude,
                0f,
                hasKnown,
                true
        );

        ServiceLocator.getInstance(context).getEmergencyDispatcher().dispatchEmergency(req,
                new EmergencyDispatchService.DispatchCallback() {
                    @Override
                    public void onDispatched(@NonNull EmergencyDispatchService.DispatchResult result) {
                        safeLog.alertId = result.alertId;
                        safeLog.latitude = result.latitude;
                        safeLog.longitude = result.longitude;
                        if (callback != null) {
                            callback.onDispatched(isOnline(context), safeLog);
                        }
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        if (callback != null) {
                            callback.onError(errorMessage);
                        }
                    }
                });
    }

    public static boolean isOnline(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network network = cm.getActiveNetwork();
                if (network == null) return false;
                NetworkCapabilities actNw = cm.getNetworkCapabilities(network);
                return actNw != null && (actNw.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || actNw.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                        || actNw.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
            } else {
                android.net.NetworkInfo netInfo = cm.getActiveNetworkInfo();
                return netInfo != null && netInfo.isConnected();
            }
        } catch (Exception e) {
            Log.w(TAG, "Network check error", e);
            return false;
        }
    }

    public static synchronized void flushPendingQueue(Context context) {
        if (context == null || !isOnline(context)) return;
        ServiceLocator.getInstance(context).getEmergencyDispatcher().flushPendingOutbox();
    }

    public static synchronized void registerNetworkCallback(Context context) {
        if (context == null || isNetworkCallbackRegistered) return;
        Context appContext = context.getApplicationContext();
        try {
            ConnectivityManager cm = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;

            ConnectivityManager.NetworkCallback netCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    Log.d(TAG, "Network restored. Scheduling emergency outbox sync...");
                    flushPendingQueue(appContext);
                }
            };

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(netCallback);
            } else {
                NetworkRequest req = new NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build();
                cm.registerNetworkCallback(req, netCallback);
            }
            isNetworkCallbackRegistered = true;
        } catch (Exception e) {
            Log.w(TAG, "Failed registering network callback", e);
        }
    }
}
