package com.example.woshield;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class SurakshaService extends Service {

    public static final String CHANNEL_ID = "SurakshaServiceChannel";
    private static final String TAG = "SurakshaService";
    public static final String PREF_PAIRED_HARDWARE_UID = "paired_hardware_uid";

    private SpeechRecognizer speechRecognizer;
    private Intent speechRecognizerIntent;
    private SurakshaVoiceAI voiceAI;
    private FusedLocationProviderClient fusedLocationClient;
    private FirebaseFirestore firestore;
    private ListenerRegistration dangerZonesRegistration;
    private ListenerRegistration hardwareAlertsRegistration;
    private ListenerRegistration pairedHardwareAlertsRegistration;
    private ListenerRegistration hardwareEventsRegistration;
    private ListenerRegistration pairedHardwareEventsRegistration;
    private final Set<String> handledHardwareAlertIds = Collections.synchronizedSet(new HashSet<>());
    private long serviceStartedAtMs;

    private List<Dataholder> approvedRedZones = new ArrayList<>();
    private boolean isInRedZone = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable redZoneTask;
    private boolean isListening = false;

    private MediaRecorder mediaRecorder;
    private String audioFilePath;
    private boolean isRecording = false;

    private boolean hasAudioPermission() {
        return ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        CloudinaryHelper.init(this);
        serviceStartedAtMs = System.currentTimeMillis();
        voiceAI = new SurakshaVoiceAI();
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        firestore = FirebaseFirestore.getInstance();

        if (hasAudioPermission()) {
            initializeSpeechRecognizer();
        }
        loadRedZones();
        setupHardwareBridgeListeners();
        startLocationTracking();
    }

    /**
     * Bridges Cloud Firestore hardware alerts & voice/vibration spikes from ESP32 companion
     * to Android EmergencyDispatcher so all saved emergency contacts receive immediate SMS.
     */
    private void setupHardwareBridgeListeners() {
        String activeUid = com.example.woshield.core.ServiceLocator.getInstance(this)
                .getSessionManager().getActiveUid();
        if (activeUid != null && !activeUid.trim().isEmpty()) {
            String trimmedUid = activeUid.trim();
            hardwareAlertsRegistration = attachHardwareAlertListener(trimmedUid);
            hardwareEventsRegistration = attachHardwareEventListener(trimmedUid);
        }

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String pairedHwUid = prefs.getString(PREF_PAIRED_HARDWARE_UID, "");
        if (pairedHwUid != null && !pairedHwUid.trim().isEmpty() && !pairedHwUid.trim().equals(activeUid)) {
            String trimmedPaired = pairedHwUid.trim();
            pairedHardwareAlertsRegistration = attachHardwareAlertListener(trimmedPaired);
            pairedHardwareEventsRegistration = attachHardwareEventListener(trimmedPaired);
        }
    }

    private ListenerRegistration attachHardwareEventListener(String targetUid) {
        return firestore.collection("Users")
                .document(targetUid)
                .collection("hardwareEvents")
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null || snapshot == null) return;
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        Long ts = ds.getLong("timestamp");
                        String eventType = ds.getString("eventType");
                        if (ts != null && ts >= serviceStartedAtMs - 10_000L
                                && ("MIC_PEAK".equals(eventType) || "PRE_ALERT_AUDIO".equals(eventType))) {
                            if (!isListening && !isRecording) {
                                startListening();
                            }
                        }
                    }
                });
    }

    private ListenerRegistration attachHardwareAlertListener(String targetUid) {
        return firestore.collection("Users")
                .document(targetUid)
                .collection("alerts")
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null || snapshot == null) return;
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        String alertId = ds.getString("alertId");
                        if (alertId == null || alertId.isEmpty()) alertId = ds.getId();
                        String triggerSource = ds.getString("triggerSource");
                        Long tsEpoch = ds.getLong("timestampEpoch");
                        if (triggerSource == null || !triggerSource.startsWith("HARDWARE_")) {
                            continue;
                        }
                        if (tsEpoch == null || tsEpoch < serviceStartedAtMs - 10_000L) {
                            continue;
                        }
                        if (!handledHardwareAlertIds.add(alertId)) {
                            continue;
                        }
                        String reason = ds.getString("reason");
                        Double lat = ds.getDouble("latitude");
                        Double lng = ds.getDouble("longitude");
                        boolean useHwCoords = lat != null && lng != null
                                && com.example.woshield.core.UnifiedLocationManager.isValidLatLng(lat, lng);

                        com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest request =
                                new com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest(
                                        triggerSource,
                                        reason != null ? reason : "Hardware safety alert (" + triggerSource + ")",
                                        null,
                                        null,
                                        useHwCoords ? lat : 0.0,
                                        useHwCoords ? lng : 0.0,
                                        0f,
                                        useHwCoords,
                                        true
                                );
                        com.example.woshield.core.ServiceLocator.getInstance(this)
                                .getEmergencyDispatcher()
                                .dispatchEmergency(request, new com.example.woshield.emergency.EmergencyDispatchService.DispatchCallback() {
                                    @Override
                                    public void onDispatched(@NonNull com.example.woshield.emergency.EmergencyDispatchService.DispatchResult result) {
                                        showEmergencyContactAlertNotification("Hardware SOS Sent", result.statusSummary);
                                    }

                                    @Override
                                    public void onError(@NonNull String errorMessage) {
                                        Log.w(TAG, "Hardware bridge SMS dispatch error: " + errorMessage);
                                    }
                                });
                    }
                });
    }

    private void loadRedZones() {
        dangerZonesRegistration = firestore.collection("DangerZones")
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null || snapshot == null) return;
                    approvedRedZones.clear();
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        Dataholder d = ds.toObject(Dataholder.class);
                        if (d != null && "approved".equals(d.getStatus())) {
                            approvedRedZones.add(d);
                        }
                    }
                    Log.d(TAG, "Red Zones loaded: " + approvedRedZones.size());
                });
    }

    private void startLocationTracking() {
        // Efficiency: High accuracy with balanced interval (30s) to catch 50m zones while moving
        LocationRequest locationRequest = LocationRequest.create()
                .setInterval(30000)
                .setFastestInterval(15000)
                .setPriority(Priority.PRIORITY_HIGH_ACCURACY);

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
        }
    }

    private final LocationCallback locationCallback = new LocationCallback() {
        @Override
        public void onLocationResult(@NonNull LocationResult locationResult) {
            Location userLoc = locationResult.getLastLocation();
            if (userLoc != null) {
                MovementTrailTracker.getInstance().recordLocation(userLoc);
                checkIfInRedZone(userLoc);
            }
        }
    };

    private void checkIfInRedZone(Location userLoc) {
        boolean found = false;
        for (Dataholder zone : approvedRedZones) {
            float[] results = new float[1];
            Location.distanceBetween(userLoc.getLatitude(), userLoc.getLongitude(), zone.getLatitude(), zone.getLongitude(), results);
            // REQUIREMENT: 50m radius for approved red zones
            if (results[0] <= 50) { 
                found = true; 
                break; 
            }
        }

        if (found && !isInRedZone) {
            enterRedZone();
        } else if (!found && isInRedZone) {
            exitRedZone();
        }
    }

    private void enterRedZone() {
        isInRedZone = true;
        Log.d(TAG, "Entering Red Zone (50m radius)");
        showRedZoneNotification();
        startRedZoneAlertCycle();
    }

    private void exitRedZone() {
        isInRedZone = false;
        Log.d(TAG, "Exiting Red Zone");
        if (redZoneTask != null) mainHandler.removeCallbacks(redZoneTask);
        updateDefaultNotification();
    }

    private void startRedZoneAlertCycle() {
        if (redZoneTask != null) mainHandler.removeCallbacks(redZoneTask);
        
        redZoneTask = new Runnable() {
            @Override
            public void run() {
                if (isInRedZone) {
                    Log.d(TAG, "Red Zone Analysis: Triggering 2-min cycle protocols");
                    // Trigger analysis (recording + alerts) every 2 minutes as requested
                    processThreatDetected("RED ZONE PROTOCOL", "Inside 50m Danger Area");
                    mainHandler.postDelayed(this, 120000); 
                }
            }
        };
        mainHandler.post(redZoneTask);
    }

    private void processThreatDetected(String category, String keyword) {
        if (isRecording) return;
        isRecording = true;
        Log.i(TAG, "Analysis Triggered: " + category + " [" + keyword + "]. Dispatching immediate emergency pipeline.");
        stopListening();

        com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest request =
                new com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest(
                        "VOICE_AI_" + category,
                        "Acoustic Threat: " + category + " [" + keyword + "]",
                        null,
                        null,
                        0.0,
                        0.0,
                        0f,
                        false,
                        true
                );

        com.example.woshield.core.ServiceLocator.getInstance(this)
                .getEmergencyDispatcher()
                .dispatchEmergency(request, new com.example.woshield.emergency.EmergencyDispatchService.DispatchCallback() {
                    @Override
                    public void onDispatched(@NonNull com.example.woshield.emergency.EmergencyDispatchService.DispatchResult result) {
                        Log.d(TAG, "Voice SOS dispatched immediately: " + result.statusSummary);
                        showEmergencyContactAlertNotification(
                                "Voice Alert Sent (" + category + ")",
                                "Detected '" + keyword + "'. " + result.statusSummary);
                        isRecording = false;
                        startListening();
                    }

                    @Override
                    public void onError(@NonNull String error) {
                        Log.w(TAG, "Voice SOS dispatch error: " + error);
                        isRecording = false;
                        startListening();
                    }
                });
    }

    private void initializeSpeechRecognizer() {
        if (speechRecognizer != null) {
            speechRecognizer.destroy();
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        speechRecognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        speechRecognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        speechRecognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault());
        speechRecognizerIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { isListening = true; }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() { isListening = false; }
            @Override public void onError(int error) {
                isListening = false;
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    Log.w(TAG, "RECORD_AUDIO permission missing; pausing voice recognition loop.");
                    return;
                }
                if (!isRecording) mainHandler.postDelayed(() -> startListening(), 1000);
            }
            @Override public void onResults(Bundle results) {
                isListening = false;
                ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null) processSpeechResults(matches, false);
                if (!isRecording) startListening();
            }
            @Override public void onPartialResults(Bundle partialResults) {
                if (isRecording) return;
                ArrayList<String> partial = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (partial != null) processSpeechResults(partial, true);
            }
            @Override public void onEvent(int eventType, Bundle params) {}
        });
    }

    private void startListening() {
        if (!isListening && speechRecognizer != null && !isRecording) {
            try {
                speechRecognizer.startListening(speechRecognizerIntent);
            } catch (Exception e) {
                initializeSpeechRecognizer();
                mainHandler.postDelayed(() -> startListening(), 2000);
            }
        }
    }

    private void stopListening() {
        if (speechRecognizer != null) {
            speechRecognizer.stopListening();
            speechRecognizer.cancel();
            isListening = false;
        }
    }

    private void processSpeechResults(ArrayList<String> matches, boolean partialOnly) {
        voiceAI.updateConfig(com.example.woshield.voice.VoiceProtectionConfig.fromPreferences(this));
        long now = System.currentTimeMillis();
        for (String match : matches) {
            com.example.woshield.voice.VoicePredictionResult prediction =
                    voiceAI.analyzeTranscript(match, now, EmergencyHelper.isSosDispatching());
            Log.d(TAG, "Suraksha AI prediction: " + prediction.explanation);
            boolean confidentMatch = !partialOnly || prediction.confidence >= 0.85;
            if (prediction.detected && confidentMatch && !prediction.suppressedByManualSosPriority) {
                processThreatDetected(
                        prediction.threatCategory != null ? prediction.threatCategory : "EMERGENCY",
                        prediction.matchedPhrase != null ? prediction.matchedPhrase : "N/A");
                break;
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createNotificationChannel();
        if (!hasAudioPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Log.w(TAG, "RECORD_AUDIO permission missing; deferring SurakshaService foreground start.");
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            updateDefaultNotification();
            if (hasAudioPermission()) {
                if (speechRecognizer == null) {
                    initializeSpeechRecognizer();
                }
                startListening();
            }
        } catch (SecurityException se) {
            Log.w(TAG, "Foreground service permission missing for SurakshaService", se);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Suraksha Service Channel", NotificationManager.IMPORTANCE_LOW);
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void showRedZoneNotification() {
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("⚠️ WARNING: RED ZONE DETECTED")
                .setContentText("50m radius danger area. Protocols active.")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setColor(0xFFFF0000)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOngoing(true)
                .build();
        startForeground(1, notification);
    }

    private void showEmergencyContactAlertNotification(String title, String body) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setSmallIcon(R.drawable.ic_emergency_sos)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build();
        manager.notify(942, notification);
    }

    private void updateDefaultNotification() {
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("WoShield Voice Shield Active")
                .setContentText("Listening for threat & bullying words; syncing ESP32 & contacts.")
                .setSmallIcon(R.drawable.ic_shield_logo)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
        startForeground(1, notification);
    }

    @Nullable @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopListening();
        if (speechRecognizer != null) speechRecognizer.destroy();
        if (fusedLocationClient != null) fusedLocationClient.removeLocationUpdates(locationCallback);
        if (dangerZonesRegistration != null) {
            dangerZonesRegistration.remove();
            dangerZonesRegistration = null;
        }
        if (hardwareAlertsRegistration != null) {
            hardwareAlertsRegistration.remove();
            hardwareAlertsRegistration = null;
        }
        if (pairedHardwareAlertsRegistration != null) {
            pairedHardwareAlertsRegistration.remove();
            pairedHardwareAlertsRegistration = null;
        }
        if (hardwareEventsRegistration != null) {
            hardwareEventsRegistration.remove();
            hardwareEventsRegistration = null;
        }
        if (pairedHardwareEventsRegistration != null) {
            pairedHardwareEventsRegistration.remove();
            pairedHardwareEventsRegistration = null;
        }
        if (mediaRecorder != null) {
            mediaRecorder.release();
            mediaRecorder = null;
        }
        mainHandler.removeCallbacksAndMessages(null);
    }
}
