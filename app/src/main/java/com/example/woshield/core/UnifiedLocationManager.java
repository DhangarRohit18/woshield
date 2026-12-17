package com.example.woshield.core;

import android.content.Context;
import android.location.Location;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.EmergencyLocationHelper;
import com.example.woshield.MovementTrailTracker;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;

/**
 * Single authoritative LocationManager implementation combining current/last-known GPS,
 * stale-fix classification, and strict coordinate range validation without hardcoded fallback coordinates.
 */
public class UnifiedLocationManager implements LocationManager {

    public static final long DEFAULT_STALE_THRESHOLD_MS = 3 * 60 * 1000L;

    private final Context appContext;
    private final FusedLocationProviderClient fusedClient;

    public UnifiedLocationManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.fusedClient = LocationServices.getFusedLocationProviderClient(appContext);
    }

    @Override
    public boolean hasLocationPermission() {
        return EmergencyLocationHelper.hasLocationPermission(appContext);
    }

    @Override
    public void getBestAvailableLocation(@NonNull LocationFixCallback callback) {
        if (!hasLocationPermission()) {
            callback.onLocationResolved(null, true, "Location permission missing");
            return;
        }
        EmergencyLocationHelper.fetchBestLocation(appContext, fusedClient, location -> {
            if (location == null || !isValidCoordinate(location.getLatitude(), location.getLongitude())) {
                callback.onLocationResolved(null, true, "GPS unavailable or zero coordinate");
                return;
            }
            MovementTrailTracker.getInstance().recordLocation(location);
            long fixTime = location.getTime() > 0 ? location.getTime() : System.currentTimeMillis();
            boolean stale = isLocationStale(fixTime, System.currentTimeMillis(), DEFAULT_STALE_THRESHOLD_MS);
            String note = stale
                    ? "Last-known GPS fix is older than " + (DEFAULT_STALE_THRESHOLD_MS / 1000) + "s"
                    : "Active GPS fix (accuracy=" + Math.round(location.getAccuracy()) + "m)";
            callback.onLocationResolved(location, stale, note);
        });
    }

    @Override
    public boolean isValidCoordinate(double latitude, double longitude) {
        return isValidLatLng(latitude, longitude);
    }

    @Override
    public boolean isLocationStale(long locationTimestampMs, long nowMs, long maxAgeMs) {
        if (locationTimestampMs <= 0 || maxAgeMs <= 0) {
            return true;
        }
        return (nowMs - locationTimestampMs) > maxAgeMs;
    }

    public static boolean isValidLatLng(double latitude, double longitude) {
        if (Double.isNaN(latitude) || Double.isNaN(longitude)
                || Double.isInfinite(latitude) || Double.isInfinite(longitude)) {
            return false;
        }
        if (latitude == 0.0 && longitude == 0.0) {
            return false;
        }
        return latitude >= -90.0 && latitude <= 90.0
                && longitude >= -180.0 && longitude <= 180.0;
    }
}
