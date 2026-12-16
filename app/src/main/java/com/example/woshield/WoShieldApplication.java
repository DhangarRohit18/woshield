package com.example.woshield;

import android.app.Application;
import com.google.android.gms.maps.MapsInitializer;
import com.google.android.gms.maps.OnMapsSdkInitializedCallback;

public class WoShieldApplication extends Application implements OnMapsSdkInitializedCallback {

    @Override
    public void onCreate() {
        super.onCreate();
        // Use Renderer.LEGACY with safe fallback to avoid Phenotype.API / broker exceptions
        try {
            MapsInitializer.initialize(getApplicationContext(), MapsInitializer.Renderer.LEGACY, this);
        } catch (Exception e) {
            try {
                MapsInitializer.initialize(getApplicationContext(), null, null);
            } catch (Exception ignored) {
            }
        }

        try {
            OfflineEmergencyManager.registerNetworkCallback(this);
            OfflineEmergencyManager.flushPendingQueue(this);
        } catch (Exception e) {
            android.util.Log.w("WoShieldApplication", "Failed initializing emergency auto-sync listener", e);
        }

        try {
            android.content.SharedPreferences prefs = android.preference.PreferenceManager.getDefaultSharedPreferences(this);
            if (prefs.getBoolean("offline_mesh_enabled", false)) {
                OfflineMeshSosManager.startMeshReceiver(this);
            }
        } catch (Exception e) {
            android.util.Log.w("WoShieldApplication", "Failed starting offline mesh receiver", e);
        }
    }

    @Override
    public void onMapsSdkInitialized(MapsInitializer.Renderer renderer) {
        if (renderer == null) {
            return;
        }
        switch (renderer) {
            case LATEST:
                android.util.Log.d("MapsDemo", "The latest version of the renderer is used.");
                break;
            case LEGACY:
                android.util.Log.d("MapsDemo", "The legacy version of the renderer is used.");
                break;
        }
    }
}
