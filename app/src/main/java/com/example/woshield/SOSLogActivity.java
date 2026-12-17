package com.example.woshield;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.woshield.core.AppExecutors;
import com.example.woshield.core.ServiceLocator;
import com.example.woshield.core.UnifiedLocationManager;
import com.example.woshield.data.local.PendingEmergencyEventEntity;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Displays authenticated user's own emergency dispatch history (combining durable Room outbox
 * status with Firebase alerts) or platform emergency feed strictly for verified admins.
 */
public class SOSLogActivity extends AppCompatActivity {

    private RecyclerView recyclerView;
    private SOSLogAdapter adapter;
    private final List<SOSLog> logList = new ArrayList<>();
    private final Map<String, SOSLog> mergedById = new LinkedHashMap<>();
    private DatabaseReference ref;
    private ValueEventListener logsListener;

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
        loadRemoteScopedLogs(uid, isAdmin);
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

    private void loadRemoteScopedLogs(String uid, boolean isAdmin) {
        if (isAdmin) {
            ref = FirebaseDatabase.getInstance().getReference("emergencyAlerts");
        } else if (uid != null && !uid.trim().isEmpty()) {
            ref = FirebaseDatabase.getInstance().getReference("alerts").child(uid);
        } else {
            return;
        }

        logsListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                for (DataSnapshot ds : snapshot.getChildren()) {
                    SOSLog log = ds.getValue(SOSLog.class);
                    if (log != null) {
                        String key = log.alertId != null ? log.alertId : ds.getKey();
                        if (key != null && !mergedById.containsKey(key)) {
                            mergedById.put(key, log);
                        }
                    }
                }
                rebuildSortedList();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
            }
        };
        ref.limitToLast(50).addValueEventListener(logsListener);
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
        if (ref != null && logsListener != null) {
            ref.removeEventListener(logsListener);
        }
    }
}
