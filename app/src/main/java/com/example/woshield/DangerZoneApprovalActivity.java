package com.example.woshield;

import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.woshield.admin.AdminModerationService;
import com.example.woshield.core.ResultCallback;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Admin-restricted danger zone and community report moderation screen.
 */
public class DangerZoneApprovalActivity extends AppCompatActivity {

    private RecyclerView recyclerView;
    private DangerZoneAdapter adapter;
    private final List<Dataholder> list = new ArrayList<>();
    private final List<String> keys = new ArrayList<>();
    private DatabaseReference ref;
    private ValueEventListener zonesListener;
    private AdminModerationService moderationService;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        moderationService = new AdminModerationService(this);
        if (!moderationService.isAuthorizedAdmin()) {
            Toast.makeText(this, "Administrator authorization required.", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        setContentView(R.layout.activity_danger_zone_approval);

        recyclerView = findViewById(R.id.rvDangerZones);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        ref = FirebaseDatabase.getInstance().getReference("DangerZones");

        adapter = new DangerZoneAdapter(list, keys, new DangerZoneAdapter.OnActionClickListener() {
            @Override
            public void onApprove(String key) {
                moderationService.moderateDangerZone(key, true, new ResultCallback<Void>() {
                    @Override
                    public void onSuccess(Void result) {
                        Toast.makeText(DangerZoneApprovalActivity.this, "Zone Approved", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        Toast.makeText(DangerZoneApprovalActivity.this, errorMessage, Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override
            public void onReject(String key) {
                moderationService.moderateDangerZone(key, false, new ResultCallback<Void>() {
                    @Override
                    public void onSuccess(Void result) {
                        Toast.makeText(DangerZoneApprovalActivity.this, "Report Rejected", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        Toast.makeText(DangerZoneApprovalActivity.this, errorMessage, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });

        recyclerView.setAdapter(adapter);

        zonesListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                list.clear();
                keys.clear();

                for (DataSnapshot ds : snapshot.getChildren()) {
                    Dataholder d = ds.getValue(Dataholder.class);
                    if (d != null && "pending".equals(d.getStatus())) {
                        list.add(d);
                        keys.add(ds.getKey());
                    }
                }
                Collections.reverse(list);
                Collections.reverse(keys);
                adapter.notifyDataSetChanged();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Toast.makeText(DangerZoneApprovalActivity.this, "Failed loading queue", Toast.LENGTH_SHORT).show();
            }
        };
        ref.limitToLast(100).addValueEventListener(zonesListener);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ref != null && zonesListener != null) {
            ref.removeEventListener(zonesListener);
        }
    }
}
