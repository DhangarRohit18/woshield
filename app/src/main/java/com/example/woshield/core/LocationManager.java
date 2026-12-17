package com.example.woshield.core;

import android.location.Location;

import androidx.annotation.Nullable;

/**
 * Authoritative contract for bounded-latency GPS acquisition, coordinate validation,
 * and location freshness checks.
 */
public interface LocationManager {

    interface LocationFixCallback {
        void onLocationResolved(@Nullable Location location, boolean isStale, @Nullable String diagnosticNote);
    }

    boolean hasLocationPermission();

    void getBestAvailableLocation(LocationFixCallback callback);

    boolean isValidCoordinate(double latitude, double longitude);

    boolean isLocationStale(long locationTimestampMs, long nowMs, long maxAgeMs);
}
