package com.example.woshield;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.telephony.SmsManager;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class LoginActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST_CODE = 123;
    private EditText etEmail, etPassword;
    private Button btnLogin, btnOfflineSos;
    private TextView tvForgotPassword, tvRegister;
    private FirebaseAuth mAuth;
    private FirebaseFirestore firestore;
    private FusedLocationProviderClient fusedLocationClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (SessionManager.isAuthenticated(this)) {
            startActivity(SessionManager.createLandingIntent(this));
            finish();
            return;
        }

        setContentView(R.layout.activity_login);

        etEmail = findViewById(R.id.etEmail);
        etPassword = findViewById(R.id.etPassword);
        btnLogin = findViewById(R.id.btnLogin);
        btnOfflineSos = findViewById(R.id.btnOfflineSos);
        tvForgotPassword = findViewById(R.id.tvForgotPassword);
        tvRegister = findViewById(R.id.registerText);

        mAuth = FirebaseAuth.getInstance();
        firestore = FirebaseFirestore.getInstance();
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        btnLogin.setOnClickListener(v -> loginUser());
        tvForgotPassword.setOnClickListener(v -> resetPassword());
        tvRegister.setOnClickListener(v -> goToSignup(v));

        btnOfflineSos.setOnClickListener(v -> handleOfflineSos());

        View btnSeedDemoData = findViewById(R.id.btnSeedDemoData);
        View cardNavUser = findViewById(R.id.cardNavUserDashboard);
        View cardNavFamily = findViewById(R.id.cardNavFamilyDashboard);
        View cardNavAdmin = findViewById(R.id.cardNavAdminDashboard);

        int demoVisibility = BuildConfig.DEBUG ? View.VISIBLE : View.GONE;
        if (btnSeedDemoData != null) {
            btnSeedDemoData.setVisibility(demoVisibility);
            if (BuildConfig.DEBUG) {
                btnSeedDemoData.setOnClickListener(v -> DemoDataSeeder.seedAll(this, true, null));
            }
        }
        if (cardNavUser != null) {
            cardNavUser.setVisibility(demoVisibility);
            if (BuildConfig.DEBUG) {
                cardNavUser.setOnClickListener(v -> DemoDataSeeder.prepareAndLaunch(this, HomePage.class));
            }
        }
        if (cardNavFamily != null) {
            cardNavFamily.setVisibility(demoVisibility);
            if (BuildConfig.DEBUG) {
                cardNavFamily.setOnClickListener(v -> DemoDataSeeder.prepareAndLaunch(this, FamilyDashboardActivity.class));
            }
        }
        if (cardNavAdmin != null) {
            cardNavAdmin.setVisibility(demoVisibility);
            if (BuildConfig.DEBUG) {
                cardNavAdmin.setOnClickListener(v -> DemoDataSeeder.prepareAndLaunch(this, AdminDashboard.class));
            }
        }
    }

    private void handleOfflineSos() {
        if (SmsHelper.hasSmsPermission(this)) {
            triggerOfflineSos();
        } else {
            requestPermissions();
        }
    }

    private void triggerOfflineSos() {
        List<String> contacts = SmsHelper.getSavedEmergencyNumbers(this);
        if (contacts.isEmpty()) {
            Toast.makeText(this, "No emergency contacts found locally! Sign in to add contacts.", Toast.LENGTH_LONG).show();
            return;
        }

        Toast.makeText(this, "Dispatching Offline SOS via EmergencyDispatcher...", Toast.LENGTH_SHORT).show();
        com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest req =
                com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest.quickSos(
                        "OFFLINE_LOCKSCREEN_SOS",
                        "Offline SOS triggered from Login Screen"
                );
        com.example.woshield.core.ServiceLocator.getInstance(this)
                .getEmergencyDispatcher()
                .dispatchEmergency(req, new com.example.woshield.emergency.EmergencyDispatchService.DispatchCallback() {
                    @Override
                    public void onDispatched(@NonNull com.example.woshield.emergency.EmergencyDispatchService.DispatchResult result) {
                        runOnUiThread(() -> {
                            if (result.smsPermissionMissing) {
                                Toast.makeText(LoginActivity.this, "SMS permission denied. Cannot send SOS.", Toast.LENGTH_SHORT).show();
                            } else if (result.noContactsSaved) {
                                Toast.makeText(LoginActivity.this, "No emergency contacts found locally!", Toast.LENGTH_LONG).show();
                            } else if (result.smsQueuedCount > 0) {
                                Toast.makeText(LoginActivity.this, "Offline SOS dispatched to " + result.smsQueuedCount + " contact(s)!", Toast.LENGTH_LONG).show();
                            } else {
                                Toast.makeText(LoginActivity.this, result.statusSummary, Toast.LENGTH_LONG).show();
                            }
                        });
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        runOnUiThread(() -> Toast.makeText(LoginActivity.this, "Failed to dispatch Offline SOS: " + errorMessage, Toast.LENGTH_LONG).show());
                    }
                });
    }

    private boolean checkPermissions() {
        return SmsHelper.hasSmsPermission(this) && EmergencyLocationHelper.hasLocationPermission(this);
    }

    private void requestPermissions() {
        List<String> needed = new ArrayList<>();
        if (!SmsHelper.hasSmsPermission(this)) {
            needed.add(Manifest.permission.SEND_SMS);
        }
        if (!EmergencyLocationHelper.hasLocationPermission(this)) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), PERMISSION_REQUEST_CODE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (SmsHelper.hasSmsPermission(this)) {
                triggerOfflineSos();
            } else {
                Toast.makeText(this, "SMS permission denied. Cannot send SOS.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void loginUser() {
        String email = etEmail.getText().toString().trim();
        String password = etPassword.getText().toString().trim();

        if (TextUtils.isEmpty(email)) { etEmail.setError("Email required"); return; }
        if (TextUtils.isEmpty(password)) { etPassword.setError("Password required"); return; }

        mAuth.signInWithEmailAndPassword(email, password)
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful()) {
                        Toast.makeText(this, "Login Successful!", Toast.LENGTH_SHORT).show();
                        checkUserRole();
                    } else {
                        Toast.makeText(this, "Login Failed: " + task.getException().getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void checkUserRole() {
        FirebaseUser user = mAuth.getCurrentUser();
        if (user != null) {
            String userUid = user.getUid();
            String userEmail = user.getEmail() != null ? user.getEmail() : "";
            firestore.collection("Users").document(userUid).get()
                    .addOnSuccessListener(snapshot -> {
                        if (snapshot != null && snapshot.exists()) {
                            String role = snapshot.getString("role");
                            if (SessionManager.ROLE_ADMIN.equalsIgnoreCase(role)) {
                                SessionManager.saveSession(LoginActivity.this, userUid, userEmail, SessionManager.ROLE_ADMIN, SessionManager.AUTH_FIREBASE);
                                startActivity(new Intent(LoginActivity.this, AdminDashboard.class));
                            } else {
                                SessionManager.saveSession(LoginActivity.this, userUid, userEmail, SessionManager.ROLE_USER, SessionManager.AUTH_FIREBASE);
                                startActivity(new Intent(LoginActivity.this, HomePage.class));
                            }
                            finish();
                        } else {
                            SessionManager.saveSession(LoginActivity.this, userUid, userEmail, SessionManager.ROLE_USER, SessionManager.AUTH_FIREBASE);
                            startActivity(new Intent(LoginActivity.this, HomePage.class));
                            finish();
                        }
                    })
                    .addOnFailureListener(e -> {
                        SessionManager.saveSession(
                                LoginActivity.this,
                                userUid,
                                userEmail,
                                SessionManager.getUserRole(LoginActivity.this),
                                SessionManager.AUTH_FIREBASE
                        );
                        Toast.makeText(LoginActivity.this, "Signed in (offline role cache)", Toast.LENGTH_SHORT).show();
                        Intent landing = SessionManager.createLandingIntent(LoginActivity.this);
                        landing.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                        startActivity(landing);
                        finish();
                    });
        }
    }

    private void resetPassword() {
        String email = etEmail.getText().toString().trim();
        if (TextUtils.isEmpty(email)) {
            Toast.makeText(this, "Enter email to reset password", Toast.LENGTH_SHORT).show();
            return;
        }
        mAuth.sendPasswordResetEmail(email)
                .addOnSuccessListener(aVoid -> Toast.makeText(this, "Reset link sent!", Toast.LENGTH_SHORT).show())
                .addOnFailureListener(e -> Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show());
    }

    public void goToSignup(View v) {
        startActivity(new Intent(this, SignupActivity.class));
    }
}
