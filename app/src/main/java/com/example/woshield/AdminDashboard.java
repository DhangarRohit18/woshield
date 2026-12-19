package com.example.woshield;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;

import com.google.firebase.auth.FirebaseAuth;

public class AdminDashboard extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!SessionManager.isAuthenticated(this)
                || !SessionManager.ROLE_ADMIN.equalsIgnoreCase(SessionManager.getUserRole(this))) {
            Toast.makeText(this, "Administrator authorization required.", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_admin_dashboard);

        CardView cardDangerZones = findViewById(R.id.cardViewReports);
        CardView cardEmergencyLogs = findViewById(R.id.cardViewEmergencyLogs);
        CardView cardAnalytics = findViewById(R.id.cardViewAnalytics);
        CardView cardBroadcast = findViewById(R.id.cardViewBroadcast);
        Button btnLogout = findViewById(R.id.btnLogout);

        cardDangerZones.setOnClickListener(v -> {
            startActivity(new Intent(AdminDashboard.this, DangerZoneApprovalActivity.class));
        });

        cardEmergencyLogs.setOnClickListener(v -> {
            startActivity(new Intent(AdminDashboard.this, SOSLogActivity.class));
        });

        cardAnalytics.setOnClickListener(v -> {
            Toast.makeText(this, "Analytics view available inside Danger Zone Review", Toast.LENGTH_SHORT).show();
        });

        cardBroadcast.setOnClickListener(v -> {
            Toast.makeText(this, "Platform safety advisories active", Toast.LENGTH_SHORT).show();
        });

        btnLogout.setOnClickListener(v -> new androidx.appcompat.app.AlertDialog.Builder(AdminDashboard.this)
                .setTitle("Log out of WoShield?")
                .setMessage("You will remain signed in automatically unless you log out.")
                .setPositiveButton("Log Out", (dialog, which) -> {
                    SessionManager.clearSession(AdminDashboard.this);
                    FirebaseAuth.getInstance().signOut();
                    Intent intent = new Intent(AdminDashboard.this, LoginActivity.class);
                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                })
                .setNegativeButton("Cancel", null)
                .show());
    }
}
