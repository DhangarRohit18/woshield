package com.example.woshield;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.FragmentActivity;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.Circle;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.JointType;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;
import com.google.android.gms.maps.model.RoundCap;
import com.google.android.material.card.MaterialCardView;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class MapsActivity extends FragmentActivity implements OnMapReadyCallback {

    private static final String TAG = "MapsActivity";
    private static final int LOCATION_REQUEST_CODE = 1;

    // Intent extras
    public static final String EXTRA_ROUTINE = "extra_routine";
    public static final String EXTRA_SHOW_ALL_ROUTINES = "extra_show_all_routines";

    // Fallback anchor coordinates (Zero Mile / Sitabuldi: 21.1458°N, 79.0882°E)
    private static final double USER_LAT = 21.14580;
    private static final double USER_LON = 79.08820;

    private GoogleMap mMap;
    private FusedLocationProviderClient fusedLocationClient;
    private LatLng userLocation;
    private boolean cameraCenteredOnUser = false;

    private DatabaseReference dangerZoneRef;
    private DatabaseReference globalSafePlacesRef;
    private ValueEventListener dangerZonesListener;
    private ValueEventListener globalSafePlacesListener;

    private final List<LatLng> dangerZones = new ArrayList<>();
    private final List<Circle> dangerZoneCircles = new ArrayList<>();
    private final List<Marker> dangerZoneMarkers = new ArrayList<>();
    private final List<Circle> globalSafeCircles = new ArrayList<>();
    private final List<Marker> globalSafeMarkers = new ArrayList<>();
    private final List<SafePlace> safePlacesList = new ArrayList<>();
    private final List<Routine> allRoutinesList = new ArrayList<>();
    private final List<Polyline> routePolylines = new ArrayList<>();
    private final List<Marker> routineMarkers = new ArrayList<>();

    private Routine activeRoutine;
    private boolean showAllRoutines;
    private LatLngBounds calculatedRouteBounds;

    // UI elements
    private TextView tvMapTitle, tvMapSubtitle;
    private TextView tvRoutineCategory, tvRoutineTime, tvRoutineStart, tvRoutineDest, tvSafeStopsCount;
    private MaterialCardView cardRoutineRouteInfo;
    private View btnCheckDangerZone, btnStartCheckIn, btnSeedNearbyData;
    private ImageView btnMapBack, btnFitRoute, btnToggleOfflineMap;
    private OfflineNightMapView offlineMapView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_maps);

        activeRoutine = (Routine) getIntent().getSerializableExtra(EXTRA_ROUTINE);
        showAllRoutines = getIntent().getBooleanExtra(EXTRA_SHOW_ALL_ROUTINES, false);

        initViews();
        setupViewContent();

        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager().findFragmentById(R.id.map);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        FirebaseDatabase db = FirebaseDatabase.getInstance();
        dangerZoneRef = db.getReference(NearbySeedHelper.NODE_DANGER_ZONES);
        globalSafePlacesRef = db.getReference(NearbySeedHelper.NODE_SAFE_PLACES);

        // Automatically switch to Offline Vector Map if mobile network is OFF
        if (!NightAiPlanService.isNetworkAvailable(this)) {
            toggleOfflineMap();
        }
    }

    private void initViews() {
        tvMapTitle = findViewById(R.id.tv_map_title);
        tvMapSubtitle = findViewById(R.id.tv_map_subtitle);
        tvRoutineCategory = findViewById(R.id.tv_map_routine_category);
        tvRoutineTime = findViewById(R.id.tv_map_routine_time);
        tvRoutineStart = findViewById(R.id.tv_map_routine_start);
        tvRoutineDest = findViewById(R.id.tv_map_routine_destination);
        tvSafeStopsCount = findViewById(R.id.tv_map_safe_stops_count);
        cardRoutineRouteInfo = findViewById(R.id.card_routine_route_info);

        btnCheckDangerZone = findViewById(R.id.btn_check_danger_zone);
        btnStartCheckIn = findViewById(R.id.btn_start_journey_checkin);
        btnSeedNearbyData = findViewById(R.id.btn_seed_nearby_data);
        btnMapBack = findViewById(R.id.btn_map_back);
        btnFitRoute = findViewById(R.id.btn_fit_route);
        btnToggleOfflineMap = findViewById(R.id.btn_toggle_offline_map);
        offlineMapView = findViewById(R.id.offline_map_view);

        if (btnMapBack != null) {
            btnMapBack.setOnClickListener(v -> finish());
        }
        if (btnFitRoute != null) {
            btnFitRoute.setOnClickListener(v -> fitRouteOnMap());
        }
        if (btnToggleOfflineMap != null) {
            btnToggleOfflineMap.setOnClickListener(v -> toggleOfflineMap());
        }
        if (btnCheckDangerZone != null) {
            btnCheckDangerZone.setOnClickListener(v -> checkUserInDangerZone());
        }
        if (btnStartCheckIn != null) {
            btnStartCheckIn.setOnClickListener(v -> startCheckInForRoutine());
        }
        if (btnSeedNearbyData != null) {
            btnSeedNearbyData.setOnClickListener(v -> seedAroundUserLocation());
        }
    }

    private void toggleOfflineMap() {
        if (offlineMapView == null) return;
        boolean willShow = offlineMapView.getVisibility() != View.VISIBLE;
        offlineMapView.setVisibility(willShow ? View.VISIBLE : View.GONE);
        if (willShow) {
            setupOfflineMapData();
            Toast.makeText(this, "Switched to 100% Offline Vector Map (Zero Data Needed)", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Switched to Online Google Map", Toast.LENGTH_SHORT).show();
        }
    }

    private void setupOfflineMapData() {
        if (offlineMapView == null) return;
        NightOwlCsvRepository repo = NightOwlCsvRepository.getInstance(this);
        double curLat = userLocation != null ? userLocation.latitude : USER_LAT;
        double curLng = userLocation != null ? userLocation.longitude : USER_LON;
        double dLat = curLat + 0.025;
        double dLng = curLng + 0.025;

        List<NightOwlRecord> waypoints = repo.findBestSafeWaypoints(curLat, curLng);
        offlineMapView.setRouteData(curLat, curLng, dLat, dLng, waypoints, repo.getAllRecords());
    }

    private void setupViewContent() {
        if (activeRoutine != null) {
            if (tvMapTitle != null) tvMapTitle.setText(activeRoutine.getTitle());
            if (tvMapSubtitle != null) tvMapSubtitle.setText("Live Commute Route & Verified Havens");
            if (tvRoutineCategory != null) {
                tvRoutineCategory.setText(activeRoutine.getCategory() != null ? activeRoutine.getCategory().toUpperCase() : "COMMUTE");
            }
            if (tvRoutineTime != null) {
                String timeStr = activeRoutine.getStartTime() + " -> " + activeRoutine.getArrivalTime();
                if (activeRoutine.getExpectedDurationMinutes() > 0) {
                    timeStr += " (" + activeRoutine.getExpectedDurationMinutes() + " mins)";
                }
                tvRoutineTime.setText(timeStr);
            }
            if (tvRoutineStart != null) tvRoutineStart.setText(activeRoutine.getStartLocation());
            if (tvRoutineDest != null) tvRoutineDest.setText(activeRoutine.getDestination());
            if (tvSafeStopsCount != null) {
                int stopsCount = activeRoutine.getSafeStopIds() != null ? activeRoutine.getSafeStopIds().size() : 0;
                tvSafeStopsCount.setText(stopsCount > 0 ? stopsCount + " Safe Stops on this route" : "Monitored Safe Commute Corridor");
            }
        } else {
            if (tvMapTitle != null) tvMapTitle.setText("Safety & Route Map");
            if (tvMapSubtitle != null) tvMapSubtitle.setText("Routes, Safe Havens & Risk Zones (Long-press to mark)");
            if (tvRoutineCategory != null) tvRoutineCategory.setText(showAllRoutines ? "ALL ROUTES" : "SAFETY LAYER");
            if (tvRoutineTime != null) tvRoutineTime.setText("Real-Time Safety Layer");
            if (tvRoutineStart != null) tvRoutineStart.setText("Campus & Transit Corridors");
            if (tvRoutineDest != null) tvRoutineDest.setText("Home Safe Havens");
            if (tvSafeStopsCount != null) tvSafeStopsCount.setText("Verified Trusted Safe Stops Active");
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        try {
            mMap.getUiSettings().setZoomControlsEnabled(true);
            mMap.getUiSettings().setCompassEnabled(true);
            mMap.getUiSettings().setMyLocationButtonEnabled(true);
        } catch (Exception ignored) {
        }

        getUserLocation();
        loadDangerZones();
        loadGlobalSafePlaces();
        loadSafePlacesAndPlotRoutes();

        NearbySeedHelper.seedIfEmpty(this, fusedLocationClient, (success, lat, lon, safeCount, dangerCount) -> {
            if (success && (safeCount > 0 || dangerCount > 0) && mMap != null && !cameraCenteredOnUser && activeRoutine == null) {
                mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lat, lon), 15f));
            }
        });

        mMap.setOnMapLongClickListener(this::addDangerZone);
    }

    private void seedAroundUserLocation() {
        if (btnSeedNearbyData != null) btnSeedNearbyData.setEnabled(false);
        Toast.makeText(this, "Seeding nearby safe & danger locations...", Toast.LENGTH_SHORT).show();
        NearbySeedHelper.seedAroundCurrentLocation(this, fusedLocationClient, true,
                (success, centerLat, centerLon, safeCount, dangerCount) -> {
                    if (btnSeedNearbyData != null) btnSeedNearbyData.setEnabled(true);
                    if (success && mMap != null) {
                        LatLng center = new LatLng(centerLat, centerLon);
                        userLocation = center;
                        mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(center, 15f));
                    }
                });
    }

    @SuppressLint("MissingPermission")
    private void getUserLocation() {
        if (!EmergencyLocationHelper.hasLocationPermission(this)) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    LOCATION_REQUEST_CODE);
            return;
        }
        if (mMap != null) {
            mMap.setMyLocationEnabled(true);
        }
        EmergencyLocationHelper.fetchBestLocation(this, fusedLocationClient, location -> {
            if (location != null) {
                userLocation = new LatLng(location.getLatitude(), location.getLongitude());
                if (mMap != null && !cameraCenteredOnUser) {
                    cameraCenteredOnUser = true;
                    mMap.addMarker(new MarkerOptions()
                            .position(userLocation)
                            .title("Your Current Location")
                            .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_BLUE)));
                    if (activeRoutine == null && !showAllRoutines) {
                        mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(userLocation, 15f));
                    }
                }
            }
        });
    }

    private void loadDangerZones() {
        dangerZonesListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (mMap == null) return;
                dangerZones.clear();
                for (Circle circle : dangerZoneCircles) circle.remove();
                dangerZoneCircles.clear();
                for (Marker m : dangerZoneMarkers) m.remove();
                dangerZoneMarkers.clear();

                for (DataSnapshot zoneSnapshot : snapshot.getChildren()) {
                    Double lat = zoneSnapshot.child("latitude").getValue(Double.class);
                    Double lng = zoneSnapshot.child("longitude").getValue(Double.class);
                    String status = zoneSnapshot.child("status").getValue(String.class);
                    if (lat == null || lng == null || "rejected".equalsIgnoreCase(status)) {
                        continue;
                    }
                    String desc = zoneSnapshot.child("description").getValue(String.class);
                    String title = (desc != null && !desc.trim().isEmpty()) ? desc : "Reported Danger Zone";
                    boolean isPending = "pending".equalsIgnoreCase(status);
                    int strokeColor = isPending ? 0xFFF57C00 : 0xFFD32F2F;
                    int fillColor = isPending ? 0x33F57C00 : 0x44E53935;
                    float markerHue = isPending ? BitmapDescriptorFactory.HUE_ORANGE : BitmapDescriptorFactory.HUE_RED;

                    LatLng location = new LatLng(lat, lng);
                    dangerZones.add(location);

                    dangerZoneCircles.add(mMap.addCircle(new CircleOptions()
                            .center(location)
                            .radius(120)
                            .strokeWidth(3f)
                            .strokeColor(strokeColor)
                            .fillColor(fillColor)));

                    Marker marker = mMap.addMarker(new MarkerOptions()
                            .position(location)
                            .title(title)
                            .snippet(isPending ? "Danger Zone (Pending Review)" : "Approved Danger Zone")
                            .icon(BitmapDescriptorFactory.defaultMarker(markerHue)));
                    if (marker != null) dangerZoneMarkers.add(marker);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e(TAG, "Failed to load danger zones", error.toException());
            }
        };
        dangerZoneRef.addValueEventListener(dangerZonesListener);
    }

    private void loadGlobalSafePlaces() {
        globalSafePlacesListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (mMap == null) return;
                for (Circle c : globalSafeCircles) c.remove();
                globalSafeCircles.clear();
                for (Marker m : globalSafeMarkers) m.remove();
                globalSafeMarkers.clear();

                for (DataSnapshot placeSnap : snapshot.getChildren()) {
                    SafePlace place = placeSnap.getValue(SafePlace.class);
                    if (place == null || !EmergencyMessageFormatter.hasValidCoordinates(place.getLatitude(), place.getLongitude())) {
                        continue;
                    }
                    LatLng pos = new LatLng(place.getLatitude(), place.getLongitude());
                    globalSafeCircles.add(mMap.addCircle(new CircleOptions()
                            .center(pos)
                            .radius(100)
                            .strokeWidth(3f)
                            .strokeColor(0xFF00897B)
                            .fillColor(0x3300897B)));
                    String snippet = place.getCategory() != null ? place.getCategory().replace('_', ' ') : "Safe Location";
                    if (place.getNotes() != null && !place.getNotes().isEmpty()) {
                        snippet += " - " + place.getNotes();
                    }
                    Marker marker = mMap.addMarker(new MarkerOptions()
                            .position(pos)
                            .title(place.getName() != null ? place.getName() : "Safe Location")
                            .snippet(snippet)
                            .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)));
                    if (marker != null) globalSafeMarkers.add(marker);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e(TAG, "Failed to load global safe places", error.toException());
            }
        };
        globalSafePlacesRef.addValueEventListener(globalSafePlacesListener);
    }

    private void loadSafePlacesAndPlotRoutes() {
        String uid = SessionManager.resolveUid(this);
        DatabaseReference userRef = FirebaseDatabase.getInstance().getReference("Users").child(uid);

        userRef.child("safePlaces").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                safePlacesList.clear();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    SafePlace place = ds.getValue(SafePlace.class);
                    if (place != null) {
                        if (place.getId() == null) place.setId(ds.getKey());
                        safePlacesList.add(place);
                    }
                }

                if (safePlacesList.isEmpty()) {
                    safePlacesList.add(new SafePlace("p1", uid, "Home Safe Haven", "HOME", "Civil Lines, Nagpur", USER_LAT, USER_LON, true, "Primary Safe Haven", true));
                    safePlacesList.add(new SafePlace("p2", uid, "Sitabuldi Police Station & Safety Post", "POLICE_STATION", "Sitabuldi Interchange, Nagpur", 21.14139, 79.08248, true, "Police Helpdesk: 100", true));
                    safePlacesList.add(new SafePlace("p3", uid, "Kingsway 24/7 Multi-Speciality ER", "HOSPITAL", "Near Kasturchand Park, Nagpur", 21.1543, 79.0814, true, "Emergency: 108", true));
                }

                plotSafePlacesOnMap();

                if (activeRoutine != null) {
                    plotSingleRoutineRoute(activeRoutine);
                } else {
                    loadAllRoutinesAndPlot(userRef);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e(TAG, "Failed to load user safe places", error.toException());
                if (activeRoutine != null) {
                    plotSingleRoutineRoute(activeRoutine);
                }
            }
        });
    }

    private void plotSafePlacesOnMap() {
        if (mMap == null) return;
        for (SafePlace place : safePlacesList) {
            if ((place.isHasCoordinates() || EmergencyMessageFormatter.hasValidCoordinates(place.getLatitude(), place.getLongitude()))
                    && place.getLatitude() != 0.0) {
                LatLng pos = new LatLng(place.getLatitude(), place.getLongitude());
                mMap.addMarker(new MarkerOptions()
                        .position(pos)
                        .title(place.getName())
                        .snippet(place.getAddress() != null ? place.getAddress() : "Safe Haven")
                        .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)));
            }
        }
    }

    private void plotSingleRoutineRoute(Routine routine) {
        if (mMap == null || routine == null) return;

        for (Polyline polyline : routePolylines) polyline.remove();
        routePolylines.clear();
        for (Marker marker : routineMarkers) marker.remove();
        routineMarkers.clear();

        LatLng startLatLng = resolveCoordinates(routine.getStartLocation(), 21.12550, 79.05150);
        LatLng destLatLng = resolveCoordinates(routine.getDestination(), USER_LAT, USER_LON);
        List<LatLng> routePoints = buildRoutePoints(routine.getTitle(), startLatLng, destLatLng);

        Polyline polyline = mMap.addPolyline(new PolylineOptions()
                .addAll(routePoints)
                .width(14f)
                .color(Color.parseColor("#6D4AFF"))
                .geodesic(true)
                .startCap(new RoundCap())
                .endCap(new RoundCap())
                .jointType(JointType.ROUND));
        routePolylines.add(polyline);

        Marker startMarker = mMap.addMarker(new MarkerOptions()
                .position(startLatLng)
                .title("Start: " + routine.getStartLocation())
                .snippet("Scheduled Departure: " + routine.getStartTime())
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_VIOLET)));
        if (startMarker != null) routineMarkers.add(startMarker);

        Marker destMarker = mMap.addMarker(new MarkerOptions()
                .position(destLatLng)
                .title("Destination: " + routine.getDestination())
                .snippet("Scheduled Arrival: " + routine.getArrivalTime())
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)));
        if (destMarker != null) routineMarkers.add(destMarker);

        LatLngBounds.Builder builder = new LatLngBounds.Builder();
        for (LatLng pt : routePoints) builder.include(pt);
        for (SafePlace sp : safePlacesList) {
            if (sp.getLatitude() != 0.0 && sp.getLongitude() != 0.0) {
                builder.include(new LatLng(sp.getLatitude(), sp.getLongitude()));
            }
        }
        for (LatLng dz : dangerZones) builder.include(dz);

        try {
            calculatedRouteBounds = builder.build();
            mMap.animateCamera(CameraUpdateFactory.newLatLngBounds(calculatedRouteBounds, 140));
        } catch (Exception e) {
            mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(startLatLng, 15));
        }
    }

    private void loadAllRoutinesAndPlot(DatabaseReference userRef) {
        userRef.child("routines").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                allRoutinesList.clear();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    Routine r = ds.getValue(Routine.class);
                    if (r != null) {
                        if (r.getId() == null) r.setId(ds.getKey());
                        allRoutinesList.add(r);
                    }
                }

                if (allRoutinesList.isEmpty()) {
                    allRoutinesList.add(new Routine(
                            "routine_metro_commute", "demo", "Evening Campus Commute", "COMMUTE",
                            "Bharati Vidyapeeth Campus Gate", "Home Safe Haven (Bibwewadi)",
                            "18:00", "19:30", 18, 0, 19, 30,
                            Arrays.asList("MON", "TUE", "WED", "THU", "FRI"), 90, true
                    ));
                    allRoutinesList.add(new Routine(
                            "routine_morning_walk", "demo", "Morning Neighborhood Jog", "EXERCISE",
                            "Home Safe Haven (Bibwewadi)", "Katraj Lake Green Belt",
                            "06:30", "07:30", 6, 30, 7, 30,
                            Arrays.asList("MON", "WED", "FRI", "SAT", "SUN"), 60, true
                    ));
                }

                plotAllRoutines();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e(TAG, "Failed to load routines", error.toException());
            }
        });
    }

    private void plotAllRoutines() {
        if (mMap == null || allRoutinesList.isEmpty()) return;

        for (Polyline polyline : routePolylines) polyline.remove();
        routePolylines.clear();

        LatLngBounds.Builder builder = new LatLngBounds.Builder();
        int[] routeColors = {
                Color.parseColor("#6D4AFF"),
                Color.parseColor("#00897B"),
                Color.parseColor("#E65100")
        };

        for (int i = 0; i < allRoutinesList.size(); i++) {
            Routine r = allRoutinesList.get(i);
            LatLng start = resolveCoordinates(r.getStartLocation(), 21.12550, 79.05150);
            LatLng dest = resolveCoordinates(r.getDestination(), USER_LAT, USER_LON);
            List<LatLng> points = buildRoutePoints(r.getTitle(), start, dest);

            int color = routeColors[i % routeColors.length];
            Polyline polyline = mMap.addPolyline(new PolylineOptions()
                    .addAll(points)
                    .width(12f)
                    .color(color)
                    .geodesic(true)
                    .startCap(new RoundCap())
                    .endCap(new RoundCap())
                    .jointType(JointType.ROUND));
            routePolylines.add(polyline);

            mMap.addMarker(new MarkerOptions()
                    .position(start)
                    .title("Route: " + r.getTitle())
                    .snippet("Start: " + r.getStartLocation() + " (" + r.getStartTime() + ")")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_VIOLET)));

            mMap.addMarker(new MarkerOptions()
                    .position(dest)
                    .title("Destination: " + r.getDestination())
                    .snippet("Arrival: " + r.getArrivalTime())
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)));

            for (LatLng pt : points) builder.include(pt);
        }

        for (SafePlace sp : safePlacesList) {
            if (sp.getLatitude() != 0.0 && sp.getLongitude() != 0.0) {
                builder.include(new LatLng(sp.getLatitude(), sp.getLongitude()));
            }
        }

        try {
            calculatedRouteBounds = builder.build();
            if (showAllRoutines) {
                mMap.animateCamera(CameraUpdateFactory.newLatLngBounds(calculatedRouteBounds, 140));
            }
        } catch (Exception e) {
            mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(USER_LAT, USER_LON), 14));
        }

        if (!allRoutinesList.isEmpty() && showAllRoutines) {
            activeRoutine = allRoutinesList.get(0);
            setupViewContent();
        }
    }

    private LatLng resolveCoordinates(String locationName, double defaultLat, double defaultLng) {
        if (locationName == null || locationName.trim().isEmpty()) {
            return new LatLng(defaultLat, defaultLng);
        }
        String lower = locationName.toLowerCase(Locale.ROOT);
        if (lower.contains("18°27'44") || lower.contains("73°51'53")) {
            return new LatLng(USER_LAT, USER_LON);
        }
        if (lower.contains("home") || lower.contains("civil lines") || lower.contains("residency")) {
            return new LatLng(USER_LAT, USER_LON);
        }
        if (lower.contains("campus") || lower.contains("vnit") || lower.contains("college")
                || lower.contains("university") || lower.contains("it park")) {
            return new LatLng(21.12550, 79.05150);
        }
        if (lower.contains("sitabuldi") || lower.contains("police") || lower.contains("metro") || lower.contains("station")) {
            return new LatLng(21.14139, 79.08248);
        }
        if (lower.contains("lake") || lower.contains("jog") || lower.contains("telankhedi") || lower.contains("green belt")) {
            return new LatLng(21.15200, 79.06500);
        }

        for (SafePlace sp : safePlacesList) {
            if (sp.getName() != null && sp.getName().toLowerCase(Locale.ROOT).contains(lower)
                    && sp.getLatitude() != 0.0 && sp.getLongitude() != 0.0) {
                return new LatLng(sp.getLatitude(), sp.getLongitude());
            }
        }

        try {
            Geocoder geocoder = new Geocoder(this, Locale.getDefault());
            List<Address> addresses = geocoder.getFromLocationName(locationName + ", Nagpur", 1);
            if (addresses != null && !addresses.isEmpty()) {
                return new LatLng(addresses.get(0).getLatitude(), addresses.get(0).getLongitude());
            }
        } catch (Exception ignored) {
        }

        return new LatLng(defaultLat, defaultLng);
    }

    private List<LatLng> buildRoutePoints(String routineTitle, LatLng start, LatLng dest) {
        List<LatLng> points = new ArrayList<>();
        points.add(start);
        double midLat = (start.latitude + dest.latitude) / 2.0;
        double midLng = (start.longitude + dest.longitude) / 2.0;
        points.add(new LatLng(midLat + 0.0012, midLng + 0.0018));
        points.add(dest);
        return points;
    }

    private void fitRouteOnMap() {
        if (mMap == null) return;
        if (calculatedRouteBounds != null) {
            try {
                mMap.animateCamera(CameraUpdateFactory.newLatLngBounds(calculatedRouteBounds, 140));
                return;
            } catch (Exception ignored) {
            }
        }
        if (userLocation != null) {
            mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(userLocation, 15));
        } else {
            mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(USER_LAT, USER_LON), 14));
        }
    }

    private void checkUserInDangerZone() {
        LatLng checkPoint = userLocation;
        if (checkPoint == null && calculatedRouteBounds != null) {
            checkPoint = calculatedRouteBounds.getCenter();
        }
        if (checkPoint == null) {
            checkPoint = new LatLng(USER_LAT, USER_LON);
        }

        for (LatLng zone : dangerZones) {
            float[] results = new float[1];
            Location.distanceBetween(checkPoint.latitude, checkPoint.longitude, zone.latitude, zone.longitude, results);
            if (results[0] < 120) {
                Toast.makeText(this, "Warning: Proximity to Danger Zone (" + (int) results[0] + "m away)! Take caution or reroute.", Toast.LENGTH_LONG).show();
                return;
            }
        }

        Toast.makeText(this, "Safety Scan: Commute corridor is clear. No danger zones within immediate proximity.", Toast.LENGTH_SHORT).show();
    }

    private void startCheckInForRoutine() {
        Intent checkInIntent = new Intent(this, SmartCheckInActivity.class);
        if (activeRoutine != null) {
            checkInIntent.putExtra(SmartCheckInActivity.EXTRA_ROUTINE_ID, activeRoutine.getId());
            checkInIntent.putExtra(SmartCheckInActivity.EXTRA_ROUTINE_TITLE, activeRoutine.getTitle());
            checkInIntent.putExtra(SmartCheckInActivity.EXTRA_REASON, "Commute Journey: " + activeRoutine.getTitle());
            int duration = activeRoutine.getCheckInIntervalMinutes() > 0 ? activeRoutine.getCheckInIntervalMinutes() : 15;
            checkInIntent.putExtra(SmartCheckInActivity.EXTRA_DURATION_MINUTES, duration);
        } else {
            checkInIntent.putExtra(SmartCheckInActivity.EXTRA_REASON, "Commute Safety Checkpoint");
            checkInIntent.putExtra(SmartCheckInActivity.EXTRA_DURATION_MINUTES, 20);
        }
        startActivity(checkInIntent);
    }

    private void addDangerZone(LatLng latLng) {
        String key = dangerZoneRef.push().getKey();
        if (key == null) return;
        String email = SessionManager.getUserEmail(this);
        if (email.isEmpty()) {
            email = "user.report@safevaani.app";
        }
        Dataholder zone = new Dataholder(
                email,
                "User-marked Danger Zone",
                "Marked via long-press on Safety Map",
                latLng.latitude,
                latLng.longitude
        );
        zone.setStatus("approved");
        dangerZoneRef.child(key).setValue(zone)
                .addOnSuccessListener(aVoid -> Toast.makeText(this, "Danger Zone Added", Toast.LENGTH_SHORT).show())
                .addOnFailureListener(e -> Toast.makeText(this, "Failed to add: " + e.getMessage(), Toast.LENGTH_SHORT).show());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_REQUEST_CODE && EmergencyLocationHelper.hasLocationPermission(this)) {
            getUserLocation();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (dangerZoneRef != null && dangerZonesListener != null) {
            dangerZoneRef.removeEventListener(dangerZonesListener);
        }
        if (globalSafePlacesRef != null && globalSafePlacesListener != null) {
            globalSafePlacesRef.removeEventListener(globalSafePlacesListener);
        }
    }
}
