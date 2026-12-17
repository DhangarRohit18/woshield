package com.example.woshield;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.preference.PreferenceManager;
import android.util.Log;

import androidx.annotation.NonNull;

import com.example.woshield.core.ServiceLocator;
import com.example.woshield.core.UnifiedLocationManager;
import com.example.woshield.emergency.EmergencyDispatchService;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Compatibility facade routing all SOS, check-in escalation, and assistance triggers through the
 * single authoritative {@link com.example.woshield.emergency.EmergencyDispatcher}.
 */
public class EmergencyHelper {
    private static final String TAG = "EmergencyHelper";
    private static volatile boolean isSosDispatching = false;

    public interface EmergencyCallback {
        void onSuccess(double lat, double lon, int contactsNotified);
        void onError(String error);
    }

    public interface AssistanceCallback {
        void onSuccess(double lat, double lon, int contactsNotified);
        void onError(String error);
    }

    public static void dispatchSOS(Context context, String audioUrl, String checkInId, EmergencyCallback callback) {
        if (context == null) {
            if (callback != null) callback.onError("Context unavailable");
            return;
        }
        String triggerSource = (checkInId != null && !checkInId.trim().isEmpty())
                ? "SOS_" + checkInId.trim()
                : "MANUAL_SOS";
        String reason = (checkInId != null && !checkInId.trim().isEmpty())
                ? "SOS Escalated (" + checkInId + ")"
                : (audioUrl != null && !audioUrl.isEmpty() ? "Manual SOS with Audio Evidence" : "Quick SOS Triggered");

        isSosDispatching = true;
        EmergencyDispatchService.EmergencyRequest request = new EmergencyDispatchService.EmergencyRequest(
                triggerSource, reason, checkInId, audioUrl, 0.0, 0.0, 0f, false, true);

        ServiceLocator.getInstance(context).getEmergencyDispatcher().dispatchEmergency(request,
                new EmergencyDispatchService.DispatchCallback() {
                    @Override
                    public void onDispatched(@NonNull EmergencyDispatchService.DispatchResult result) {
                        isSosDispatching = false;
                        if (callback != null) {
                            callback.onSuccess(result.latitude, result.longitude, result.smsQueuedCount);
                        }
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        isSosDispatching = false;
                        if (callback != null) {
                            callback.onError(errorMessage);
                        }
                    }
                });
    }

    public static void dispatchFullEmergency(
            Context context,
            String triggerSource,
            String reason,
            String existingAudioUrl,
            EmergencyCallback callback) {
        if (context == null) {
            if (callback != null) callback.onError("Context unavailable");
            return;
        }
        isSosDispatching = true;
        EmergencyDispatchService.EmergencyRequest request = new EmergencyDispatchService.EmergencyRequest(
                triggerSource != null ? triggerSource : "MANUAL_SOS",
                reason != null ? reason : "Emergency SOS",
                null,
                existingAudioUrl,
                0.0,
                0.0,
                0f,
                false,
                true);

        ServiceLocator.getInstance(context).getEmergencyDispatcher().dispatchEmergency(request,
                new EmergencyDispatchService.DispatchCallback() {
                    @Override
                    public void onDispatched(@NonNull EmergencyDispatchService.DispatchResult result) {
                        isSosDispatching = false;
                        if (callback != null) {
                            callback.onSuccess(result.latitude, result.longitude, result.smsQueuedCount);
                        }
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        isSosDispatching = false;
                        if (callback != null) {
                            callback.onError(errorMessage);
                        }
                    }
                });
    }

    public static void triggerQuickSos(Context context, Location location) {
        if (context == null) return;
        boolean hasLoc = location != null
                && UnifiedLocationManager.isValidLatLng(location.getLatitude(), location.getLongitude());
        double lat = hasLoc ? location.getLatitude() : 0.0;
        double lon = hasLoc ? location.getLongitude() : 0.0;
        float acc = location != null ? location.getAccuracy() : 0f;

        EmergencyDispatchService.EmergencyRequest request = new EmergencyDispatchService.EmergencyRequest(
                "MANUAL_QUICK_SOS", "Quick SOS Triggered", null, null, lat, lon, acc, hasLoc, true);
        ServiceLocator.getInstance(context).getEmergencyDispatcher().dispatchEmergency(request, null);
    }

    public static void dispatchAssistance(Context context, String reason, String routineTitle, String checkInId, AssistanceCallback callback) {
        if (context == null) {
            if (callback != null) callback.onError("Context unavailable");
            return;
        }
        String fullReason = (routineTitle != null && !routineTitle.isEmpty())
                ? "Assistance requested (" + routineTitle + "): " + reason
                : "Assistance requested: " + reason;

        EmergencyDispatchService.EmergencyRequest request = new EmergencyDispatchService.EmergencyRequest(
                "ASSISTANCE_REQUEST", fullReason, checkInId, null, 0.0, 0.0, 0f, false, false);
        ServiceLocator.getInstance(context).getEmergencyDispatcher().dispatchEmergency(request,
                new EmergencyDispatchService.DispatchCallback() {
                    @Override
                    public void onDispatched(@NonNull EmergencyDispatchService.DispatchResult result) {
                        if (callback != null) {
                            callback.onSuccess(result.latitude, result.longitude, result.smsQueuedCount);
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

    public static int sendMissedCheckInAlertSMS(Context context, String reason, String routineTitle, double lat, double lon) {
        if (context == null) return 0;
        boolean hasValid = UnifiedLocationManager.isValidLatLng(lat, lon);
        String msgReason = (routineTitle != null && !routineTitle.isEmpty())
                ? "Missed Check-In (" + routineTitle + "): " + reason
                : "Missed Check-In: " + (reason != null ? reason : "Safety Check");

        EmergencyDispatchService.EmergencyRequest request = new EmergencyDispatchService.EmergencyRequest(
                "CHECKIN_OVERDUE_SOS", msgReason, null, null, lat, lon, 0f, hasValid, true);
        final int[] countHolder = {0};
        ServiceLocator.getInstance(context).getEmergencyDispatcher().dispatchEmergency(request,
                new EmergencyDispatchService.DispatchCallback() {
                    @Override
                    public void onDispatched(@NonNull EmergencyDispatchService.DispatchResult result) {
                        countHolder[0] = result.smsQueuedCount;
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        Log.w(TAG, "Check-in SMS error: " + errorMessage);
                    }
                });
        return countHolder[0];
    }

    public static List<String> getAuthorizedContactNames(Context context) {
        List<String> names = new ArrayList<>();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String contactsJson = prefs.getString("emergency_contacts", "[]");
        try {
            JSONArray array = new JSONArray(contactsJson);
            for (int i = 0; i < array.length(); i++) {
                JSONObject contact = array.getJSONObject(i);
                String name = contact.optString("name", "Contact #" + (i + 1));
                names.add(name);
            }
        } catch (JSONException e) {
            Log.e(TAG, "Error parsing contacts JSON", e);
        }
        return names;
    }

    public static boolean isSosDispatching() {
        return isSosDispatching;
    }
}
