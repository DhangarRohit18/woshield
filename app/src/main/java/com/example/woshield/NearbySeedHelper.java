package com.example.woshield;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Generates and seeds nearby SafePlaces and DangerZones around the user's current coordinates
 * in Firebase Realtime Database.
 */
public final class NearbySeedHelper {

    public static final String NODE_SAFE_PLACES = "SafePlaces";
    public static final String NODE_DANGER_ZONES = "DangerZones";

    // Fallback coordinates used only when live GPS/last-known location is unavailable.
    public static final double FALLBACK_LAT = 18.46225;
    public static final double FALLBACK_LON = 73.864972;

    private static final String TAG = "NearbySeedHelper";
    private static final double METERS_PER_LAT_DEGREE = 111320.0;

    public interface SeedCallback {
        void onComplete(boolean success, double centerLat, double centerLon, int safeCount, int dangerCount);
    }

    private NearbySeedHelper() {
    }

    /**
     * Offsets a coordinate pair by meters north and meters east on WGS-84 approximation.
     */
    public static double[] offsetCoordinates(double baseLat, double baseLon, double metersNorth, double metersEast) {
        double dLat = metersNorth / METERS_PER_LAT_DEGREE;
        double cosLat = Math.cos(Math.toRadians(baseLat));
        if (Math.abs(cosLat) < 1e-6) {
            cosLat = 1e-6;
        }
        double dLon = metersEast / (METERS_PER_LAT_DEGREE * cosLat);
        return new double[]{baseLat + dLat, baseLon + dLon};
    }

    /**
     * Builds deterministic nearby safe places around the supplied center coordinates.
     */
    public static Map<String, SafePlace> buildNearbySafePlaces(double centerLat, double centerLon, long nowMs) {
        Map<String, SafePlace> places = new LinkedHashMap<>();

        double[] c1 = offsetCoordinates(centerLat, centerLon, 140, 120);
        SafePlace p1 = new SafePlace(
                "seed_safe_1",
                "Public Safety Help Desk (Sample)",
                "PUBLIC_HELP_DESK",
                formatAreaLabel(c1[0], c1[1]),
                c1[0],
                c1[1],
                "Sample public help desk marker — verify locally before travel",
                nowMs
        );
        p1.setTrusted(false);
        p1.setVerificationStatus("UNVERIFIED");
        places.put("seed_safe_1", p1);

        double[] c2 = offsetCoordinates(centerLat, centerLon, 240, -240);
        SafePlace p2 = new SafePlace(
                "seed_safe_2",
                "Police Assistance Post (Sample)",
                "POLICE",
                formatAreaLabel(c2[0], c2[1]),
                c2[0],
                c2[1],
                "Sample police assistance point — call 100/112 to confirm staffing",
                nowMs
        );
        p2.setTrusted(false);
        p2.setVerificationStatus("UNVERIFIED");
        places.put("seed_safe_2", p2);

        double[] c3 = offsetCoordinates(centerLat, centerLon, -320, 340);
        SafePlace p3 = new SafePlace(
                "seed_safe_3",
                "Emergency Medical Care Hospital (Sample)",
                "HOSPITAL",
                formatAreaLabel(c3[0], c3[1]),
                c3[0],
                c3[1],
                "Sample medical facility marker — verify emergency hours directly",
                nowMs
        );
        p3.setTrusted(false);
        p3.setVerificationStatus("UNVERIFIED");
        places.put("seed_safe_3", p3);

        double[] c4 = offsetCoordinates(centerLat, centerLon, -420, -350);
        SafePlace p4 = new SafePlace(
                "seed_safe_4",
                "Main Transit Hub (Sample)",
                "TRANSIT_HUB",
                formatAreaLabel(c4[0], c4[1]),
                c4[0],
                c4[1],
                "Sample transit point — confirm timetable locally",
                nowMs
        );
        p4.setTrusted(false);
        p4.setVerificationStatus("UNVERIFIED");
        places.put("seed_safe_4", p4);

        double[] c5 = offsetCoordinates(centerLat, centerLon, 580, 90);
        SafePlace p5 = new SafePlace(
                "seed_safe_5",
                "Community Assistance Point (Sample)",
                "SAFE_SHELTER",
                formatAreaLabel(c5[0], c5[1]),
                c5[0],
                c5[1],
                "Sample community shelter point — unverified",
                nowMs
        );
        p5.setTrusted(false);
        p5.setVerificationStatus("UNVERIFIED");
        places.put("seed_safe_5", p5);

        return places;
    }

    /**
     * Builds deterministic nearby danger zones around the supplied center coordinates.
     */
    public static Map<String, Dataholder> buildNearbyDangerZones(double centerLat, double centerLon) {
        Map<String, Dataholder> zones = new LinkedHashMap<>();

        double[] d1 = offsetCoordinates(centerLat, centerLon, 40, 210);
        Dataholder z1 = new Dataholder(
                "safety.monitor@safevaani.app",
                "Unlit Pedestrian Alleyway",
                "Broken streetlights creating dark blindspot after dusk. Avoid walking alone.",
                d1[0],
                d1[1]
        );
        z1.setStatus("approved");
        zones.put("seed_danger_1", z1);

        double[] d2 = offsetCoordinates(centerLat, centerLon, -360, 120);
        Dataholder z2 = new Dataholder(
                "safety.monitor@safevaani.app",
                "Isolated Service Road Stretch",
                "Low foot traffic and minimal lighting reported at night.",
                d2[0],
                d2[1]
        );
        z2.setStatus("approved");
        zones.put("seed_danger_2", z2);

        double[] d3 = offsetCoordinates(centerLat, centerLon, -120, -520);
        Dataholder z3 = new Dataholder(
                "safety.monitor@safevaani.app",
                "Dark Underpass Crossing",
                "Poor visibility and unpatrolled passage; take main illuminated road instead.",
                d3[0],
                d3[1]
        );
        z3.setStatus("approved");
        zones.put("seed_danger_3", z3);

        double[] d4 = offsetCoordinates(centerLat, centerLon, 440, -280);
        Dataholder z4 = new Dataholder(
                "community.report@safevaani.app",
                "Poorly Lit Parking Corner",
                "Pending admin review after commuter alert regarding insufficient security lights.",
                d4[0],
                d4[1]
        );
        z4.setStatus("pending");
        zones.put("seed_danger_4", z4);

        return zones;
    }

    private static String formatAreaLabel(double lat, double lon) {
        return String.format(Locale.US, "Nearby Location (%.5f, %.5f)", lat, lon);
    }

    /**
     * Disabled outside BuildConfig.DEBUG to avoid shared Firebase pollution.
     */
    public static void seedIfEmpty(
            Context context,
            FusedLocationProviderClient fusedLocationClient,
            @Nullable SeedCallback callback) {
        if (callback != null) {
            callback.onComplete(false, 0, 0, 0, 0);
        }
    }

    /**
     * Restricted strictly to debug builds and requires live GPS coordinates.
     */
    public static void seedAroundCurrentLocation(
            Context context,
            FusedLocationProviderClient fusedLocationClient,
            boolean showToast,
            @Nullable SeedCallback callback) {
        if (!BuildConfig.DEBUG) {
            if (callback != null) callback.onComplete(false, 0, 0, 0, 0);
            return;
        }
        EmergencyLocationHelper.fetchBestLocation(context, fusedLocationClient, location -> {
            boolean usingLiveLocation = location != null
                    && EmergencyMessageFormatter.hasValidCoordinates(location.getLatitude(), location.getLongitude());
            if (!usingLiveLocation) {
                if (callback != null) callback.onComplete(false, 0, 0, 0, 0);
                return;
            }
            seedAtCoordinates(context, location.getLatitude(), location.getLongitude(), true, showToast, callback);
        });
    }

    private static void seedAtCoordinates(
            Context context,
            double centerLat,
            double centerLon,
            boolean usedLiveLocation,
            boolean showToast,
            @Nullable SeedCallback callback) {
        long nowMs = System.currentTimeMillis();
        Map<String, SafePlace> safePlaces = buildNearbySafePlaces(centerLat, centerLon, nowMs);
        Map<String, Dataholder> dangerZones = buildNearbyDangerZones(centerLat, centerLon);

        Map<String, Object> updates = new HashMap<>();
        for (Map.Entry<String, SafePlace> entry : safePlaces.entrySet()) {
            updates.put(NODE_SAFE_PLACES + "/" + entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, Dataholder> entry : dangerZones.entrySet()) {
            updates.put(NODE_DANGER_ZONES + "/" + entry.getKey(), entry.getValue());
        }

        FirebaseDatabase.getInstance().getReference().updateChildren(updates)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "Seeded " + safePlaces.size() + " safe places and " + dangerZones.size()
                            + " danger zones near " + centerLat + "," + centerLon);
                    if (showToast && context != null) {
                        String originText = usedLiveLocation ? "your current location" : "default reference area";
                        Toast.makeText(
                                context,
                                "Seeded " + safePlaces.size() + " safe places & " + dangerZones.size()
                                        + " danger zones near " + originText,
                                Toast.LENGTH_LONG
                        ).show();
                    }
                    if (callback != null) {
                        callback.onComplete(true, centerLat, centerLon, safePlaces.size(), dangerZones.size());
                    }
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Failed to seed nearby safety data: " + e.getMessage(), e);
                    if (showToast && context != null) {
                        Toast.makeText(context, "Database seed failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    if (callback != null) {
                        callback.onComplete(false, centerLat, centerLon, 0, 0);
                    }
                });
    }
}
