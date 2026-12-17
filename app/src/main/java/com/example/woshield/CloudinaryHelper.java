package com.example.woshield;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.cloudinary.android.MediaManager;
import com.cloudinary.android.callback.ErrorInfo;
import com.cloudinary.android.callback.UploadCallback;
import com.example.woshield.core.ServiceLocator;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageReference;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * Evidence upload helper using unsigned presets via BuildConfig or authenticated Firebase Storage
 * under {@code evidence/{uid}/...}. Never embeds private API secrets in client code.
 */
public class CloudinaryHelper {

    private static final String TAG = "CloudinaryHelper";
    private static boolean isInitialized = false;
    private static Context appContext;

    public static void init(Context context) {
        if (context == null) return;
        appContext = context.getApplicationContext();
        if (isInitialized) return;

        String cloudName = BuildConfig.CLOUDINARY_CLOUD_NAME;
        if (cloudName != null && !cloudName.trim().isEmpty()) {
            try {
                Map<String, String> config = new HashMap<>();
                config.put("cloud_name", cloudName.trim());
                MediaManager.init(appContext, config);
                isInitialized = true;
            } catch (Exception e) {
                Log.w(TAG, "Cloudinary MediaManager init skipped: " + e.getMessage());
            }
        }
    }

    public interface UploadResponse {
        void onSuccess(String url);
        void onError(String error);
    }

    public static void uploadAudio(String filePath, UploadResponse response) {
        if (filePath == null || filePath.trim().isEmpty()) {
            if (response != null) response.onError("Audio file path missing");
            return;
        }
        File file = new File(filePath);
        if (!file.exists()) {
            if (response != null) response.onError("Audio file does not exist");
            return;
        }

        String uploadPreset = BuildConfig.CLOUDINARY_UPLOAD_PRESET;
        if (isInitialized && uploadPreset != null && !uploadPreset.trim().isEmpty()) {
            MediaManager.get().upload(filePath)
                    .unsigned(uploadPreset.trim())
                    .option("resource_type", "video")
                    .callback(new UploadCallback() {
                        @Override public void onStart(String requestId) {}
                        @Override public void onProgress(String requestId, long bytes, long totalBytes) {}
                        @Override public void onReschedule(String requestId, ErrorInfo error) {}

                        @Override
                        public void onSuccess(String requestId, Map resultData) {
                            Object secureUrl = resultData != null ? resultData.get("secure_url") : null;
                            if (secureUrl instanceof String) {
                                if (response != null) response.onSuccess((String) secureUrl);
                            } else if (response != null) {
                                response.onError("Missing secure_url from Cloudinary response");
                            }
                        }

                        @Override
                        public void onError(String requestId, ErrorInfo error) {
                            Log.w(TAG, "Cloudinary unsigned upload failed, falling back to Firebase Storage");
                            uploadToFirebaseStorage(file, response);
                        }
                    }).dispatch();
            return;
        }

        uploadToFirebaseStorage(file, response);
    }

    private static void uploadToFirebaseStorage(File file, UploadResponse response) {
        if (appContext == null) {
            if (response != null) response.onError("Upload context uninitialized");
            return;
        }
        String uid = ServiceLocator.getInstance(appContext).getSessionManager().getActiveUid();
        if (uid == null || uid.trim().isEmpty()) {
            if (response != null) response.onError("Authentication required for evidence upload");
            return;
        }
        StorageReference ref = FirebaseStorage.getInstance()
                .getReference("evidence")
                .child(uid)
                .child(file.getName());

        ref.putFile(Uri.fromFile(file))
                .continueWithTask(task -> {
                    if (!task.isSuccessful() && task.getException() != null) {
                        throw task.getException();
                    }
                    return ref.getDownloadUrl();
                })
                .addOnSuccessListener(uri -> {
                    if (response != null) response.onSuccess(uri.toString());
                })
                .addOnFailureListener(e -> {
                    if (response != null) response.onError(e.getMessage());
                });
    }
}
