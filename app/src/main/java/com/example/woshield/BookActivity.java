package com.example.woshield;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.example.woshield.community.CommunityReportRepository;
import com.example.woshield.core.ResultCallback;
import com.example.woshield.core.ServiceLocator;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;

/**
 * Community danger-zone submission screen backed by authenticated UID ownership,
 * duplicate detection, and reporter identity masking.
 */
public class BookActivity extends AppCompatActivity implements OnMapReadyCallback {
    EditText etEmail, etDescription, etFeedback;
    Button btnSubmit;
    TextView tvSelectedLocation;

    private GoogleMap mMap;
    private Marker selectedMarker;
    private double latitude = 0.0, longitude = 0.0;
    private CommunityReportRepository reportRepository;

    @SuppressLint("MissingInflatedId")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!SessionManager.isAuthenticated(this)) {
            Toast.makeText(this, "Sign in required to submit community danger reports.", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        setContentView(R.layout.feedback2);

        reportRepository = new CommunityReportRepository();

        etEmail = findViewById(R.id.et3);
        etDescription = findViewById(R.id.et4);
        etFeedback = findViewById(R.id.et6);
        tvSelectedLocation = findViewById(R.id.tvSelectedLocation);
        btnSubmit = findViewById(R.id.button2);

        if (etEmail != null) {
            etEmail.setText("Protected Community Alias (Identity Masked)");
            etEmail.setEnabled(false);
        }

        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager().findFragmentById(R.id.mapFragment);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        btnSubmit.setOnClickListener(v -> book());
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        LatLng defaultLocation = new LatLng(20.5937, 78.9629);
        mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(defaultLocation, 5));

        ServiceLocator.getInstance(this).getLocationManager().getBestAvailableLocation((loc, isStale, note) -> {
            if (loc != null && mMap != null && !isFinishing() && !isDestroyed()) {
                mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(
                        new LatLng(loc.getLatitude(), loc.getLongitude()), 14f));
            }
        });

        mMap.setOnMapClickListener(latLng -> {
            latitude = latLng.latitude;
            longitude = latLng.longitude;

            if (selectedMarker != null) {
                selectedMarker.remove();
            }
            selectedMarker = mMap.addMarker(new MarkerOptions().position(latLng).title("Selected Location"));
            tvSelectedLocation.setText("Latitude: " + latitude + ", Longitude: " + longitude);
        });
    }

    public void book() {
        String description = etDescription.getText().toString().trim();
        String feedback = etFeedback.getText().toString().trim();

        if (description.isEmpty() || feedback.isEmpty() || latitude == 0.0 || longitude == 0.0) {
            Toast.makeText(this, "Please fill all fields and tap the map location", Toast.LENGTH_SHORT).show();
            return;
        }

        btnSubmit.setEnabled(false);
        reportRepository.submitDangerZoneReport(description, feedback, latitude, longitude, null,
                new ResultCallback<String>() {
                    @Override
                    public void onSuccess(String reportId) {
                        btnSubmit.setEnabled(true);
                        etDescription.setText("");
                        etFeedback.setText("");
                        tvSelectedLocation.setText("Latitude: , Longitude: ");
                        latitude = 0.0;
                        longitude = 0.0;
                        Toast.makeText(BookActivity.this, "Report submitted for admin moderation", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        btnSubmit.setEnabled(true);
                        Toast.makeText(BookActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                    }
                });
    }
}
