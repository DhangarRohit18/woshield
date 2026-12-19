package com.example.woshield.notifications;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;

import com.example.woshield.FamilyDashboardActivity;
import com.example.woshield.HomePage;
import com.example.woshield.R;
import com.example.woshield.core.ServiceLocator;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/**
 * Handles Firebase Cloud Messaging token updates and high-priority safety alerts
 * (SOS, Family Circle alerts, Check-In escalations).
 */
public class WoShieldFirebaseMessagingService extends FirebaseMessagingService {

    private static final String TAG = "WoShieldFCM";
    private static final String CHANNEL_ID = "woshield_fcm_alerts";

    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);
        String uid = ServiceLocator.getInstance(this).getSessionManager().getActiveUid();
        if (uid == null || uid.trim().isEmpty()) {
            return;
        }
        java.util.Map<String, Object> tokenUpdate = new java.util.HashMap<>();
        tokenUpdate.put("fcmToken", token);
        FirebaseFirestore.getInstance().collection("Users")
                .document(uid)
                .set(tokenUpdate, SetOptions.merge())
                .addOnFailureListener(e -> Log.w(TAG, "Failed persisting FCM token: " + e.getMessage()));
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);
        Map<String, String> data = remoteMessage.getData();
        String type = data.get("type");
        String title = data.containsKey("title") ? data.get("title")
                : (remoteMessage.getNotification() != null && remoteMessage.getNotification().getTitle() != null
                ? remoteMessage.getNotification().getTitle()
                : "WoShield Safety Alert");
        String body = data.containsKey("body") ? data.get("body")
                : (remoteMessage.getNotification() != null && remoteMessage.getNotification().getBody() != null
                ? remoteMessage.getNotification().getBody()
                : "Open WoShield to review active safety updates.");

        Intent targetIntent = "FAMILY_SOS".equalsIgnoreCase(type) || "CIRCLE_INVITE".equalsIgnoreCase(type)
                ? new Intent(this, FamilyDashboardActivity.class)
                : new Intent(this, HomePage.class);
        targetIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        PendingIntent pi = PendingIntent.getActivity(
                this,
                (int) (System.currentTimeMillis() % Integer.MAX_VALUE),
                targetIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "WoShield Emergency Push Alerts", NotificationManager.IMPORTANCE_HIGH);
            manager.createNotificationChannel(channel);
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_shield_logo)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi);

        manager.notify((int) (System.currentTimeMillis() % 100000), builder.build());
    }
}
