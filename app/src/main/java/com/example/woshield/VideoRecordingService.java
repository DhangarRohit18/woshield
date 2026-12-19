package com.example.woshield;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.example.woshield.core.ServiceLocator;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageReference;

import java.io.File;

/**
 * Consented asynchronous evidence capture service with visible foreground indicator
 * and non-blocking handler lifecycle (never blocks the main thread).
 */
public class VideoRecordingService extends Service {

    private static final String TAG = "VideoRecordingService";
    private static final String CHANNEL_ID = "woshield_evidence_channel";
    private static final int NOTIFICATION_ID = 702;
    private static final long MAX_DURATION_MS = 10_000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private MediaRecorder mediaRecorder;
    private File evidenceFile;
    private boolean isRecording = false;
    private final Runnable stopRunnable = this::stopRecordingAndCleanup;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (!prefs.getBoolean("video_evidence_consent", false)) {
            Log.i(TAG, "Evidence capture aborted: explicit user consent not enabled.");
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "RECORD_AUDIO permission missing; stopping evidence capture.");
            stopSelf();
            return START_NOT_STICKY;
        }

        startForegroundWithIndicator();
        startAudioEvidenceCapture();
        return START_NOT_STICKY;
    }

    private void startForegroundWithIndicator() {
        createNotificationChannel();
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_shield_logo)
                .setContentTitle("WoShield Evidence Recording Active")
                .setContentText("Recording short safety evidence clip — tap to manage privacy.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void startAudioEvidenceCapture() {
        if (isRecording) {
            return;
        }
        try {
            File dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
            if (dir == null) {
                dir = getCacheDir();
            }
            evidenceFile = new File(dir, "woshield_evidence_" + System.currentTimeMillis() + ".m4a");

            mediaRecorder = new MediaRecorder();
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mediaRecorder.setOutputFile(evidenceFile.getAbsolutePath());
            mediaRecorder.prepare();
            mediaRecorder.start();
            isRecording = true;

            mainHandler.postDelayed(stopRunnable, MAX_DURATION_MS);
            Log.d(TAG, "Consented non-blocking evidence capture started.");
        } catch (Exception e) {
            Log.e(TAG, "Evidence capture failed: " + e.getMessage());
            releaseRecorder();
            stopSelf();
        }
    }

    private void stopRecordingAndCleanup() {
        if (isRecording && mediaRecorder != null) {
            try {
                mediaRecorder.stop();
            } catch (Exception e) {
                Log.w(TAG, "Error stopping recorder cleanly: " + e.getMessage());
            }
        }
        isRecording = false;
        releaseRecorder();
        uploadToAuthenticatedUserStorage();
    }

    private void uploadToAuthenticatedUserStorage() {
        String uid = ServiceLocator.getInstance(this).getSessionManager().getActiveUid();
        if (uid == null || uid.trim().isEmpty() || evidenceFile == null || !evidenceFile.exists()) {
            stopSelf();
            return;
        }
        StorageReference storageRef = FirebaseStorage.getInstance()
                .getReference("evidence")
                .child(uid)
                .child(evidenceFile.getName());

        storageRef.putFile(Uri.fromFile(evidenceFile))
                .addOnSuccessListener(taskSnapshot -> {
                    Log.d(TAG, "Evidence uploaded under scoped user path.");
                    stopSelf();
                })
                .addOnFailureListener(e -> {
                    Log.w(TAG, "Evidence upload failed: " + e.getMessage());
                    stopSelf();
                });
    }

    private void releaseRecorder() {
        if (mediaRecorder != null) {
            try {
                mediaRecorder.release();
            } catch (Exception ignored) {
            }
            mediaRecorder = null;
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "WoShield Evidence Indicator",
                    NotificationManager.IMPORTANCE_HIGH
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacks(stopRunnable);
        releaseRecorder();
        stopForeground(STOP_FOREGROUND_REMOVE);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
