package com.example.woshield;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.Circle;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class Nearby_Safe extends AppCompatActivity implements OnMapReadyCallback {

    private static final String TAG = "Nearby_Safe";
    private static final int LOCATION_PERMISSION_REQUEST_CODE = 1001;

    private GoogleMap googleMap;
    private FusedLocationProviderClient fusedLocationClient;
    private LatLng currentUserLocation;

    private RecyclerView rvNearbyPlaces;
    private NearbySafePlaceAdapter adapter;
    private final List<NearbySafePlace> safePlacesList = new ArrayList<>();
    private final Map<String, Marker> placeMarkerMap = new HashMap<>();

    private ProgressBar progressBar;
    private TextView tvHeaderSubtitle;
    private TextView tvPlaceCountBadge;
    private BottomSheetBehavior<MaterialCardView> bottomSheetBehavior;

    // Offline Semantic Search Views
    private EditText etSemanticSearch;
    private ImageView btnTriggerSearch;
    private ImageView btnClearSearch;
    private TextView chipAll, chipHospital, chipPolice, chipPharmacy, chipTransit, chipSeedNearby;

    private DatabaseReference dangerZonesRef;
    private final List<Circle> dangerCircles = new ArrayList<>();
    private final List<Marker> dangerMarkers = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nearby_safe);

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        initViews();

        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager().findFragmentById(R.id.map);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }
    }

    private void initViews() {
        findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        tvHeaderSubtitle = findViewById(R.id.tv_header_subtitle);
        tvPlaceCountBadge = findViewById(R.id.tv_place_count_badge);
        progressBar = findViewById(R.id.progress_loading_places);

        rvNearbyPlaces = findViewById(R.id.rv_nearby_places);
        rvNearbyPlaces.setLayoutManager(new LinearLayoutManager(this));

        adapter = new NearbySafePlaceAdapter(safePlacesList, new NearbySafePlaceAdapter.OnSafePlaceClickListener() {
            @Override
            public void onPlaceClicked(NearbySafePlace place) {
                focusPlaceOnMap(place);
                showNavigateOptionDialog(place);
            }

            @Override
            public void onNavigateClicked(NearbySafePlace place) {
                focusPlaceOnMap(place);
                launchGoogleMapsNavigation(place);
            }

            @Override
            public void onCallClicked(NearbySafePlace place) {
                callHelpline(place.getPhone());
            }
        });
        rvNearbyPlaces.setAdapter(adapter);

        MaterialCardView bottomSheet = findViewById(R.id.bottom_sheet_places);
        if (bottomSheet != null) {
            bottomSheetBehavior = BottomSheetBehavior.from(bottomSheet);
            bottomSheetBehavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
        }

        com.google.android.material.bottomnavigation.BottomNavigationView bottomNav = findViewById(R.id.bottom_navigation);
        if (bottomNav != null) {
            com.example.woshield.ui.components.BottomNavController.bind(this, bottomNav, R.id.nav_community);
        }

        findViewById(R.id.btn_locate_me).setOnClickListener(v -> {
            if (currentUserLocation != null && googleMap != null) {
                googleMap.animateCamera(CameraUpdateFactory.newLatLngZoom(currentUserLocation, 15f));
                Toast.makeText(this, "Centered on your location", Toast.LENGTH_SHORT).show();
            } else {
                requestUserLocation();
            }
        });

        // Initialize Offline Semantic Search
        etSemanticSearch = findViewById(R.id.et_semantic_search);
        btnTriggerSearch = findViewById(R.id.btn_trigger_search);
        btnClearSearch = findViewById(R.id.btn_clear_search);

        chipAll = findViewById(R.id.chip_all);
        chipHospital = findViewById(R.id.chip_hospital);
        chipPolice = findViewById(R.id.chip_police);
        chipPharmacy = findViewById(R.id.chip_pharmacy);
        chipTransit = findViewById(R.id.chip_transit);
        chipSeedNearby = findViewById(R.id.chip_seed_nearby);

        if (btnTriggerSearch != null) {
            btnTriggerSearch.setOnClickListener(v -> {
                String q = etSemanticSearch != null ? etSemanticSearch.getText().toString().trim() : "";
                performOfflineSemanticSearch(q);
            });
        }

        if (btnClearSearch != null) {
            btnClearSearch.setOnClickListener(v -> {
                if (etSemanticSearch != null) {
                    etSemanticSearch.setText("");
                }
                btnClearSearch.setVisibility(View.GONE);
                if (currentUserLocation != null) {
                    seedSafePlacesAroundLocation(currentUserLocation);
                } else {
                    performOfflineSemanticSearch("");
                }
            });
        }

        if (etSemanticSearch != null) {
            etSemanticSearch.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                    performOfflineSemanticSearch(etSemanticSearch.getText().toString().trim());
                    return true;
                }
                return false;
            });

            etSemanticSearch.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    if (btnClearSearch != null) {
                        btnClearSearch.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                    }
                }

                @Override
                public void afterTextChanged(android.text.Editable s) {}
            });
        }

        // Chip Clicks
        if (chipAll != null) chipAll.setOnClickListener(v -> {
            if (etSemanticSearch != null) etSemanticSearch.setText("");
            performOfflineSemanticSearch("");
        });
        if (chipHospital != null) chipHospital.setOnClickListener(v -> {
            if (etSemanticSearch != null) etSemanticSearch.setText("hospital");
            performOfflineSemanticSearch("hospital");
        });
        if (chipPolice != null) chipPolice.setOnClickListener(v -> {
            if (etSemanticSearch != null) etSemanticSearch.setText("police station");
            performOfflineSemanticSearch("police station");
        });
        if (chipPharmacy != null) chipPharmacy.setOnClickListener(v -> {
            if (etSemanticSearch != null) etSemanticSearch.setText("pharmacy");
            performOfflineSemanticSearch("pharmacy");
        });
        if (chipTransit != null) chipTransit.setOnClickListener(v -> {
            if (etSemanticSearch != null) etSemanticSearch.setText("transit metro bus");
            performOfflineSemanticSearch("transit metro bus");
        });
        if (chipSeedNearby != null) {
            chipSeedNearby.setVisibility(BuildConfig.DEBUG ? View.VISIBLE : View.GONE);
            if (BuildConfig.DEBUG) {
                chipSeedNearby.setOnClickListener(v -> {
                    Toast.makeText(this, "Seeding debug sample places...", Toast.LENGTH_SHORT).show();
                    NearbySeedHelper.seedAroundCurrentLocation(this, fusedLocationClient, true,
                            (success, centerLat, centerLon, safeCount, dangerCount) -> {
                                if (success) {
                                    onLocationResolved(new LatLng(centerLat, centerLon));
                                    loadFirebaseDangerOverlays();
                                }
                            });
                });
            }
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap map) {
        googleMap = map;
        googleMap.getUiSettings().setZoomControlsEnabled(false);
        googleMap.getUiSettings().setCompassEnabled(true);
        googleMap.getUiSettings().setMyLocationButtonEnabled(false);

        googleMap.setOnMarkerClickListener(marker -> {
            Object tag = marker.getTag();
            if (tag instanceof NearbySafePlace) {
                NearbySafePlace place = (NearbySafePlace) tag;
                marker.showInfoWindow();
                showNavigateOptionDialog(place);
                // Also highlight in adapter
                int index = safePlacesList.indexOf(place);
                if (index != -1) {
                    adapter.setSelectedPosition(index);
                    rvNearbyPlaces.smoothScrollToPosition(index);
                }
                return true;
            }
            return false;
        });

        checkLocationPermissionAndFetch();
        dangerZonesRef = FirebaseDatabase.getInstance().getReference(NearbySeedHelper.NODE_DANGER_ZONES);
        loadFirebaseDangerOverlays();
    }

    private void loadFirebaseDangerOverlays() {
        if (dangerZonesRef == null || googleMap == null) return;
        dangerZonesRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (googleMap == null) return;
                for (Circle c : dangerCircles) c.remove();
                dangerCircles.clear();
                for (Marker m : dangerMarkers) m.remove();
                dangerMarkers.clear();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    Double lat = ds.child("latitude").getValue(Double.class);
                    Double lng = ds.child("longitude").getValue(Double.class);
                    String status = ds.child("status").getValue(String.class);
                    if (lat == null || lng == null || "rejected".equalsIgnoreCase(status)) continue;
                    String desc = ds.child("description").getValue(String.class);
                    LatLng pos = new LatLng(lat, lng);
                    boolean isPending = "pending".equalsIgnoreCase(status);
                    dangerCircles.add(googleMap.addCircle(new CircleOptions()
                            .center(pos)
                            .radius(100)
                            .strokeWidth(2f)
                            .strokeColor(isPending ? 0xFFF57C00 : 0xFFD32F2F)
                            .fillColor(isPending ? 0x22F57C00 : 0x33E53935)));
                    Marker m = googleMap.addMarker(new MarkerOptions()
                            .position(pos)
                            .title(desc != null ? desc : "Reported Danger Zone")
                            .snippet(isPending ? "Danger Zone (Pending Review)" : "Danger Zone")
                            .icon(BitmapDescriptorFactory.defaultMarker(
                                    isPending ? BitmapDescriptorFactory.HUE_ORANGE : BitmapDescriptorFactory.HUE_RED)));
                    if (m != null) dangerMarkers.add(m);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void checkLocationPermissionAndFetch() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    LOCATION_PERMISSION_REQUEST_CODE
            );
            showGpsUnavailableState();
            return;
        }

        enableMapLocationLayer();
        requestUserLocation();
    }

    private void enableMapLocationLayer() {
        if (googleMap != null && ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try {
                googleMap.setMyLocationEnabled(true);
            } catch (SecurityException ignored) {
            }
        }
    }

    private void showGpsUnavailableState() {
        if (progressBar != null) progressBar.setVisibility(View.GONE);
        if (tvHeaderSubtitle != null) {
            tvHeaderSubtitle.setText("GPS unavailable or permission denied — search a city/locality below");
        }
        if (tvPlaceCountBadge != null) {
            tvPlaceCountBadge.setText(safePlacesList.size() + " Places");
        }
    }

    private void requestUserLocation() {
        if (progressBar != null) progressBar.setVisibility(View.VISIBLE);

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            showGpsUnavailableState();
            return;
        }

        EmergencyLocationHelper.fetchBestLocation(this, fusedLocationClient, location -> {
            if (location != null && com.example.woshield.core.UnifiedLocationManager.isValidLatLng(
                    location.getLatitude(), location.getLongitude())) {
                onLocationResolved(new LatLng(location.getLatitude(), location.getLongitude()));
            } else {
                showGpsUnavailableState();
            }
        });
    }

    private void onLocationResolved(LatLng location) {
        if (progressBar != null) progressBar.setVisibility(View.GONE);
        currentUserLocation = location;
        seedSafePlacesAroundLocation(currentUserLocation);
    }

    /**
     * Executes the 4-stage Regex + Cosine Similarity + Distance offline search pipeline.
     */
    private void performOfflineSemanticSearch(String query) {
        if (TextUtils.isEmpty(query) && currentUserLocation == null) {
            showGpsUnavailableState();
            return;
        }
        if (TextUtils.isEmpty(query)) {
            seedSafePlacesAroundLocation(currentUserLocation);
            return;
        }

        if (progressBar != null) progressBar.setVisibility(View.VISIBLE);

        double uLat = currentUserLocation != null ? currentUserLocation.latitude : 0.0;
        double uLng = currentUserLocation != null ? currentUserLocation.longitude : 0.0;

        // Run Offline Semantic Search Engine (Regex + Cosine Sim + Structured Filter + Distance)
        List<OfflineSemanticSearchEngine.SearchResult> searchResults =
                OfflineSemanticSearchEngine.executeSearch(this, query, uLat, uLng, 10);

        safePlacesList.clear();

        for (OfflineSemanticSearchEngine.SearchResult sr : searchResults) {
            NightOwlRecord r = sr.record;
            if (r == null) continue;

            String catTag = r.category != null ? r.category.toUpperCase(Locale.ROOT) : "SAFE HAVEN";
            String phone = "112";
            if ("HOSPITAL".equalsIgnoreCase(catTag)) phone = "108";
            else if ("PUBLIC_FACILITY".equalsIgnoreCase(catTag) || (r.serviceSubtype != null && r.serviceSubtype.contains("police"))) {
                catTag = "POLICE";
                phone = "100";
            } else if ("TRANSPORT".equalsIgnoreCase(catTag)) {
                catTag = "TRANSIT";
                phone = "182";
            } else if ("PHARMACY".equalsIgnoreCase(catTag)) {
                phone = "104";
            }

            String verificationLabel = r.getVerificationStatusLabel();
            String notes = (r.hoursNote != null ? r.hoursNote : "") +
                    " • [" + verificationLabel + "]" +
                    (r.coordinatePrecision != null && !r.coordinatePrecision.isEmpty() ? " • " + r.coordinatePrecision : "") +
                    " • Sim: " + Math.round(sr.cosineSimilarity * 100) + "%";

            NearbySafePlace nsp = createSafePlace(
                    r.recordId,
                    r.name,
                    catTag,
                    r.areaOrLocation + ", " + r.city,
                    r.latitude,
                    r.longitude,
                    uLat,
                    uLng,
                    phone,
                    verificationLabel,
                    notes
            );
            nsp.setSourceUrl(r.sourceUrl);
            nsp.setVerificationStatus(r.verificationStatus);
            nsp.setLastVerifiedAt(r.lastVerifiedAt);
            nsp.setOperatingHours(r.hoursNote);
            nsp.setExpiresAt(r.expiresAt);
            safePlacesList.add(nsp);
        }

        if (progressBar != null) progressBar.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();

        if (tvHeaderSubtitle != null) {
            tvHeaderSubtitle.setText("Found " + safePlacesList.size() + " matches for \"" + query + "\" (Offline AI)");
        }
        if (tvPlaceCountBadge != null) {
            tvPlaceCountBadge.setText(safePlacesList.size() + " Matches");
        }

        plotPlacesOnMap();

        if (safePlacesList.isEmpty()) {
            Toast.makeText(this, "No records matched query: " + query, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Dynamically generates safe places near user from the 100 verified CSV seed records.
     */
    private void seedSafePlacesAroundLocation(LatLng userLoc) {
        if (userLoc == null) return;
        currentUserLocation = userLoc;

        safePlacesList.clear();
        double uLat = userLoc.latitude;
        double uLng = userLoc.longitude;

        // Query real records from NightOwlCsvRepository
        NightOwlCsvRepository repo = NightOwlCsvRepository.getInstance(this);
        List<NightOwlRecord> waypoints = repo.findBestSafeWaypoints(uLat, uLng);

        if (waypoints != null && !waypoints.isEmpty()) {
            for (NightOwlRecord r : waypoints) {
                String catTag = r.category != null ? r.category.toUpperCase(Locale.ROOT) : "SAFE HAVEN";
                String phone = "112";
                if ("HOSPITAL".equalsIgnoreCase(catTag)) phone = "108";
                else if ("PUBLIC_FACILITY".equalsIgnoreCase(catTag) || (r.serviceSubtype != null && r.serviceSubtype.contains("police"))) {
                    catTag = "POLICE";
                    phone = "100";
                } else if ("TRANSPORT".equalsIgnoreCase(catTag)) {
                    catTag = "TRANSIT";
                    phone = "182";
                } else if ("PHARMACY".equalsIgnoreCase(catTag)) {
                    phone = "104";
                }

                String verificationLabel = r.getVerificationStatusLabel();
                String notes = (r.hoursNote != null ? r.hoursNote : "") +
                        " • [" + verificationLabel + "]";

                NearbySafePlace nsp = createSafePlace(
                        r.recordId,
                        r.name,
                        catTag,
                        r.areaOrLocation + ", " + r.city,
                        r.latitude,
                        r.longitude,
                        uLat,
                        uLng,
                        phone,
                        verificationLabel,
                        notes
                );
                nsp.setSourceUrl(r.sourceUrl);
                nsp.setVerificationStatus(r.verificationStatus);
                nsp.setLastVerifiedAt(r.lastVerifiedAt);
                nsp.setOperatingHours(r.hoursNote);
                nsp.setExpiresAt(r.expiresAt);
                safePlacesList.add(nsp);
            }
        }

        // Sort by real-time distance (nearest safe place first)
        Collections.sort(safePlacesList, (a, b) -> Float.compare(a.getDistanceMeters(), b.getDistanceMeters()));

        adapter.notifyDataSetChanged();

        if (tvHeaderSubtitle != null) {
            tvHeaderSubtitle.setText(safePlacesList.size() + " safe havens near your location");
        }
        if (tvPlaceCountBadge != null) {
            tvPlaceCountBadge.setText(safePlacesList.size() + " Safe Places");
        }

        plotPlacesOnMap();
    }

    private NearbySafePlace createSafePlace(String id, String name, String category, String address,
                                            double lat, double lng, double userLat, double userLng,
                                            String phone, String status, String notes) {
        float[] distResults = new float[2];
        Location.distanceBetween(userLat, userLng, lat, lng, distResults);
        float meters = distResults[0];
        float bearing = distResults.length > 1 ? distResults[1] : 0f;
        float normalizedBearing = (bearing % 360 + 360) % 360;

        String directionHeading;
        if (normalizedBearing >= 337.5 || normalizedBearing < 22.5) {
            directionHeading = "North ⬆";
        } else if (normalizedBearing < 67.5) {
            directionHeading = "North-East ↗";
        } else if (normalizedBearing < 112.5) {
            directionHeading = "East ➔";
        } else if (normalizedBearing < 157.5) {
            directionHeading = "South-East ↘";
        } else if (normalizedBearing < 202.5) {
            directionHeading = "South ⬇";
        } else if (normalizedBearing < 247.5) {
            directionHeading = "South-West ↙";
        } else if (normalizedBearing < 292.5) {
            directionHeading = "West ⬅";
        } else {
            directionHeading = "North-West ↖";
        }

        int walkMins = (int) Math.max(1, Math.round(meters / 75.0));
        String formattedDist;
        if (meters < 1000) {
            formattedDist = Math.round(meters) + " m (" + walkMins + " min walk)";
        } else {
            formattedDist = String.format(Locale.ENGLISH, "%.1f km (%d min walk)", meters / 1000f, walkMins);
        }

        NearbySafePlace place = new NearbySafePlace(id, name, category, address, lat, lng, meters, formattedDist, phone, status, notes);
        place.setDirectionHeading(directionHeading);
        place.setBearingDegrees(normalizedBearing);
        place.setDirectionDetails("🧭 " + directionHeading + " • " + formattedDist);
        return place;
    }

    private void plotPlacesOnMap() {
        if (googleMap == null || currentUserLocation == null) return;

        googleMap.clear();
        placeMarkerMap.clear();

        // Marker for user's current location
        googleMap.addMarker(new MarkerOptions()
                .position(currentUserLocation)
                .title("Your Current Location")
                .snippet("You are here")
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)));

        LatLngBounds.Builder boundsBuilder = new LatLngBounds.Builder();
        boundsBuilder.include(currentUserLocation);

        for (NearbySafePlace place : safePlacesList) {
            LatLng pos = new LatLng(place.getLatitude(), place.getLongitude());
            boundsBuilder.include(pos);

            float markerColor = BitmapDescriptorFactory.HUE_VIOLET;
            if ("POLICE".equalsIgnoreCase(place.getCategory())) {
                markerColor = BitmapDescriptorFactory.HUE_BLUE;
            } else if ("HOSPITAL".equalsIgnoreCase(place.getCategory())) {
                markerColor = BitmapDescriptorFactory.HUE_RED;
            } else if ("TRANSIT".equalsIgnoreCase(place.getCategory())) {
                markerColor = BitmapDescriptorFactory.HUE_CYAN;
            } else if ("SAFE HAVEN".equalsIgnoreCase(place.getCategory())) {
                markerColor = BitmapDescriptorFactory.HUE_GREEN;
            } else if ("COMMUNITY HELP".equalsIgnoreCase(place.getCategory())) {
                markerColor = BitmapDescriptorFactory.HUE_MAGENTA;
            }

            Marker marker = googleMap.addMarker(new MarkerOptions()
                    .position(pos)
                    .title(place.getName())
                    .snippet(place.getDistanceFormatted() + " • " + place.getAddress())
                    .icon(BitmapDescriptorFactory.defaultMarker(markerColor)));

            if (marker != null) {
                marker.setTag(place);
                placeMarkerMap.put(place.getId(), marker);
            }
        }

        try {
            LatLngBounds bounds = boundsBuilder.build();
            googleMap.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 180));
        } catch (Exception e) {
            googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(currentUserLocation, 14.5f));
        }
        loadFirebaseDangerOverlays();
    }

    private void focusPlaceOnMap(NearbySafePlace place) {
        if (googleMap == null || place == null) return;
        LatLng pos = new LatLng(place.getLatitude(), place.getLongitude());
        googleMap.animateCamera(CameraUpdateFactory.newLatLngZoom(pos, 16f));

        Marker marker = placeMarkerMap.get(place.getId());
        if (marker != null) {
            marker.showInfoWindow();
        }
    }

    /**
     * Shows the Navigate option dialog when a safe place is clicked.
     */
    private void showNavigateOptionDialog(NearbySafePlace place) {
        if (place == null || isFinishing() || isDestroyed()) return;

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_safe_place_navigate, null);
        builder.setView(dialogView);

        AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        TextView tvCategory = dialogView.findViewById(R.id.dialog_tv_category);
        TextView tvDistance = dialogView.findViewById(R.id.dialog_tv_distance);
        TextView tvName = dialogView.findViewById(R.id.dialog_tv_name);
        TextView tvAddress = dialogView.findViewById(R.id.dialog_tv_address);
        TextView tvStatus = dialogView.findViewById(R.id.dialog_tv_status);
        MaterialButton btnNavigate = dialogView.findViewById(R.id.dialog_btn_navigate);
        MaterialButton btnCall = dialogView.findViewById(R.id.dialog_btn_call);
        MaterialButton btnClose = dialogView.findViewById(R.id.dialog_btn_close);

        tvCategory.setText(place.getCategory() != null ? place.getCategory().toUpperCase() : "SAFE HAVEN");
        tvDistance.setText(place.getDistanceFormatted());
        tvName.setText(place.getName());
        tvAddress.setText(place.getAddress());
        tvStatus.setText(place.getStatus());

        // Navigate button action -> Redirects to Google Maps with direction route
        btnNavigate.setOnClickListener(v -> {
            dialog.dismiss();
            launchGoogleMapsNavigation(place);
        });

        // Call helpline action
        if (place.getPhone() != null && !place.getPhone().isEmpty()) {
            btnCall.setVisibility(View.VISIBLE);
            btnCall.setText("Call (" + place.getPhone() + ")");
            btnCall.setOnClickListener(v -> {
                dialog.dismiss();
                callHelpline(place.getPhone());
            });
        } else {
            btnCall.setVisibility(View.GONE);
        }

        btnClose.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }

    /**
     * Redirects to Google Maps app or browser showing the direction route
     * from user's current location to the safe place destination.
     */
    private void launchGoogleMapsNavigation(NearbySafePlace place) {
        if (place == null) return;

        Toast.makeText(this, "Opening direction route to " + place.getName(), Toast.LENGTH_SHORT).show();

        // Standard Google Maps Direction URL with origin (current location) and destination
        String uriString;
        if (currentUserLocation != null) {
            uriString = String.format(Locale.ENGLISH,
                    "https://www.google.com/maps/dir/?api=1&origin=%f,%f&destination=%f,%f&travelmode=walking",
                    currentUserLocation.latitude, currentUserLocation.longitude,
                    place.getLatitude(), place.getLongitude());
        } else {
            uriString = String.format(Locale.ENGLISH,
                    "https://www.google.com/maps/dir/?api=1&destination=%f,%f&travelmode=walking",
                    place.getLatitude(), place.getLongitude());
        }

        Uri gmmIntentUri = Uri.parse(uriString);
        Intent mapIntent = new Intent(Intent.ACTION_VIEW, gmmIntentUri);
        mapIntent.setPackage("com.google.android.apps.maps");

        try {
            startActivity(mapIntent);
        } catch (ActivityNotFoundException e) {
            // Fallback: If Google Maps app is not installed, open through browser or any map handler
            Intent fallbackIntent = new Intent(Intent.ACTION_VIEW, gmmIntentUri);
            try {
                startActivity(fallbackIntent);
            } catch (Exception ex) {
                Toast.makeText(this, "Could not open map: " + ex.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void callHelpline(String phone) {
        if (phone == null || phone.isEmpty()) return;
        try {
            Intent intent = new Intent(Intent.ACTION_DIAL);
            intent.setData(Uri.parse("tel:" + phone.trim()));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Could not initiate call: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                enableMapLocationLayer();
                requestUserLocation();
            } else {
                Toast.makeText(this, "Location permission denied. Search a city or locality to browse offline records.", Toast.LENGTH_LONG).show();
                showGpsUnavailableState();
            }
        }
    }
}
