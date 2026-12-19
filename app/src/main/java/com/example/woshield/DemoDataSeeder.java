package com.example.woshield;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Authoritative Demo Data Seeder for Woshield.
 * Seeds synchronized, interconnected datasets centered on user coordinates:
 * 18°27'44.1"N 73°51'53.9"E (18.46225° N, 73.864972° E)
 * Across:
 * 1. User Safety Dashboard (HomePage, Routines, Safe Stops, Check-Ins, Privacy)
 * 2. Family Guardian Dashboard (Wards, Live Telemetry, Safety Circle Alerts)
 * 3. Admin Governance Dashboard (Danger Zone Approvals, Emergency Audit Logs)
 */
public class DemoDataSeeder {
    private static final String TAG = "DemoDataSeeder";

    public static final String DEMO_UID = "demo_woshield_user";
    public static final String PREF_DEMO_MODE = "woshield_demo_mode_active";

    // User's exact target coordinates: 18°27'44.1"N 73°51'53.9"E
    public static final double USER_LAT = 18.46225;
    public static final double USER_LON = 73.864972;

    public static boolean isDemoMode(Context context) {
        if (!BuildConfig.DEBUG || context == null) {
            return false;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getBoolean(PREF_DEMO_MODE, false);
    }

    public static void setDemoMode(Context context, boolean enabled) {
        if (!BuildConfig.DEBUG || context == null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putBoolean(PREF_DEMO_MODE, enabled).apply();
    }

    /**
     * Seeds all interconnected demo data into Firebase Realtime Database and local SharedPreferences.
     */
    public static void seedAll(Context context, boolean showToast, @Nullable Runnable onDone) {
        if (!BuildConfig.DEBUG) {
            if (onDone != null) onDone.run();
            return;
        }
        setDemoMode(context, true);

        // 1. Seed Local Emergency Contacts
        seedLocalEmergencyContacts(context);

        // 2. Determine target UIDs
        FirebaseAuth auth = FirebaseAuth.getInstance();
        FirebaseUser currentUser = auth.getCurrentUser();
        String activeUid = (currentUser != null) ? currentUser.getUid() : DEMO_UID;

        FirebaseFirestore firestore = FirebaseFirestore.getInstance();

        // Seed for active user and also standard demo user ID
        List<String> targetUids = new ArrayList<>();
        targetUids.add(activeUid);
        if (!activeUid.equals(DEMO_UID)) {
            targetUids.add(DEMO_UID);
        }

        for (String uid : targetUids) {
            seedUserData(firestore, uid);
            seedRoutines(firestore, uid);
            seedSafePlaces(firestore, uid);
            seedCheckIns(firestore, uid);
            seedSharingSessions(firestore, uid);
            seedFamilyWards(firestore, uid);
            seedFamilyAlerts(firestore, uid);
            seedSosLogs(firestore, uid);
        }

        // Global collections: LiveLocations & DangerZones
        seedWardLiveLocations(firestore);
        seedAdminDangerZones(firestore);

        Log.d(TAG, "All interconnected demo datasets seeded successfully at 18°27'44.1\"N 73°51'53.9\"E!");
        if (showToast) {
            Toast.makeText(context, "⚡ Interconnected demo dataset seeded at 18°27'44.1\"N 73°51'53.9\"E!", Toast.LENGTH_LONG).show();
        }

        if (onDone != null) {
            onDone.run();
        }
    }

    private static void seedLocalEmergencyContacts(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        try {
            JSONArray array = new JSONArray();

            JSONObject c1 = new JSONObject();
            c1.put("name", "Priya Sharma (Sister)");
            c1.put("number", "+919876543210");
            array.put(c1);

            JSONObject c2 = new JSONObject();
            c2.put("name", "Rajesh Sharma (Father)");
            c2.put("number", "+919876543211");
            array.put(c2);

            JSONObject c3 = new JSONObject();
            c3.put("name", "Women Helpline (National)");
            c3.put("number", "1091");
            array.put(c3);

            JSONObject c4 = new JSONObject();
            c4.put("name", "Police Emergency");
            c4.put("number", "100");
            array.put(c4);

            prefs.edit()
                    .putString("emergency_contacts", array.toString())
                    .putString("user_name", "Ananya Sharma")
                    .putString("user_phone", "+919876543210")
                    .apply();
        } catch (JSONException e) {
            Log.e(TAG, "Error saving demo emergency contacts", e);
        }
    }

    private static void seedUserData(FirebaseFirestore db, String uid) {
        Map<String, Object> userMap = new HashMap<>();
        userMap.put("name", "Ananya Sharma");
        userMap.put("email", "ananya.sharma@woshield.org");
        userMap.put("phone", "+919876543210");
        userMap.put("role", "user");
        userMap.put("safetyStatus", "SAFE");
        userMap.put("batteryPercent", 94);
        userMap.put("lastUpdated", System.currentTimeMillis());

        db.collection("Users").document(uid).set(userMap, SetOptions.merge());
    }

    private static void seedRoutines(FirebaseFirestore db, String uid) {
        CollectionReference routinesRef = db.collection("Users").document(uid).collection("routines");

        // Routine 1: Daily evening commute centered on user coordinates
        Routine r1 = new Routine(
                "routine_metro_commute",
                uid,
                "Evening Campus Commute",
                "COMMUTE",
                "Bharati Vidyapeeth Campus Gate",
                "Home Safe Haven (Bibwewadi)",
                "18:00",
                "19:30",
                18,
                0,
                19,
                30,
                Arrays.asList("MON", "TUE", "WED", "THU", "FRI"),
                90,
                true
        );

        // Routine 2: Morning neighborhood jog centered on user coordinates
        Routine r2 = new Routine(
                "routine_morning_walk",
                uid,
                "Morning Neighborhood Jog",
                "EXERCISE",
                "Home Safe Haven (Bibwewadi)",
                "Katraj Lake Green Belt",
                "06:30",
                "07:30",
                6,
                30,
                7,
                30,
                Arrays.asList("MON", "WED", "FRI", "SAT", "SUN"),
                60,
                true
        );

        routinesRef.document(r1.getId()).set(r1);
        routinesRef.document(r2.getId()).set(r2);
    }

    private static void seedSafePlaces(FirebaseFirestore db, String uid) {
        CollectionReference placesRef = db.collection("Users").document(uid).collection("safePlaces");

        // Primary Safe Place at EXACT coordinates: 18°27'44.1"N 73°51'53.9"E
        SafePlace p1 = new SafePlace(
                "safe_place_home",
                uid,
                "Home Safe Haven",
                "HOME",
                "Bibwewadi-Dhankawadi Road, Pune (18°27'44.1\"N 73°51'53.9\"E)",
                USER_LAT,
                USER_LON,
                true,
                "Primary Safe Haven. Family Contact: Rajesh Sharma (+919876543211)",
                true
        );

        // Academic safe point (~700m away)
        SafePlace p2 = new SafePlace(
                "safe_place_campus",
                uid,
                "Bharati Vidyapeeth Women Safety Cell",
                "UNIVERSITY",
                "Educational Complex, Dhankawadi, Pune",
                18.46780,
                73.86150,
                true,
                "Campus Security Helpdesk & Women Cell: 1091",
                true
        );

        // Police safe point (~900m away)
        SafePlace p3 = new SafePlace(
                "safe_place_metro",
                uid,
                "Katraj Police Helpdesk & Safety Post",
                "POLICE_STATION",
                "Katraj Transit Corridor, Pune-Satara Road, Pune",
                18.45520,
                73.86750,
                true,
                "24/7 Police Helpdesk: 100",
                true
        );

        placesRef.document(p1.getId()).set(p1);
        placesRef.document(p2.getId()).set(p2);
        placesRef.document(p3.getId()).set(p3);
    }

    private static void seedCheckIns(FirebaseFirestore db, String uid) {
        CollectionReference checkInsRef = db.collection("Users").document(uid).collection("checkIns");

        long now = System.currentTimeMillis();

        // Check-in right at user's coordinate corridor
        CheckIn c1 = new CheckIn(
                "checkin_demo_01",
                uid,
                "routine_metro_commute",
                "Evening Campus Commute",
                "",
                "Commute Checkpoint: Dhankawadi Corridor (18°27'44.1\"N 73°51'53.9\"E)",
                now + 20 * 60 * 1000L
        );
        c1.setStatus(CheckIn.STATUS_PENDING);
        c1.setLatitude(USER_LAT);
        c1.setLongitude(USER_LON);
        c1.setLocationAddress("Bibwewadi-Dhankawadi Road, Pune");

        CheckIn c2 = new CheckIn(
                "checkin_demo_02",
                uid,
                "routine_morning_walk",
                "Morning Neighborhood Jog",
                "",
                "Jogging Checkpoint: Katraj Lake Green Belt",
                now - 3 * 3600 * 1000L
        );
        c2.setStatus(CheckIn.STATUS_CONFIRMED_SAFE);
        c2.setRespondedAt(now - 3 * 3600 * 1000L - 10 * 60 * 1000L);
        c2.setLatitude(18.45750);
        c2.setLongitude(73.86220);

        checkInsRef.document(c1.getCheckInId()).set(c1);
        checkInsRef.document(c2.getCheckInId()).set(c2);
    }

    private static void seedSharingSessions(FirebaseFirestore db, String uid) {
        CollectionReference sessionsRef = db.collection("Users").document(uid).collection("sharing_sessions");

        long now = System.currentTimeMillis();

        SharingSession s1 = new SharingSession(
                "session_demo_priya",
                uid,
                "Commute Live Sharing with Priya",
                Collections.singletonList("ward_priya_sharma"),
                Collections.singletonList("Priya Sharma (Sister)"),
                now + 45 * 60 * 1000L
        );

        SharingSession s2 = new SharingSession(
                "session_demo_rajesh",
                uid,
                "Safeguard Monitoring with Rajesh",
                Collections.singletonList("ward_rajesh_sharma"),
                Collections.singletonList("Rajesh Sharma (Father)"),
                now + 24 * 3600 * 1000L
        );

        sessionsRef.document(s1.getSessionId()).set(s1);
        sessionsRef.document(s2.getSessionId()).set(s2);
    }

    private static void seedFamilyWards(FirebaseFirestore db, String uid) {
        CollectionReference wardsRef = db.collection("user_wards").document(uid).collection("wards");

        CirclePermissions perms = new CirclePermissions(true, true, true, true, true, true, true, 0);

        // Sister nearby on transit (~350m away)
        FamilyMember m1 = new FamilyMember(
                "ward_priya_sharma",
                "Priya Sharma (Sister)",
                "priya.sharma@woshield.org",
                "+919876543210",
                perms
        );
        m1.setRelationship("Sister");
        m1.setSafetyStatus(FamilyMember.STATUS_SAFE);
        m1.setStatusDetails("In Transit - Pune-Satara Road");
        m1.setLatitude(18.46080);
        m1.setLongitude(73.86310);
        m1.setLocationAddress("Pune-Satara Road, Dhankawadi, Pune");
        m1.setLocationTimestamp(System.currentTimeMillis());
        m1.setSharingActive(true);

        // Father near transit hub (~900m away)
        FamilyMember m2 = new FamilyMember(
                "ward_rajesh_sharma",
                "Rajesh Sharma (Father)",
                "rajesh.sharma@woshield.org",
                "+919876543211",
                perms
        );
        m2.setRelationship("Father");
        m2.setSafetyStatus(FamilyMember.STATUS_SAFE);
        m2.setStatusDetails("Near Katraj Transit Corridor");
        m2.setLatitude(18.45520);
        m2.setLongitude(73.86750);
        m2.setLocationAddress("Katraj Transit Corridor, Pune");
        m2.setLocationTimestamp(System.currentTimeMillis() - 180000L);
        m2.setSharingActive(true);

        // Mother at Home with user (EXACT coordinates)
        FamilyMember m3 = new FamilyMember(
                "ward_sunita_sharma",
                "Sunita Sharma (Mother)",
                "sunita.sharma@woshield.org",
                "+919876543212",
                perms
        );
        m3.setRelationship("Mother");
        m3.setSafetyStatus(FamilyMember.STATUS_SAFE);
        m3.setStatusDetails("At Verified Safe Haven: Home");
        m3.setLatitude(USER_LAT);
        m3.setLongitude(USER_LON);
        m3.setLocationAddress("Home Safe Haven, Bibwewadi-Dhankawadi, Pune");
        m3.setLocationTimestamp(System.currentTimeMillis() - 600000L);
        m3.setSharingActive(true);

        wardsRef.document(m1.getUid()).set(m1);
        wardsRef.document(m2.getUid()).set(m2);
        wardsRef.document(m3.getUid()).set(m3);
    }

    private static void seedWardLiveLocations(FirebaseFirestore db) {
        CollectionReference locRef = db.collection("LiveLocations");

        Map<String, Object> l1 = new HashMap<>();
        l1.put("latitude", 18.46080);
        l1.put("longitude", 73.86310);
        l1.put("address", "Pune-Satara Road, Dhankawadi, Pune");
        l1.put("batteryPercent", 92);
        l1.put("batteryLevel", 92);
        l1.put("speed", 0.0);
        l1.put("timestamp", System.currentTimeMillis());

        Map<String, Object> l2 = new HashMap<>();
        l2.put("latitude", 18.45520);
        l2.put("longitude", 73.86750);
        l2.put("address", "Katraj Transit Corridor, Pune");
        l2.put("batteryPercent", 78);
        l2.put("batteryLevel", 78);
        l2.put("speed", 18.2);
        l2.put("timestamp", System.currentTimeMillis() - 180000L);

        Map<String, Object> l3 = new HashMap<>();
        l3.put("latitude", USER_LAT);
        l3.put("longitude", USER_LON);
        l3.put("address", "Home Safe Haven, Bibwewadi-Dhankawadi, Pune");
        l3.put("batteryPercent", 64);
        l3.put("batteryLevel", 64);
        l3.put("speed", 0.0);
        l3.put("timestamp", System.currentTimeMillis() - 600000L);

        locRef.document("ward_priya_sharma").set(l1);
        locRef.document("ward_rajesh_sharma").set(l2);
        locRef.document("ward_sunita_sharma").set(l3);
    }

    private static void seedFamilyAlerts(FirebaseFirestore db, String uid) {
        CollectionReference alertsRef = db.collection("Users").document(uid).collection("alerts");

        FamilyAlert fa1 = new FamilyAlert(
                "fa_01",
                "ward_priya_sharma",
                "Priya Sharma",
                FamilyAlert.TYPE_ROUTINE_ARRIVAL,
                "Priya confirmed Safe Check-In on Dhankawadi Corridor.",
                18.46080,
                73.86310,
                ""
        );

        FamilyAlert fa2 = new FamilyAlert(
                "fa_02",
                "ward_sunita_sharma",
                "Sunita Sharma",
                FamilyAlert.TYPE_ROUTINE_ARRIVAL,
                "Sunita arrived at Verified Safe Haven: Home.",
                USER_LAT,
                USER_LON,
                ""
        );

        alertsRef.document(fa1.getAlertId()).set(fa1);
        alertsRef.document(fa2.getAlertId()).set(fa2);
    }

    private static void seedSosLogs(FirebaseFirestore db, String uid) {
        SOSLog log1 = new SOSLog(
                String.valueOf(System.currentTimeMillis() - 15 * 60 * 1000L),
                "Routine Checkpoint Completed Safely (18°27'44.1\"N 73°51'53.9\"E)",
                USER_LAT,
                USER_LON,
                ""
        );
        log1.userId = uid;

        SOSLog log2 = new SOSLog(
                String.valueOf(System.currentTimeMillis() - 24 * 3600 * 1000L),
                "Quick SOS Triggered & Acknowledged by Circle",
                18.46080,
                73.86310,
                ""
        );
        log2.userId = uid;

        db.collection("Users").document(uid).collection("alerts").document("demo_sos_1").set(log1);
        db.collection("Users").document(uid).collection("alerts").document("demo_sos_2").set(log2);

        Map<String, Object> eLog1 = new HashMap<>();
        eLog1.put("ownerUid", uid);
        eLog1.put("alertId", log1.alertId);
        eLog1.put("status", log1.status);
        eLog1.put("latitude", log1.latitude);
        eLog1.put("longitude", log1.longitude);
        eLog1.put("timestamp", log1.timestampEpoch);
        db.collection("emergency_logs").document("demo_elog_" + uid + "_1").set(eLog1);

        Map<String, Object> eLog2 = new HashMap<>();
        eLog2.put("ownerUid", uid);
        eLog2.put("alertId", log2.alertId);
        eLog2.put("status", log2.status);
        eLog2.put("latitude", log2.latitude);
        eLog2.put("longitude", log2.longitude);
        eLog2.put("timestamp", log2.timestampEpoch);
        db.collection("emergency_logs").document("demo_elog_" + uid + "_2").set(eLog2);
    }

    private static void seedAdminDangerZones(FirebaseFirestore db) {
        CollectionReference dzRef = db.collection("DangerZones");

        // Danger Zone 1: ~250m from user's coordinates (Pending Review)
        Dataholder dz1 = new Dataholder(
                "ananya.sharma@woshield.org",
                "Unlit pedestrian alley near Bibwewadi-Dhankawadi link road",
                "Broken streetlights creating dark blindspot between 7:30 PM - 6 AM. Commuters report safety vulnerability.",
                18.46390,
                73.86610
        );
        dz1.setStatus("pending");

        // Danger Zone 2: ~600m from user's coordinates (Pending Review)
        Dataholder dz2 = new Dataholder(
                "priya.sharma@woshield.org",
                "Isolated bus bay behind Dhankawadi service road",
                "Deserted after 8:30 PM with zero security lighting. Recommend emergency police booth and high-mast lights.",
                18.45820,
                73.86290
        );
        dz2.setStatus("pending");

        // Danger Zone 3: ~1.1km from user's coordinates (Approved Safe/Patrolled Zone)
        Dataholder dz3 = new Dataholder(
                "citizen.alert@woshield.org",
                "Katraj Chowk Transit Hub",
                "Police checkpoint established with 24/7 high-intensity illumination and women safety help desk.",
                18.45380,
                73.86710
        );
        dz3.setStatus("approved");

        dzRef.document("zone_demo_01").set(dz1);
        dzRef.document("zone_demo_02").set(dz2);
        dzRef.document("zone_demo_03").set(dz3);
    }

    /**
     * Ensures authentication (via existing session or anonymous sign-in), seeds data, and opens target activity.
     */
    public static void prepareAndLaunch(@NonNull Activity activity, @NonNull Class<?> targetActivityClass) {
        setDemoMode(activity, true);
        FirebaseAuth auth = FirebaseAuth.getInstance();

        if (auth.getCurrentUser() != null) {
            seedAll(activity, false, () -> {
                activity.startActivity(new Intent(activity, targetActivityClass));
            });
        } else {
            // Attempt anonymous authentication to provide valid non-null FirebaseUser
            auth.signInAnonymously()
                    .addOnCompleteListener(task -> {
                        seedAll(activity, false, () -> {
                            activity.startActivity(new Intent(activity, targetActivityClass));
                        });
                    });
        }
    }
}
