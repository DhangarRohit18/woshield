package com.example.woshield;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.woshield.core.AppExecutors;
import com.example.woshield.core.ServiceLocator;
import com.example.woshield.core.UnifiedLocationManager;
import com.example.woshield.data.local.PendingEmergencyEventEntity;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Displays authenticated user's own emergency dispatch history (combining durable Room outbox
 * status with Cloud Firestore alerts).
 */
public class SOSLogActivity extends AppCompatActivity {

    private RecyclerView recyclerView;
    private SOSLogAdapter adapter;
    private final List<SOSLog> logList = new ArrayList<>();
    private final Map<String, SOSLog> mergedById = new LinkedHashMap<>();
    private ListenerRegistration logsRegistration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!SessionManager.isAuthenticated(this)) {
            Toast.makeText(this, "Sign in required to view SOS history.", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        setContentView(R.layout.activity_sos_logs);

        recyclerView = findViewById(R.id.rvSosLogs);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        adapter = new SOSLogAdapter(logList, log -> {
            if (!UnifiedLocationManager.isValidLatLng(log.latitude, log.longitude)) {
                Toast.makeText(this, "GPS coordinates were unavailable for this alert", Toast.LENGTH_SHORT).show();
                return;
            }
            String uri = "https://maps.google.com/maps?q=" + log.latitude + "," + log.longitude;
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
            startActivity(intent);
        });
        recyclerView.setAdapter(adapter);

        String uid = ServiceLocator.getInstance(this).getSessionManager().getActiveUid();
        boolean isAdmin = ServiceLocator.getInstance(this).getSessionManager().isAdmin();

        loadLocalOutboxHistory(uid, isAdmin);
        loadRemoteScopedLogs(uid);
    }

    private void loadLocalOutboxHistory(String uid, boolean isAdmin) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            List<PendingEmergencyEventEntity> localEvents =
                    ServiceLocator.getInstance(this)
                            .getEmergencyDispatcher()
                            .getRecentHistoryBlocking(isAdmin ? null : uid, 50);

            AppExecutors.getInstance().mainThread().execute(() -> {
                for (PendingEmergencyEventEntity e : localEvents) {
                    SOSLog item = new SOSLog(
                            String.valueOf(e.timestampMs),
                            e.triggerSource + " • SMS:" + e.smsDeliveryStatus + " • Cloud:" + e.cloudSyncStatus,
                            e.latitude,
                            e.longitude,
                            e.evidenceRef != null ? e.evidenceRef : ""
                    );
                    item.alertId = e.alertId;
                    item.id = e.alertId;
                    item.triggerSource = e.triggerSource;
                    item.reason = e.reason;
                    mergedById.put(e.alertId, item);
                }
                rebuildSortedList();
            });
        });
    }

    private void loadRemoteScopedLogs(String uid) {
        if (uid == null || uid.trim().isEmpty()) {
            return;
        }

        logsRegistration = FirebaseFirestore.getInstance()
                .collection("Users")
                .document(uid)
                .collection("alerts")
                .limit(50)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null || snapshot == null) return;
                    for (DocumentSnapshot ds : snapshot.getDocuments()) {
                        SOSLog log = null;
                        try {
                            log = ds.toObject(SOSLog.class);
                        } catch (RuntimeException ignored) {
                            Double lat = ds.getDouble("latitude");
                            Double lng = ds.getDouble("longitude");
                            Long tsEpoch = ds.getLong("timestampEpoch");
                            String reason = ds.getString("reason");
                            String src = ds.getString("triggerSource");
                            log = new SOSLog(
                                    String.valueOf(tsEpoch != null ? tsEpoch : System.currentTimeMillis()),
                                    (src != null ? src : "SOS") + (reason != null ? ": " + reason : ""),
                                    lat != null ? lat : 0.0,
                                    lng != null ? lng : 0.0,
                                    ds.getString("audioUrl") != null ? ds.getString("audioUrl") : ""
                            );
                            log.alertId = ds.getString("alertId");
                            log.triggerSource = src;
                            log.reason = reason;
                        }
                        if (log != null) {
                            String key = log.alertId != null ? log.alertId : ds.getId();
                            if (!mergedById.containsKey(key)) {
                                mergedById.put(key, log);
                            }
                        }
                    }
                    rebuildSortedList();
                });
    }

    private void rebuildSortedList() {
        logList.clear();
        logList.addAll(mergedById.values());
        Collections.sort(logList, (a, b) -> Long.compare(b.timestampEpoch, a.timestampEpoch));
        adapter.notifyDataSetChanged();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (logsRegistration != null) {
            logsRegistration.remove();
            logsRegistration = null;
        }
    }
}
