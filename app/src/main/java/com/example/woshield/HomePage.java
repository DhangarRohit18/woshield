package com.example.woshield;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class HomePage extends AppCompatActivity {

    private static final String TAG = "HomePage";
    private static final int PERMISSIONS_REQUEST_CODE = 200;
    private static final int BACKGROUND_LOCATION_PERMISSION_CODE = 201;
    private static final long HOLD_THRESHOLD = 2000;

    // Header & User Views
    private TextView tvUserGreeting, tvUserEmail, tvRoleBadge;
    private MaterialCardView cardRoleBadge, btnHeaderProfile;
    private ImageView imgHeaderAvatar;

    // Safety Status Views
    private LinearLayout layoutStatusBadge;
    private ImageView imgStatusIcon;
    private TextView tvStatusTitle, tvStatusDescription, tvContactsCount;
    private SwitchMaterial switchService;

    // SOS Emergency Views
    private MaterialCardView btnEmergency;
    private TextView tvSosStatus;
    private ProgressBar progressSos;
    private boolean isSosProcessing = false;

    // Secondary & Admin Views
    private MaterialCardView btnAdminDashboard;
    private BottomNavigationView bottomNavigationView;
    private String activePendingCheckInId = null;
    private SafetyDecision latestSafetyDecision = null;

    // Handlers & State
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean isHolding = false;
    private boolean holdTriggered = false;
    private ObjectAnimator pulseAnimator;

    private MediaRecorder sosRecorder;
    private String sosAudioPath;
    private long recordingStartTime = 0;

    private FusedLocationProviderClient fusedLocationClient;
    private FirebaseFirestore firestore;
    private DocumentReference userRef;
    private ListenerRegistration userProfileRegistration;
    private FirebaseAuth mAuth;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mAuth = FirebaseAuth.getInstance();
        FirebaseUser currentUser = mAuth.getCurrentUser();
        String activeUid = SessionManager.resolveUid(this);
        if (activeUid == null || activeUid.trim().isEmpty()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_home_page);

        CloudinaryHelper.init(this);
        firestore = FirebaseFirestore.getInstance();
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        initViews();
        setupUserFirebaseListener(activeUid);
        setupViews();
        setupSOSButton();
        setupServiceSwitch();
        setupBottomNavigation();
        requestRequiredPermissions();

        checkInitialServiceState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateEmergencyContactsCount();
        updateSafetyStatusUI();
        checkActiveCheckInStatus();
        if (bottomNavigationView != null) {
            bottomNavigationView.setSelectedItemId(R.id.nav_home);
        }
    }

    private void initViews() {
        tvUserGreeting = findViewById(R.id.tv_user_greeting);
        tvUserEmail = findViewById(R.id.tv_user_email);
        tvRoleBadge = findViewById(R.id.tv_role_badge);
        cardRoleBadge = findViewById(R.id.card_role_badge);
        btnHeaderProfile = findViewById(R.id.btn_header_profile);
        imgHeaderAvatar = findViewById(R.id.img_header_avatar);

        layoutStatusBadge = findViewById(R.id.layout_status_badge);
        imgStatusIcon = findViewById(R.id.img_status_icon);
        tvStatusTitle = findViewById(R.id.tv_status_title);
        tvStatusDescription = findViewById(R.id.tv_status_description);
        tvContactsCount = findViewById(R.id.tv_contacts_count);
        switchService = findViewById(R.id.switch_background_service);

        btnEmergency = findViewById(R.id.btn_Emergency_send);
        tvSosStatus = findViewById(R.id.tv_sos_status);
        progressSos = findViewById(R.id.progress_sos);

        btnAdminDashboard = findViewById(R.id.btn_admin_dashboard);
        bottomNavigationView = findViewById(R.id.bottom_navigation);
    }

    private void setupUserFirebaseListener(String userId) {
        userRef = firestore.collection("Users").document(userId);
        userProfileRegistration = userRef.addSnapshotListener((snapshot, error) -> {
            if (error != null) {
                Log.w(TAG, "Failed to read user profile: " + error.getMessage());
                return;
            }
            if (!isFinishing() && !isDestroyed() && snapshot != null && snapshot.exists()) {
                String name = snapshot.getString("name");
                String email = snapshot.getString("email");
                String role = snapshot.getString("role");
                String photoUrl = snapshot.getString("profilePhotoUrl");

                if (name != null && !name.trim().isEmpty()) {
                    tvUserGreeting.setText("Hello, " + name.trim());
                } else if (email != null) {
                    String username = email.split("@")[0];
                    tvUserGreeting.setText("Hello, " + username);
                } else {
                    tvUserGreeting.setText("Welcome to Woshield");
                }

                if (email != null && !email.trim().isEmpty()) {
                    tvUserEmail.setText(email);
                } else {
                    tvUserEmail.setText("Connected to Woshield Shield Network");
                }

                if ("admin".equalsIgnoreCase(role)) {
                    tvRoleBadge.setText("ADMIN");
                    tvRoleBadge.setTextColor(ContextCompat.getColor(HomePage.this, R.color.status_warning));
                    cardRoleBadge.setCardBackgroundColor(ContextCompat.getColor(HomePage.this, R.color.status_warning_bg));
                    if (btnAdminDashboard != null) {
                        btnAdminDashboard.setVisibility(View.VISIBLE);
                    }
                } else {
                    tvRoleBadge.setText("PROTECTED");
                    tvRoleBadge.setTextColor(ContextCompat.getColor(HomePage.this, R.color.deep_purple));
                    cardRoleBadge.setCardBackgroundColor(ContextCompat.getColor(HomePage.this, R.color.light_lavender));
                    if (btnAdminDashboard != null) {
                        btnAdminDashboard.setVisibility(View.GONE);
                    }
                }

                if (photoUrl != null && !photoUrl.trim().isEmpty() && imgHeaderAvatar != null) {
                    Glide.with(HomePage.this)
                            .load(photoUrl)
                            .circleCrop()
                            .placeholder(R.drawable.profile_icon)
                            .into(imgHeaderAvatar);
                }
            }
        });
    }

    private void setupViews() {
        // Header profile shortcut
        if (btnHeaderProfile != null) {
            btnHeaderProfile.setOnClickListener(v -> startActivity(new Intent(this, ProfileActivity.class)));
        }

        // Manage circle text action
        View tvManageCircle = findViewById(R.id.tv_manage_circle);
        if (tvManageCircle != null) {
            tvManageCircle.setOnClickListener(v -> startActivity(new Intent(this, FamilyDashboardActivity.class)));
        }

        // Safety Intelligence Status Card
        View cardSafetyStatus = findViewById(R.id.card_safety_status);
        if (cardSafetyStatus != null) {
            cardSafetyStatus.setOnClickListener(v -> showSafetyIntelligenceDetailsDialog());
        }

        // Daily Routine & Safe Stops
        View btnDailyRoutine = findViewById(R.id.btn_daily_routine);
        if (btnDailyRoutine != null) {
            btnDailyRoutine.setOnClickListener(v -> startActivity(new Intent(this, RoutineActivity.class)));
        }
        View btnHomeOpenRoutines = findViewById(R.id.btn_home_open_routines);
        if (btnHomeOpenRoutines != null) {
            btnHomeOpenRoutines.setOnClickListener(v -> startActivity(new Intent(this, RoutineActivity.class)));
        }
        View btnHomeOpenSafeStops = findViewById(R.id.btn_home_open_safe_stops);
        if (btnHomeOpenSafeStops != null) {
            btnHomeOpenSafeStops.setOnClickListener(v -> startActivity(new Intent(this, SafeStopsActivity.class)));
        }

        // Smart Check-In & Safety Escalation
        View btnSmartCheckin = findViewById(R.id.btn_smart_checkin);
        if (btnSmartCheckin != null) {
            btnSmartCheckin.setOnClickListener(v -> {
                Intent intent = new Intent(this, SmartCheckInActivity.class);
                if (activePendingCheckInId != null) {
                    intent.putExtra(SmartCheckInActivity.EXTRA_CHECK_IN_ID, activePendingCheckInId);
                }
                startActivity(intent);
            });
        }

        // Primary Feature Cards
        findViewById(R.id.btn_security_suggestions).setOnClickListener(v -> startActivity(new Intent(this, SecuritySuggestionsActivity.class)));
        findViewById(R.id.btn_maps).setOnClickListener(v -> startActivity(new Intent(this, MapsActivity.class)));
        findViewById(R.id.btn_add_contacts).setOnClickListener(v -> startActivity(new Intent(this, EmergencyContactActivity.class)));
        
        View btnSosLogs = findViewById(R.id.btn_sos_logs);
        if (btnSosLogs != null) {
            btnSosLogs.setOnClickListener(v -> startActivity(new Intent(this, SOSLogActivity.class)));
        }

        // Secondary Assistance Tools
        findViewById(R.id.btn_buzzer).setOnClickListener(v -> startActivity(new Intent(this, BuzzerActivity.class)));
        findViewById(R.id.btn_fake_call).setOnClickListener(v -> startActivity(new Intent(this, FakeCallActivity.class)));
        findViewById(R.id.btn_voice_help).setOnClickListener(v -> startActivity(new Intent(this, VoiceHelp.class)));
        findViewById(R.id.btn_chatbot).setOnClickListener(v -> startActivity(new Intent(this, ChatBotActivity.class)));
        findViewById(R.id.btn_nearby_safe).setOnClickListener(v -> startActivity(new Intent(this, Nearby_Safe.class)));
        
        View btnWalkWithMe = findViewById(R.id.btn_walk_with_me);
        if (btnWalkWithMe != null) {
            btnWalkWithMe.setOnClickListener(v -> startActivity(new Intent(this, WalkWithMeActivity.class)));
        }

        findViewById(R.id.helpline).setOnClickListener(v -> startActivity(new Intent(this, Helpline.class)));
        
        View btnReportDanger = findViewById(R.id.btn_report_danger);
        if (btnReportDanger != null) {
            btnReportDanger.setOnClickListener(v -> startActivity(new Intent(this, BookActivity.class)));
        }

        if (btnAdminDashboard != null) {
            btnAdminDashboard.setOnClickListener(v -> startActivity(new Intent(this, AdminDashboard.class)));
        }

        // Profile and Logout Actions
        findViewById(R.id.btn_profile).setOnClickListener(v -> startActivity(new Intent(this, ProfileActivity.class)));
        findViewById(R.id.btn_logout).setOnClickListener(v -> confirmAndLogout());
    }

    private void confirmAndLogout() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Log out of WoShield?")
                .setMessage("You will remain signed in automatically unless you log out. Background voice/hardware safety monitoring will stop after logout.")
                .setPositiveButton("Log Out", (dialog, which) -> performLogout())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void performLogout() {
        stopSurakshaService();
        SessionManager.clearSession(this);
        mAuth.signOut();
        Intent intent = new Intent(this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void setupBottomNavigation() {
        if (bottomNavigationView == null) return;
        com.example.woshield.ui.components.BottomNavController.bind(
                this,
                bottomNavigationView,
                R.id.nav_home
        );
    }

    private void updateEmergencyContactsCount() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String contactsJson = prefs.getString("emergency_contacts", "[]");
        int count = 0;
        try {
            JSONArray array = new JSONArray(contactsJson);
            count = array.length();
        } catch (JSONException e) {
            Log.w(TAG, "Error parsing contacts json: " + e.getMessage());
        }

        if (tvContactsCount != null) {
            if (count == 0) {
                tvContactsCount.setText("No emergency contacts set — tap to add");
            } else if (count == 1) {
                tvContactsCount.setText("1 Emergency Contact Configured");
            } else {
                tvContactsCount.setText(count + " Emergency Contacts Configured");
            }
        }
    }

    private void updateSafetyStatusUI() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        boolean isEnabled = prefs.getBoolean("service_enabled", true);

        if (switchService != null) {
            switchService.setChecked(isEnabled);
        }

        SafetyDecisionRepository decisionRepo = new SafetyDecisionRepository();
        decisionRepo.getRecentDecision(new SafetyDecisionRepository.RepositoryCallback<SafetyDecision>() {
            @Override
            public void onSuccess(SafetyDecision decision) {
                if (isFinishing() || isDestroyed()) return;
                latestSafetyDecision = decision;
                applySafetyDecisionToUI(decision, isEnabled);
            }

            @Override
            public void onError(String errorMessage) {
                if (isFinishing() || isDestroyed()) return;
                applyDefaultSafetyStatus(isEnabled);
            }
        });
    }

    private void applySafetyDecisionToUI(SafetyDecision decision, boolean isEnabled) {
        if (decision == null || decision.isDismissed() || SafetyDecision.OUTCOME_NO_ACTION.equals(decision.getOutcome())) {
            applyDefaultSafetyStatus(isEnabled);
            return;
        }

        String outcome = decision.getOutcome();
        if (SafetyDecision.OUTCOME_EMERGENCY_ACTIVE.equals(outcome)) {
            if (layoutStatusBadge != null) {
                layoutStatusBadge.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_emergency_bg)));
            }
            if (imgStatusIcon != null) {
                imgStatusIcon.setImageResource(R.drawable.ic_emergency_sos);
                imgStatusIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_emergency)));
            }
            if (tvStatusTitle != null) {
                tvStatusTitle.setText("Emergency Active");
                tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_emergency));
            }
            if (tvStatusDescription != null) {
                tvStatusDescription.setText(decision.getExplanation() != null ? decision.getExplanation() : "Emergency alert actively escalating.");
            }
        } else if (SafetyDecision.OUTCOME_SAFETY_CHECK_RECOMMENDED.equals(outcome)) {
            if (layoutStatusBadge != null) {
                layoutStatusBadge.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_warning_bg)));
            }
            if (imgStatusIcon != null) {
                imgStatusIcon.setImageResource(R.drawable.ic_alert_triangle);
                imgStatusIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_warning)));
            }
            if (tvStatusTitle != null) {
                tvStatusTitle.setText("Safety Check Advised");
                tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_warning));
            }
            if (tvStatusDescription != null) {
                tvStatusDescription.setText(decision.getExplanation() != null ? decision.getExplanation() : "Safety variance detected. Tap for details.");
            }
        } else if (SafetyDecision.OUTCOME_MONITORING_UNCERTAIN.equals(outcome)) {
            if (layoutStatusBadge != null) {
                layoutStatusBadge.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.light_lavender)));
            }
            if (imgStatusIcon != null) {
                imgStatusIcon.setImageResource(R.drawable.ic_history);
                imgStatusIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.deep_purple)));
            }
            if (tvStatusTitle != null) {
                tvStatusTitle.setText("Sensor Uncertainty");
                tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.deep_purple));
            }
            if (tvStatusDescription != null) {
                tvStatusDescription.setText(decision.getExplanation() != null ? decision.getExplanation() : "GPS or connectivity uncertain.");
            }
        } else if (SafetyDecision.OUTCOME_ASSISTANCE_REQUESTED.equals(outcome)) {
            if (layoutStatusBadge != null) {
                layoutStatusBadge.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_warning_bg)));
            }
            if (imgStatusIcon != null) {
                imgStatusIcon.setImageResource(R.drawable.ic_assistance_hand);
                imgStatusIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_warning)));
            }
            if (tvStatusTitle != null) {
                tvStatusTitle.setText("Assistance Requested");
                tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_warning));
            }
            if (tvStatusDescription != null) {
                tvStatusDescription.setText(decision.getExplanation() != null ? decision.getExplanation() : "Assistance request is active.");
            }
        } else {
            applyDefaultSafetyStatus(isEnabled);
        }
    }

    private void applyDefaultSafetyStatus(boolean isEnabled) {
        if (isEnabled) {
            if (layoutStatusBadge != null) {
                layoutStatusBadge.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_safe_bg)));
            }
            if (imgStatusIcon != null) {
                imgStatusIcon.setImageResource(R.drawable.ic_check_circle);
                imgStatusIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_safe)));
            }
            if (tvStatusTitle != null) {
                tvStatusTitle.setText(R.string.monitoring_active);
                tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_safe));
            }
            if (tvStatusDescription != null) {
                tvStatusDescription.setText(R.string.monitoring_active_desc);
            }
        } else {
            if (layoutStatusBadge != null) {
                layoutStatusBadge.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_warning_bg)));
            }
            if (imgStatusIcon != null) {
                imgStatusIcon.setImageResource(R.drawable.ic_alert_triangle);
                imgStatusIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_warning)));
            }
            if (tvStatusTitle != null) {
                tvStatusTitle.setText(R.string.monitoring_inactive);
                tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_warning));
            }
            if (tvStatusDescription != null) {
                tvStatusDescription.setText(R.string.monitoring_inactive_desc);
            }
        }
    }

    private void showSafetyIntelligenceDetailsDialog() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle("AI Safety Intelligence");

        if (latestSafetyDecision != null && !latestSafetyDecision.isDismissed()) {
            StringBuilder msg = new StringBuilder();
            msg.append(latestSafetyDecision.getExplanation() != null ? latestSafetyDecision.getExplanation() : "All safety signals normal.")
               .append("\n\n")
               .append("• Decision: ").append(latestSafetyDecision.getOutcome())
               .append("\n• Rule: ").append(latestSafetyDecision.getTriggeringRule());

            if (latestSafetyDecision.getUncertaintyReason() != null) {
                msg.append("\n• Detail: ").append(latestSafetyDecision.getUncertaintyReason());
            }

            builder.setMessage(msg.toString());

            builder.setPositiveButton("I Am Safe", (dialog, which) -> {
                SafetyDecisionRepository repo = new SafetyDecisionRepository();
                repo.dismissDecision(latestSafetyDecision.getDecisionId(), new SafetyDecisionRepository.RepositoryCallback<Void>() {
                    @Override
                    public void onSuccess(Void result) {
                        Toast.makeText(HomePage.this, "Safety status confirmed.", Toast.LENGTH_SHORT).show();
                        updateSafetyStatusUI();
                    }

                    @Override
                    public void onError(String errorMessage) {}
                });
            });

            builder.setNeutralButton("Smart Check-In", (dialog, which) -> {
                startActivity(new Intent(HomePage.this, SmartCheckInActivity.class));
            });
        } else {
            builder.setMessage("Your AI Safety Intelligence engine is actively monitoring scheduled routines, GPS corridor boundaries, background voice protection, and emergency signals.\n\nTap 'Voice & Hardware' to customize threat/bullied keywords or link an ESP32 pendant.");
            builder.setPositiveButton("OK", null);
            builder.setNeutralButton("Voice & Hardware", (dialog, which) -> showVoiceAndHardwareConfigDialog());
        }

        builder.setNegativeButton("Close", null);
        builder.show();
    }

    private void showVoiceAndHardwareConfigDialog() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        com.example.woshield.voice.VoiceProtectionConfig cfg =
                com.example.woshield.voice.VoiceProtectionConfig.fromPreferences(this);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad / 2, pad, 0);

        android.widget.EditText etPhrases = new android.widget.EditText(this);
        etPhrases.setHint("Custom threat / bullied words (comma separated)");
        if (!cfg.getCustomEmergencyPhrases().isEmpty()) {
            etPhrases.setText(android.text.TextUtils.join(", ", cfg.getCustomEmergencyPhrases()));
        }
        container.addView(etPhrases);

        android.widget.EditText etHardwareUid = new android.widget.EditText(this);
        etHardwareUid.setHint("Optional ESP32 Anonymous UID from Serial Monitor");
        etHardwareUid.setText(prefs.getString(SurakshaService.PREF_PAIRED_HARDWARE_UID, ""));
        container.addView(etHardwareUid);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Voice Shield & ESP32 Link")
                .setMessage("Background Voice Shield automatically alerts saved emergency contacts when these threat or bullied words are detected.")
                .setView(container)
                .setPositiveButton("Save", (d, w) -> {
                    String rawPhrases = etPhrases.getText().toString();
                    java.util.List<String> list = new java.util.ArrayList<>();
                    for (String part : rawPhrases.split("[,|]")) {
                        if (part != null && !part.trim().isEmpty()) {
                            list.add(part.trim());
                        }
                    }
                    com.example.woshield.voice.VoiceProtectionConfig.saveCustomPhrases(this, list);

                    String hwUid = etHardwareUid.getText().toString().trim();
                    prefs.edit().putString(SurakshaService.PREF_PAIRED_HARDWARE_UID, hwUid).apply();

                    String myUid = SessionManager.resolveUid(this);
                    if (!hwUid.isEmpty() && myUid != null && !myUid.trim().isEmpty() && firestore != null) {
                        java.util.Map<String, Object> pairDoc = new java.util.HashMap<>();
                        pairDoc.put("pairedAt", System.currentTimeMillis());
                        firestore.collection("Users").document(myUid)
                                .collection("pairedHardware").document(hwUid)
                                .set(pairDoc);
                    }

                    if (prefs.getBoolean("service_enabled", true)) {
                        stopSurakshaService();
                        startSurakshaService();
                    }
                    Toast.makeText(this, "Voice keywords & hardware link updated", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void setupServiceSwitch() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        boolean isEnabled = prefs.getBoolean("service_enabled", true);
        if (switchService != null) {
            switchService.setChecked(isEnabled);
            switchService.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    prefs.edit().putBoolean("service_enabled", true).apply();
                    requestRequiredPermissions();
                    Toast.makeText(this, "Grant microphone permission to activate Voice Shield", Toast.LENGTH_SHORT).show();
                    updateSafetyStatusUI();
                    return;
                }
                prefs.edit().putBoolean("service_enabled", isChecked).apply();
                if (isChecked) {
                    startSurakshaService();
                    Toast.makeText(this, "Voice Shield Activated", Toast.LENGTH_SHORT).show();
                } else {
                    stopSurakshaService();
                    Toast.makeText(this, "Voice Shield Deactivated", Toast.LENGTH_SHORT).show();
                }
                updateSafetyStatusUI();
            });
        }
    }

    private void checkInitialServiceState() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (prefs.getBoolean("service_enabled", true)
                && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            startSurakshaService();
        }
    }

    private void startSurakshaService() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Log.i(TAG, "Deferring SurakshaService start until RECORD_AUDIO permission is granted");
            return;
        }
        try {
            Intent serviceIntent = new Intent(this, SurakshaService.class);
            ContextCompat.startForegroundService(this, serviceIntent);
        } catch (Exception e) {
            Log.w(TAG, "Unable to start SurakshaService: " + e.getMessage());
        }
    }

    private void stopSurakshaService() {
        Intent serviceIntent = new Intent(this, SurakshaService.class);
        stopService(serviceIntent);
    }

    private void setupSOSButton() {
        btnEmergency.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    if (isSosProcessing) {
                        Toast.makeText(this, "SOS Alert currently dispatching...", Toast.LENGTH_SHORT).show();
                        return true;
                    }
                    isHolding = true;
                    holdTriggered = false;
                    handler.postDelayed(holdRunnable, HOLD_THRESHOLD);
                    startPulseAnimation();
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    isHolding = false;
                    handler.removeCallbacks(holdRunnable);
                    stopPulseAnimation();

                    if (isSosProcessing) {
                        return true;
                    }

                    if (event.getAction() == MotionEvent.ACTION_UP) {
                        if (holdTriggered) {
                            stopSOSRecordingAndProcess();
                        } else {
                            // User clicked/tapped (less than 2 seconds)
                            startSOSProcess(null);
                        }
                    } else if (holdTriggered) {
                        // ACTION_CANCEL - if recording was started, still process evidence
                        stopSOSRecordingAndProcess();
                    } else {
                        tvSosStatus.setText(R.string.sos_tap_hold_hint);
                    }
                    return true;
            }
            return false;
        });
    }

    private final Runnable holdRunnable = new Runnable() {
        @Override
        public void run() {
            if (isHolding) {
                holdTriggered = true;
                startHighQualityRecording();
            }
        }
    };

    private void startHighQualityRecording() {
        File cacheDir = getExternalCacheDir();
        if (cacheDir == null) cacheDir = getCacheDir();
        sosAudioPath = cacheDir.getAbsolutePath() + "/sos_manual_" + System.currentTimeMillis() + ".m4a";
        sosRecorder = new MediaRecorder();
        sosRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
        sosRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        sosRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        sosRecorder.setAudioEncodingBitRate(128000);
        sosRecorder.setAudioSamplingRate(44100);
        sosRecorder.setOutputFile(sosAudioPath);

        try {
            sosRecorder.prepare();
            sosRecorder.start();
            recordingStartTime = System.currentTimeMillis();
            tvSosStatus.setText("🔴 RECORDING EVIDENCE...");
            Toast.makeText(this, "Recording Voice Evidence...", Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            Log.e(TAG, "Recording failed", e);
            sosRecorder = null;
            tvSosStatus.setText("Mic Error — Sending Quick Alert...");
            startSOSProcess(null);
        }
    }

    private void stopSOSRecordingAndProcess() {
        String capturedPath = null;
        if (sosRecorder != null) {
            try {
                if (System.currentTimeMillis() - recordingStartTime > 1000) {
                    sosRecorder.stop();
                    capturedPath = sosAudioPath;
                } else {
                    deleteFailedRecording();
                }
            } catch (RuntimeException e) {
                Log.e(TAG, "Stop failed", e);
                deleteFailedRecording();
            } finally {
                sosRecorder.release();
                sosRecorder = null;
            }
        }
        // Always dispatch SOS immediately; never block on evidence upload
        startSOSProcess(capturedPath);
    }

    private void startSOSProcess(String optionalAudioPath) {
        if (isSosProcessing) {
            return;
        }
        isSosProcessing = true;
        runOnUiThread(() -> {
            if (progressSos != null) progressSos.setVisibility(View.VISIBLE);
            tvSosStatus.setText("Dispatching Emergency SOS...");
        });

        com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest request =
                new com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest(
                        optionalAudioPath != null ? "MANUAL_HOLD_SOS" : "MANUAL_QUICK_SOS",
                        optionalAudioPath != null ? "Manual Hold SOS (Audio Evidence Captured)" : "Quick SOS Triggered",
                        activePendingCheckInId,
                        optionalAudioPath,
                        0.0,
                        0.0,
                        0f,
                        false,
                        true
                );

        com.example.woshield.core.ServiceLocator.getInstance(this)
                .getEmergencyDispatcher()
                .dispatchEmergency(request, new com.example.woshield.emergency.EmergencyDispatchService.DispatchCallback() {
                    @Override
                    public void onDispatched(@NonNull com.example.woshield.emergency.EmergencyDispatchService.DispatchResult result) {
                        if (optionalAudioPath != null) {
                            uploadEvidenceAsyncAfterSos(optionalAudioPath, result.alertId);
                        }
                        runOnUiThread(() -> {
                            if (progressSos != null) progressSos.setVisibility(View.GONE);
                            if (result.duplicateSuppressed) {
                                tvSosStatus.setText("SOS Already Dispatched");
                            } else {
                                tvSosStatus.setText("✅ SOS ALERT DISPATCHED");
                                Toast.makeText(HomePage.this, result.statusSummary, Toast.LENGTH_LONG).show();
                            }
                            handler.postDelayed(() -> {
                                isSosProcessing = false;
                                if (!isFinishing() && !isDestroyed()) {
                                    tvSosStatus.setText(R.string.sos_tap_hold_hint);
                                }
                            }, 4000);
                        });
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        runOnUiThread(() -> {
                            if (progressSos != null) progressSos.setVisibility(View.GONE);
                            isSosProcessing = false;
                            tvSosStatus.setText(R.string.sos_tap_hold_hint);
                            Toast.makeText(HomePage.this, "SOS Warning: " + errorMessage, Toast.LENGTH_LONG).show();
                        });
                    }
                });
    }

    private void uploadEvidenceAsyncAfterSos(String audioPath, String alertId) {
        if (audioPath == null || audioPath.trim().isEmpty()) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (!prefs.getBoolean("evidence_upload_consent", true)) {
            return;
        }
        CloudinaryHelper.uploadAudio(audioPath, new CloudinaryHelper.UploadResponse() {
            @Override
            public void onSuccess(String url) {
                FirebaseUser currentUser = mAuth.getCurrentUser();
                if (currentUser != null && alertId != null) {
                    firestore.collection("emergencyAlerts").document(alertId)
                            .update("evidenceRef", url);
                    firestore.collection("Users").document(currentUser.getUid())
                            .collection("alerts").document(alertId)
                            .update("audioUrl", url);
                }
            }

            @Override
            public void onError(String error) {
                Log.w(TAG, "Post-SOS async audio upload skipped/failed: " + error);
            }
        });
    }

    private void deleteFailedRecording() {
        if (sosAudioPath != null) {
            File file = new File(sosAudioPath);
            if (file.exists()) {
                file.delete();
            }
        }
    }

    private void startPulseAnimation() {
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(btnEmergency,
                PropertyValuesHolder.ofFloat("scaleX", 1.05f),
                PropertyValuesHolder.ofFloat("scaleY", 1.05f));
        pulseAnimator.setDuration(350);
        pulseAnimator.setRepeatCount(ObjectAnimator.INFINITE);
        pulseAnimator.setRepeatMode(ObjectAnimator.REVERSE);
        pulseAnimator.start();
    }

    private void stopPulseAnimation() {
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
            btnEmergency.setScaleX(1f);
            btnEmergency.setScaleY(1f);
        }
    }

    private void requestRequiredPermissions() {
        List<String> permissions = new ArrayList<>();
        permissions.add(Manifest.permission.RECORD_AUDIO);
        permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
        permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        permissions.add(Manifest.permission.SEND_SMS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            permissions.add(Manifest.permission.FOREGROUND_SERVICE);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }

        List<String> listPermissionsNeeded = new ArrayList<>();
        for (String permission : permissions) {
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                listPermissionsNeeded.add(permission);
            }
        }

        if (!listPermissionsNeeded.isEmpty()) {
            ActivityCompat.requestPermissions(this, listPermissionsNeeded.toArray(new String[0]), PERMISSIONS_REQUEST_CODE);
        } else {
            requestBackgroundLocationPermission();
        }
    }

    private void requestBackgroundLocationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, BACKGROUND_LOCATION_PERMISSION_CODE);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSIONS_REQUEST_CODE) {
            if (PreferenceManager.getDefaultSharedPreferences(this).getBoolean("service_enabled", true)) {
                startSurakshaService();
            }
            requestBackgroundLocationPermission();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.home_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_logout) {
            confirmAndLogout();
            return true;
        } else if (id == R.id.action_profile) {
            startActivity(new Intent(this, ProfileActivity.class));
            return true;
        } else if (id == R.id.action_family_dashboard) {
            startActivity(new Intent(this, FamilyDashboardActivity.class));
            return true;
        } else if (id == R.id.action_privacy_center) {
            startActivity(new Intent(this, PrivacyCenterActivity.class));
            return true;
        } else if (id == R.id.action_emergency_contact) {
            startActivity(new Intent(this, EmergencyContactActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }


    private void checkActiveCheckInStatus() {
        CheckInRepository checkInRepo = new CheckInRepository();
        checkInRepo.getPendingCheckIn(new CheckInRepository.RepositoryCallback<CheckIn>() {
            @Override
            public void onSuccess(CheckIn checkIn) {
                View layoutPending = findViewById(R.id.layout_home_pending_checkin);
                TextView tvPendingText = findViewById(R.id.tv_home_pending_checkin_text);
                TextView badgeStatus = findViewById(R.id.badge_home_checkin_status);

                if (checkIn != null && !checkIn.isExpired()) {
                    activePendingCheckInId = checkIn.getCheckInId();
                    if (layoutPending != null) layoutPending.setVisibility(View.VISIBLE);
                    if (tvPendingText != null) {
                        tvPendingText.setText("Active Check-In: " + checkIn.getReason() + " (Due soon)");
                    }
                    if (badgeStatus != null) {
                        badgeStatus.setText("Alert Active");
                        badgeStatus.setBackgroundResource(R.drawable.badge_routine);
                        badgeStatus.setTextColor(ContextCompat.getColor(HomePage.this, R.color.warning_orange));
                    }
                } else {
                    activePendingCheckInId = null;
                    if (layoutPending != null) layoutPending.setVisibility(View.GONE);
                    if (badgeStatus != null) {
                        badgeStatus.setText("Ready");
                        badgeStatus.setBackgroundResource(R.drawable.badge_safe);
                        badgeStatus.setTextColor(ContextCompat.getColor(HomePage.this, R.color.status_safe));
                    }
                }
            }

            @Override
            public void onError(String errorMessage) {
                // Silently ignore network failures on home screen
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopPulseAnimation();
        handler.removeCallbacksAndMessages(null);

        if (sosRecorder != null) {
            try {
                sosRecorder.release();
            } catch (Exception ignored) {}
            sosRecorder = null;
        }

        if (userProfileRegistration != null) {
            userProfileRegistration.remove();
            userProfileRegistration = null;
        }
    }
}
