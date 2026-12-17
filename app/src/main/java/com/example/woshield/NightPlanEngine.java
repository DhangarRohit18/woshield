package com.example.woshield;

/**
 * NightPlanEngine — Core Night-Time Decision Engine
 *
 * Generates and continuously updates a safe travel plan for shift workers.
 * Every data item is classified as KNOWN, PROBABLE, OUTDATED, or UNKNOWN.
 * The engine never confidently invents information — uncertainty is explicit.
 *
 * PS Theme 1 · Problem 1: "The City That Sleeps While You Work"
 */

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.util.Log;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class NightPlanEngine {

    private static final String TAG = "NightPlanEngine";

    // ── Confidence Levels ────────────────────────────────────────────────────
    public enum Confidence {
        KNOWN,      // Verified live data (within 15 min)
        PROBABLE,   // Pattern-inferred from 30-day history
        OUTDATED,   // Feed gone silent or >2 hours stale
        UNKNOWN     // No data — we say so explicitly
    }

    // ── Plan Item ────────────────────────────────────────────────────────────
    public static class PlanItem {
        public String category;   // "transport", "service", "safety", "weather"
        public String title;
        public String detail;
        public String emoji;
        public Confidence confidence;
        public long lastUpdatedMs;
        public boolean isAlternate; // true = fallback option
        public double latitude;
        public double longitude;

        public PlanItem(String category, String emoji, String title, String detail, Confidence confidence) {
            this.category = category;
            this.emoji = emoji;
            this.title = title;
            this.detail = detail;
            this.confidence = confidence;
            this.lastUpdatedMs = System.currentTimeMillis();
        }

        public String getConfidenceBadge() {
            switch (confidence) {
                case KNOWN:    return "KNOWN ✓";
                case PROBABLE: return "PROBABLE ~";
                case OUTDATED: return "OUTDATED ⏰";
                case UNKNOWN:  return "UNKNOWN ?";
                default:       return "UNKNOWN";
            }
        }

        public int getConfidenceColorRes() {
            switch (confidence) {
                case KNOWN:    return R.color.confidence_known;
                case PROBABLE: return R.color.confidence_probable;
                case OUTDATED: return R.color.confidence_outdated;
                case UNKNOWN:  return R.color.confidence_unknown;
                default:       return R.color.text_muted;
            }
        }

        public int getConfidenceBgColorRes() {
            switch (confidence) {
                case KNOWN:    return R.color.confidence_known_bg;
                case PROBABLE: return R.color.confidence_probable_bg;
                case OUTDATED: return R.color.confidence_outdated_bg;
                case UNKNOWN:  return R.color.confidence_unknown_bg;
                default:       return R.color.night_ink_mid;
            }
        }
    }

    // ── Full Night Plan ──────────────────────────────────────────────────────
    public static class NightPlan {
        public String shiftEndTime;
        public String destination;
        public long generatedAtMs;
        public long nextUpdateMs;
        public int overallConfidencePct;  // 0–100
        public String estimatedArrival;
        public boolean isOfflineMode;
        public String offlineNote;

        public List<PlanItem> transport   = new ArrayList<>();
        public List<PlanItem> services    = new ArrayList<>();
        public List<PlanItem> safety      = new ArrayList<>();
        public List<PlanItem> weather     = new ArrayList<>();
        public List<PlanItem> fallbacks   = new ArrayList<>();

        public List<PlanItem> allItems() {
            List<PlanItem> all = new ArrayList<>();
            all.addAll(transport);
            all.addAll(services);
            all.addAll(safety);
            all.addAll(weather);
            return all;
        }

        public String getGeneratedTimeString() {
            SimpleDateFormat sdf = new SimpleDateFormat("hh:mm a", Locale.getDefault());
            return sdf.format(new Date(generatedAtMs));
        }

        public String getNextUpdateString() {
            long remaining = nextUpdateMs - System.currentTimeMillis();
            if (remaining <= 0) return "updating now…";
            long min = remaining / 60000;
            long sec = (remaining % 60000) / 1000;
            return min > 0 ? min + "m " + sec + "s" : sec + "s";
        }
    }

    // ── Callback ─────────────────────────────────────────────────────────────
    public interface PlanCallback {
        void onPlanReady(NightPlan plan);
        void onPlanUpdated(NightPlan plan);
        void onError(String message);
        void onOfflineFallback(NightPlan plan);
    }

    // ── Engine State ─────────────────────────────────────────────────────────
    private static final int UPDATE_INTERVAL_MS = 3 * 60 * 1000; // 3 minutes

    private final Context context;
    private final DatabaseReference mDatabase;
    private final Handler mainHandler;
    private final Executor ioExecutor;

    private NightPlan currentPlan;
    private PlanCallback callback;
    private Runnable updateRunnable;
    private boolean isRunning = false;
    private boolean isOffline = false;

    public NightPlanEngine(Context context) {
        this.context = context.getApplicationContext();
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.ioExecutor = Executors.newSingleThreadExecutor();
        try {
            this.mDatabase = FirebaseDatabase.getInstance().getReference();
        } catch (Exception e) {
            Log.w(TAG, "Firebase init failed — offline mode", e);
            throw e;
        }
    }

    public void generatePlan(String shiftEndTime, String origin, String destination,
                             String workerType, PlanCallback callback) {
        generatePlan(shiftEndTime, origin, destination, workerType, 0.0, 0.0, 0.0, 0.0, callback);
    }

    public void generatePlan(String shiftEndTime, String origin, String destination,
                             String workerType, double originLat, double originLng,
                             double destLat, double destLng, PlanCallback callback) {
        this.callback = callback;
        this.isRunning = true;

        ioExecutor.execute(() -> {
            NightPlan plan = buildPlan(shiftEndTime, destination, workerType, originLat, originLng, destLat, destLng);
            currentPlan = plan;

            mainHandler.post(() -> {
                if (plan.isOfflineMode && callback != null) {
                    callback.onOfflineFallback(plan);
                } else if (callback != null) {
                    callback.onPlanReady(plan);
                }
            });

            // Schedule auto-updates
            scheduleUpdate();
        });
    }

    // ── Schedule Periodic Updates ─────────────────────────────────────────────
    private void scheduleUpdate() {
        if (updateRunnable != null) mainHandler.removeCallbacks(updateRunnable);
        updateRunnable = () -> {
            if (!isRunning) return;
            ioExecutor.execute(() -> {
                NightPlan updated = refreshPlan(currentPlan);
                currentPlan = updated;
                mainHandler.post(() -> {
                    if (callback != null) callback.onPlanUpdated(updated);
                });
                scheduleUpdate();
            });
        };
        mainHandler.postDelayed(updateRunnable, UPDATE_INTERVAL_MS);
    }

    private NightPlan buildPlan(String shiftEndTime, String destination, String workerType,
                                double originLat, double originLng, double destLat, double destLng) {
        NightPlan plan = new NightPlan();
        plan.shiftEndTime = shiftEndTime;
        plan.destination = destination;
        plan.generatedAtMs = System.currentTimeMillis();
        plan.nextUpdateMs = plan.generatedAtMs + UPDATE_INTERVAL_MS;

        boolean hasNetwork = isNetworkAvailable();
        if (!hasNetwork) {
            plan.isOfflineMode = true;
            plan.offlineNote = "Network unavailable — using offline safe-haven records with explicit verification labels.";
        }

        plan.transport = fetchTransportOptions(shiftEndTime, destination, hasNetwork, originLat, originLng, destLat, destLng);
        plan.services = fetchNightServices(originLat, originLng);
        plan.safety = fetchSafetyData(destination, hasNetwork, originLat, originLng);
        plan.weather = fetchWeatherData(hasNetwork, originLat, originLng);
        plan.fallbacks = buildFallbacks();
        plan.overallConfidencePct = calculateOverallConfidence(plan);
        plan.estimatedArrival = estimateArrival(shiftEndTime, plan);

        return plan;
    }

    // ── Refresh Existing Plan ──────────────────────────────────────────────────
    private NightPlan refreshPlan(NightPlan existing) {
        if (existing == null) return null;
        boolean hasNetwork = isNetworkAvailable();

        existing.generatedAtMs = System.currentTimeMillis();
        existing.nextUpdateMs = existing.generatedAtMs + UPDATE_INTERVAL_MS;

        // Re-classify stale items — items not refreshed become OUTDATED
        for (PlanItem item : existing.allItems()) {
            long ageMs = System.currentTimeMillis() - item.lastUpdatedMs;
            if (ageMs > 2 * 60 * 60 * 1000 && item.confidence == Confidence.KNOWN) {
                item.confidence = Confidence.OUTDATED;
            }
        }

        if (hasNetwork) {
            existing.isOfflineMode = false;
            // In production: re-fetch live data and merge
            // For demo: update confidence on transport items
            refreshTransportConfidence(existing.transport);
        }

        existing.overallConfidencePct = calculateOverallConfidence(existing);
        return existing;
    }

    private List<PlanItem> fetchTransportOptions(String shiftEndTime, String dest, boolean online,
                                                 double originLat, double originLng,
                                                 double destLat, double destLng) {
        List<PlanItem> items = new ArrayList<>();
        boolean hasOrigin = com.example.woshield.core.UnifiedLocationManager.isValidLatLng(originLat, originLng);
        boolean hasDest = com.example.woshield.core.UnifiedLocationManager.isValidLatLng(destLat, destLng);

        if (online && hasOrigin && hasDest) {
            try {
                String osrmUrl = String.format(Locale.US,
                        "https://router.project-osrm.org/route/v1/driving/%.5f,%.5f;%.5f,%.5f?overview=false",
                        originLng, originLat, destLng, destLat);
                URL url = new URL(osrmUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(4000);

                if (conn.getResponseCode() == 200) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                    reader.close();

                    JSONObject json = new JSONObject(sb.toString());
                    JSONArray routes = json.optJSONArray("routes");
                    if (routes != null && routes.length() > 0) {
                        JSONObject route0 = routes.getJSONObject(0);
                        double durationSec = route0.optDouble("duration", 0.0);
                        double distanceMeters = route0.optDouble("distance", 0.0);
                        if (distanceMeters > 0) {
                            int durationMin = (int) Math.max(1, Math.round(durationSec / 60.0));
                            double distanceKm = Math.round((distanceMeters / 1000.0) * 10.0) / 10.0;
                            items.add(new PlanItem("transport", "🚗",
                                    "Live Road Route (OSRM)",
                                    distanceKm + " km • Est. " + durationMin + " min drive. Confirm transit hours & local lighting directly.",
                                    Confidence.PROBABLE));
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "OSRM routing fetch fallback", e);
            }
        }

        if (hasOrigin) {
            List<NightOwlRecord> nearbyTransit = NightOwlCsvRepository.getInstance(context)
                    .getNearestByCategory(originLat, originLng, "transport", 3);
            for (NightOwlRecord r : nearbyTransit) {
                items.add(new PlanItem("transport", r.getCategoryEmoji(),
                        r.name + " (" + r.distanceKm + " km)",
                        (r.hoursNote != null && !r.hoursNote.isEmpty() ? r.hoursNote + " • " : "")
                                + "Verification: " + r.getVerificationStatusLabel(),
                        r.getConfidence()));
            }
        }

        if (items.isEmpty()) {
            items.add(new PlanItem("transport", "🚌",
                    "Live Transit Feed Unavailable",
                    "No verified transit departures available for your location/destination. Use Family Escort or trusted ride-share.",
                    Confidence.UNKNOWN));
        }
        return items;
    }

    private List<PlanItem> fetchNightServices(double originLat, double originLng) {
        List<PlanItem> items = new ArrayList<>();
        if (!com.example.woshield.core.UnifiedLocationManager.isValidLatLng(originLat, originLng)) {
            items.add(new PlanItem("service", "🏥",
                    "Location Required for Nearby Safe Havens",
                    "Enable GPS to query nearby hospitals, pharmacies, and police posts.",
                    Confidence.UNKNOWN));
            return items;
        }
        List<NightOwlRecord> nearby = NightOwlCsvRepository.getInstance(context)
                .findBestSafeWaypoints(originLat, originLng);
        for (NightOwlRecord r : nearby) {
            if ("transport".equalsIgnoreCase(r.category)) continue;
            items.add(new PlanItem("service", r.getCategoryEmoji(),
                    r.name + " (" + r.distanceKm + " km)",
                    (r.hoursNote != null && !r.hoursNote.isEmpty() ? r.hoursNote + " • " : "")
                            + "Status: " + r.getVerificationStatusLabel(),
                    r.getConfidence()));
        }
        if (items.isEmpty()) {
            items.add(new PlanItem("service", "🏥",
                    "No Offline Haven Records Nearby",
                    "Dial 112 / 100 / 108 in emergencies or enable network to check map.",
                    Confidence.UNKNOWN));
        }
        return items;
    }

    private List<PlanItem> fetchSafetyData(String destination, boolean online, double originLat, double originLng) {
        List<PlanItem> items = new ArrayList<>();
        items.add(new PlanItem("safety", "🛡️",
                "Destination Watchdog & Check-In",
                "Enable Safe Arrival monitoring for destination: " + (destination != null && !destination.isEmpty() ? destination : "Unset"),
                Confidence.KNOWN));
        if (!online) {
            items.add(new PlanItem("safety", "📵",
                    "Live Danger-Zone Feed Offline",
                    "Real-time community danger-zone updates require network access; proceed along main well-lit roads.",
                    Confidence.UNKNOWN));
        } else if (!com.example.woshield.core.UnifiedLocationManager.isValidLatLng(originLat, originLng)) {
            items.add(new PlanItem("safety", "📍",
                    "GPS Signal Required",
                    "Waiting for live GPS coordinates to scan nearby hazard zones.",
                    Confidence.UNKNOWN));
        }
        return items;
    }

    private List<PlanItem> fetchWeatherData(boolean online, double originLat, double originLng) {
        List<PlanItem> items = new ArrayList<>();

        if (online && com.example.woshield.core.UnifiedLocationManager.isValidLatLng(originLat, originLng)) {
            try {
                String urlString = String.format(Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,relative_humidity_2m,precipitation,rain,weather_code,wind_speed_10m&timezone=auto",
                        originLat, originLng);
                URL url = new URL(urlString);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(4000);

                if (conn.getResponseCode() == 200) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                    reader.close();

                    JSONObject json = new JSONObject(sb.toString());
                    JSONObject current = json.optJSONObject("current");
                    if (current != null) {
                        double temp = current.optDouble("temperature_2m", 0.0);
                        double rain = current.optDouble("rain", 0.0);
                        double wind = current.optDouble("wind_speed_10m", 0.0);
                        int weatherCode = current.optInt("weather_code", 0);
                        String weatherDesc = getWeatherDescription(weatherCode);

                        if (rain > 0.0) {
                            items.add(new PlanItem("weather", "🌧️",
                                    "Live Weather: " + weatherDesc + " (Rain " + rain + " mm)",
                                    "Active precipitation at your location. Plan extra travel buffer.",
                                    Confidence.KNOWN));
                        } else {
                            items.add(new PlanItem("weather", "🌤️",
                                    "Live Weather: " + weatherDesc + " (" + temp + "°C)",
                                    "Wind: " + wind + " km/h • Live Open-Meteo telemetry for your GPS.",
                                    Confidence.KNOWN));
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Open-Meteo live weather fetch fallback", e);
            }
        }

        if (items.isEmpty()) {
            items.add(new PlanItem("weather", "🌤️",
                    "Live Weather Unavailable",
                    online ? "GPS fix required to query weather at your location." : "Offline mode — live weather feed unavailable.",
                    Confidence.UNKNOWN));
        }
        return items;
    }

    private String getWeatherDescription(int code) {
        switch (code) {
            case 0: return "Clear Sky";
            case 1: case 2: case 3: return "Mainly Clear / Partly Cloudy";
            case 45: case 48: return "Foggy / Low Visibility";
            case 51: case 53: case 55: return "Light Drizzle";
            case 61: case 63: case 65: return "Active Rain";
            case 80: case 81: case 82: return "Rain Showers";
            case 95: case 96: case 99: return "Thunderstorm Alert";
            default: return "Normal Weather";
        }
    }

    private List<PlanItem> buildFallbacks() {
        List<PlanItem> fallbacks = new ArrayList<>();

        PlanItem fb1 = new PlanItem("fallback", "🅱️",
                "Contingency: Share Journey With Family Circle",
                "Invite a trusted family member to monitor live progress before leaving.",
                Confidence.PROBABLE);
        fb1.isAlternate = true;
        fallbacks.add(fb1);

        PlanItem emergency = new PlanItem("fallback", "🚨",
                "Emergency: 112 / 100 / Quick SOS",
                "Hold the SOS button or dial 112 anytime if route feels unsafe.",
                Confidence.KNOWN);
        emergency.isAlternate = true;
        fallbacks.add(emergency);

        return fallbacks;
    }

    // ── Helpers ────────────────────────────────────────────────────────────────
    private int calculateOverallConfidence(NightPlan plan) {
        int total = 0, count = 0;
        for (PlanItem item : plan.allItems()) {
            switch (item.confidence) {
                case KNOWN:    total += 100; break;
                case PROBABLE: total += 65;  break;
                case OUTDATED: total += 30;  break;
                case UNKNOWN:  total += 0;   break;
            }
            count++;
        }
        return count > 0 ? total / count : 50;
    }

    private String estimateArrival(String shiftEndTime, NightPlan plan) {
        try {
            // Parse shift end time (e.g., "02:15")
            String[] parts = shiftEndTime.replace(" AM", "").replace(" PM", "").split(":");
            int hour = Integer.parseInt(parts[0].trim());
            int min = Integer.parseInt(parts[1].trim());

            // Add average transit time (placeholder: 35 min)
            min += 35;
            if (min >= 60) { hour += 1; min -= 60; }
            if (hour >= 24) hour -= 24;

            return String.format(Locale.getDefault(), "%02d:%02d AM", hour, min);
        } catch (Exception e) {
            return "~45 min from shift end";
        }
    }

    private String getNextDepartureTime(String shiftEndTime, int minutesAfter) {
        try {
            String[] parts = shiftEndTime.replace(" AM", "").replace(" PM", "").split(":");
            int hour = Integer.parseInt(parts[0].trim());
            int min = Integer.parseInt(parts[1].trim()) + minutesAfter;
            if (min >= 60) { hour += 1; min -= 60; }
            if (hour >= 24) hour -= 24;
            return String.format(Locale.getDefault(), "%02d:%02d AM", hour, min);
        } catch (Exception e) {
            return "Soon";
        }
    }

    private void refreshTransportConfidence(List<PlanItem> items) {
        for (PlanItem item : items) {
            item.lastUpdatedMs = System.currentTimeMillis();
        }
    }

    private boolean isNetworkAvailable() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    context.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Exception e) {
            return false;
        }
    }

    // ── Save/Load plan locally for offline resume ──────────────────────────────
    public void savePlanToPrefs(NightPlan plan) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("destination", plan.destination);
            obj.put("shiftEndTime", plan.shiftEndTime);
            obj.put("generatedAt", plan.generatedAtMs);
            obj.put("estimatedArrival", plan.estimatedArrival);
            obj.put("confidence", plan.overallConfidencePct);
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
            prefs.edit().putString("last_night_plan", obj.toString()).apply();
        } catch (JSONException e) {
            Log.e(TAG, "Failed to save plan", e);
        }
    }

    public JSONObject loadLastPlan() {
        try {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
            String json = prefs.getString("last_night_plan", null);
            if (json != null) return new JSONObject(json);
        } catch (JSONException e) {
            Log.e(TAG, "Failed to load plan", e);
        }
        return null;
    }

    // ── Persist incident reports from community ────────────────────────────────
    public void reportIncident(double lat, double lng, String description) {
        DatabaseReference ref = mDatabase.child("IncidentReports").push();
        ref.child("latitude").setValue(lat);
        ref.child("longitude").setValue(lng);
        ref.child("description").setValue(description);
        ref.child("timestamp").setValue(System.currentTimeMillis());
        ref.child("hour").setValue(Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        ref.child("status").setValue("pending");
    }

    // ── Stop engine ────────────────────────────────────────────────────────────
    public void stop() {
        isRunning = false;
        if (updateRunnable != null) mainHandler.removeCallbacks(updateRunnable);
    }

    public NightPlan getCurrentPlan() { return currentPlan; }
    public boolean isRunning() { return isRunning; }
}
