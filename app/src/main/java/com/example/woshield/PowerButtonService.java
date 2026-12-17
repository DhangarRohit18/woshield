package com.example.woshield;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.util.Log;

import com.example.woshield.core.ServiceLocator;
import com.example.woshield.emergency.EmergencyDispatchService;

import java.util.concurrent.atomic.AtomicInteger;

public class PowerButtonService extends Service {
    private static final String TAG = "PowerButtonService";
    private static final int TRIPLE_TAP_INTERVAL = 1200;
    private final AtomicInteger tapCount = new AtomicInteger(0);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean receiverRegistered = false;

    private final BroadcastReceiver powerButtonReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                int count = tapCount.incrementAndGet();
                handler.removeCallbacksAndMessages(null);
                if (count >= 3) {
                    tapCount.set(0);
                    triggerPowerButtonSos(context.getApplicationContext());
                } else {
                    handler.postDelayed(() -> tapCount.set(0), TRIPLE_TAP_INTERVAL);
                }
            }
        }
    };

    private void triggerPowerButtonSos(Context appContext) {
        Log.i(TAG, "Power button triple tap detected — dispatching immediate SOS");
        ServiceLocator.getInstance(appContext).getEmergencyDispatcher().dispatchEmergency(
                EmergencyDispatchService.EmergencyRequest.quickSos(
                        "POWER_BUTTON_TRIPLE_TAP",
                        "Power button triple-tap emergency trigger"
                ),
                null
        );

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(appContext);
        if (prefs.getBoolean("video_evidence_consent", false)) {
            try {
                Intent recordIntent = new Intent(appContext, VideoRecordingService.class);
                appContext.startService(recordIntent);
            } catch (Exception e) {
                Log.w(TAG, "Optional video evidence capture not started: " + e.getMessage());
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            registerReceiver(powerButtonReceiver, new IntentFilter(Intent.ACTION_SCREEN_OFF));
            receiverRegistered = true;
        } catch (Exception e) {
            Log.e(TAG, "Failed registering power button receiver", e);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        if (receiverRegistered) {
            try {
                unregisterReceiver(powerButtonReceiver);
            } catch (Exception ignored) {
            }
            receiverRegistered = false;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
