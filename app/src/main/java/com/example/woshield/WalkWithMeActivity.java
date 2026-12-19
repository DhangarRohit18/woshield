package com.example.woshield;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.example.woshield.core.ServiceLocator;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.LatLng;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public class WalkWithMeActivity extends AppCompatActivity implements OnMapReadyCallback {

    private static final long DEFAULT_SESSION_DURATION_MS = 60L * 60L * 1000L;

    private GoogleMap mMap;
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private CollectionReference liveLocationsRef;
    private PrivacyRepository privacyRepository;
    private String userId;
    private String activeSessionId;
    private long sessionExpiresAt;

    private Button btnStart, btnStop;
    private TextView tvStatus;
    private boolean isSharing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_walk_with_me);

        btnStart = findViewById(R.id.btnStartSharing);
        btnStop = findViewById(R.id.btnStopSharing);
        tvStatus = findViewById(R.id.tvStatus);

        userId = ServiceLocator.getInstance(this).getAuthService().getCurrentUid();
        if (userId == null || userId.trim().isEmpty()) {
            Toast.makeText(this, "Sign in required to share live location", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        liveLocationsRef = FirebaseFirestore.getInstance().collection("LiveLocations");
        privacyRepository = new PrivacyRepository();

        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager()
                .findFragmentById(R.id.walkMap);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        btnStart.setOnClickListener(v -> startLocationUpdates());
        btnStop.setOnClickListener(v -> stopLocationUpdates());

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                for (Location location : locationResult.getLocations()) {
                    updateFirebaseLocation(location);
                }
            }
        };
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            mMap.setMyLocationEnabled(true);
        }
    }

    private void startLocationUpdates() {
        if (userId == null) {
            Toast.makeText(this, "Sign in required before sharing", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
            return;
        }

        LocationRequest locationRequest = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000)
                .setMinUpdateIntervalMillis(2000)
                .build();

        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, getMainLooper());
        isSharing = true;
        sessionExpiresAt = System.currentTimeMillis() + DEFAULT_SESSION_DURATION_MS;
        btnStart.setVisibility(View.GONE);
        btnStop.setVisibility(View.VISIBLE);
        tvStatus.setText("Status: Active temporary sharing (Family Circle • 60 min limit)");
        Toast.makeText(this, "Live Location Sharing Started (1 hour max)", Toast.LENGTH_SHORT).show();

        privacyRepository.startSharingSession(
                "Walk With Me Live Session",
                DEFAULT_SESSION_DURATION_MS,
                new ArrayList<>(),
                new ArrayList<>(),
                new PrivacyRepository.PrivacyCallback<SharingSession>() {
                    @Override
                    public void onSuccess(SharingSession result) {
                        if (result != null) {
                            activeSessionId = result.getSessionId();
                        }
                    }

                    @Override
                    public void onError(String error) {
                        // Local location update continues while audit session retry runs on next toggle.
                    }
                }
        );

        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("text/plain");
        shareIntent.putExtra(Intent.EXTRA_TEXT, "I started a WoShield Walk With Me live session. Authorized Family Circle members can track my status in WoShield.");
        startActivity(Intent.createChooser(shareIntent, "Notify Trusted Contact"));
    }

    private void stopLocationUpdates() {
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
        if (liveLocationsRef != null && userId != null) {
            liveLocationsRef.document(userId).delete();
        }
        if (privacyRepository != null) {
            if (activeSessionId != null) {
                privacyRepository.revokeSharingSession(activeSessionId, new PrivacyRepository.PrivacyCallback<Void>() {
                    @Override
                    public void onSuccess(Void result) {}

                    @Override
                    public void onError(String error) {}
                });
                activeSessionId = null;
            } else {
                privacyRepository.logPrivacyEvent(
                        PrivacyActivityLog.TYPE_SHARING_REVOKED,
                        "Walk With Me Stopped",
                        "User manually ended live Walk With Me location sharing.",
                        PrivacyActivityLog.SEVERITY_INFO
                );
            }
        }
        isSharing = false;
        btnStart.setVisibility(View.VISIBLE);
        btnStop.setVisibility(View.GONE);
        tvStatus.setText("Status: Inactive (No location shared)");
        Toast.makeText(this, "Location Sharing Stopped", Toast.LENGTH_SHORT).show();
    }

    private void updateFirebaseLocation(Location location) {
        if (userId != null && location != null && isSharing) {
            if (sessionExpiresAt > 0 && System.currentTimeMillis() > sessionExpiresAt) {
                stopLocationUpdates();
                return;
            }
            Map<String, Object> payload = new HashMap<>();
            payload.put("latitude", location.getLatitude());
            payload.put("longitude", location.getLongitude());
            payload.put("accuracyMeters", location.getAccuracy());
            payload.put("updatedAt", System.currentTimeMillis());
            payload.put("expiresAt", sessionExpiresAt);
            payload.put("sharingActive", true);
            liveLocationsRef.document(userId).set(payload);
            if (mMap != null) {
                LatLng latLng = new LatLng(location.getLatitude(), location.getLongitude());
                mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(latLng, 15f));
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isSharing) stopLocationUpdates();
    }
}
