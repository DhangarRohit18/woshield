package com.example.woshield;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class FamilyDashboardActivity extends AppCompatActivity implements ContactAdapter.OnContactActionListener {
    private static final String TAG = "FamilyDashboardAct";

    // UI Views
    private SwipeRefreshLayout swipeRefresh;
    private LinearLayout layoutActiveAlertsContainer;
    private MaterialCardView cardPendingInvitesBanner;
    private TextView tvPendingInvitesCount;
    private MaterialButton btnReviewInvites;
    private TextView tvFamilyContactsBadge;
    private MaterialButton btnAddFamilyContact;
    private RecyclerView rvFamilyEmergencyContacts;
    private MaterialCardView cardEmptyFamilyContacts;
    private MaterialButton btnEmptyAddFamilyContact;
    private TextView tvProtectedCountBadge;
    private ProgressBar progressDashboard;
    private RecyclerView rvFamilyMembers;
    private MaterialCardView cardEmptyDashboard;
    private MaterialButton btnEmptyInvite;
    private MaterialButton btnManageMySharing;
    private ExtendedFloatingActionButton fabInviteMember;

    // Repositories & Data
    private FamilyCircleRepository circleRepository;
    private FamilyAlertRepository alertRepository;
    private FamilyDashboardAdapter adapter;
    private ContactAdapter emergencyContactAdapter;
    private final List<JSONObject> emergencyContactsList = new ArrayList<>();
    private final List<FamilyMember> protectedWardsList = new ArrayList<>();
    private final List<CircleInvitation> pendingInvitationsList = new ArrayList<>();

    // Realtime Listeners Map for clean lifecycle management
    private final Map<String, ListenerRegistration> locationListeners = new HashMap<>();
    private final Map<String, ListenerRegistration> checkInListeners = new HashMap<>();
    private final Map<String, ListenerRegistration> alertsListeners = new HashMap<>();

    private final SimpleDateFormat timeFormat = new SimpleDateFormat("hh:mm a", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!SessionManager.isAuthenticated(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_family_dashboard);

        circleRepository = new FamilyCircleRepository();
        alertRepository = new FamilyAlertRepository();

        initViews();
        setupToolbar();
        setupRecyclerView();
        setupActions();

        loadDashboardData();
    }

    private void initViews() {
        swipeRefresh = findViewById(R.id.swipe_refresh);
        layoutActiveAlertsContainer = findViewById(R.id.layout_active_alerts_container);
        cardPendingInvitesBanner = findViewById(R.id.card_pending_invites_banner);
        tvPendingInvitesCount = findViewById(R.id.tv_pending_invites_count);
        btnReviewInvites = findViewById(R.id.btn_review_invites);
        tvFamilyContactsBadge = findViewById(R.id.tv_family_contacts_badge);
        btnAddFamilyContact = findViewById(R.id.btn_add_family_contact);
        rvFamilyEmergencyContacts = findViewById(R.id.rv_family_emergency_contacts);
        cardEmptyFamilyContacts = findViewById(R.id.card_empty_family_contacts);
        btnEmptyAddFamilyContact = findViewById(R.id.btn_empty_add_family_contact);
        tvProtectedCountBadge = findViewById(R.id.tv_protected_count_badge);
        progressDashboard = findViewById(R.id.progress_dashboard);
        rvFamilyMembers = findViewById(R.id.rv_family_members);
        cardEmptyDashboard = findViewById(R.id.card_empty_dashboard);
        btnEmptyInvite = findViewById(R.id.btn_empty_invite);
        btnManageMySharing = findViewById(R.id.btn_manage_my_sharing);
        fabInviteMember = findViewById(R.id.fab_invite_member);
        com.google.android.material.bottomnavigation.BottomNavigationView bottomNav = findViewById(R.id.bottom_navigation);
        if (bottomNav != null) {
            com.example.woshield.ui.components.BottomNavController.bind(this, bottomNav, R.id.nav_circle);
        }
    }

    private void setupToolbar() {
        Toolbar toolbar = findViewById(R.id.toolbar_family_dashboard);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setDisplayShowHomeEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> finish());
    }

    private void setupRecyclerView() {
        emergencyContactAdapter = new ContactAdapter(emergencyContactsList, this);
        rvFamilyEmergencyContacts.setLayoutManager(new LinearLayoutManager(this));
        rvFamilyEmergencyContacts.setAdapter(emergencyContactAdapter);

        adapter = new FamilyDashboardAdapter(protectedWardsList, new FamilyDashboardAdapter.OnMemberActionListener() {
            @Override
            public void onMemberClick(FamilyMember member) {
                showMemberOptionsDialog(member);
            }

            @Override
            public void onRevokeAccess(FamilyMember member) {
                confirmRevokeMembership(member);
            }

            @Override
            public void onRemoveMember(FamilyMember member, int position) {
                confirmRevokeMembership(member);
            }
        });
        rvFamilyMembers.setLayoutManager(new LinearLayoutManager(this));
        rvFamilyMembers.setAdapter(adapter);
    }

    private void setupActions() {
        swipeRefresh.setOnRefreshListener(this::loadDashboardData);
        fabInviteMember.setOnClickListener(v -> showAddEmergencyContactDialog(-1, null));
        btnAddFamilyContact.setOnClickListener(v -> showAddEmergencyContactDialog(-1, null));
        btnEmptyAddFamilyContact.setOnClickListener(v -> showAddEmergencyContactDialog(-1, null));
        btnEmptyInvite.setOnClickListener(v -> showInviteMemberDialog());
        btnReviewInvites.setOnClickListener(v -> showPendingInvitationsDialog());
        cardPendingInvitesBanner.setOnClickListener(v -> showPendingInvitationsDialog());
        btnManageMySharing.setOnClickListener(v -> showInviteMemberDialog());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshEmergencyContacts();
    }

    private void refreshEmergencyContacts() {
        emergencyContactsList.clear();
        emergencyContactsList.addAll(EmergencyContactStore.loadContacts(this));
        if (emergencyContactAdapter != null) {
            emergencyContactAdapter.notifyDataSetChanged();
        }
        updateEmergencyContactsState();
        EmergencyContactStore.hydrateFromFirestoreIfEmpty(this, restored -> {
            if (!isFinishing() && !isDestroyed()) {
                emergencyContactsList.clear();
                emergencyContactsList.addAll(EmergencyContactStore.loadContacts(this));
                if (emergencyContactAdapter != null) {
                    emergencyContactAdapter.notifyDataSetChanged();
                }
                updateEmergencyContactsState();
            }
        });
    }

    private void updateEmergencyContactsState() {
        int count = emergencyContactsList.size();
        if (tvFamilyContactsBadge != null) {
            tvFamilyContactsBadge.setText(count + (count == 1 ? " Contact" : " Contacts"));
        }
        if (cardEmptyFamilyContacts != null && rvFamilyEmergencyContacts != null) {
            cardEmptyFamilyContacts.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
            rvFamilyEmergencyContacts.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
        }
    }

    /**
     * Dialog to add or edit an emergency contact in Family Circle using ONLY Name and Mobile Number.
     */
    private void showAddEmergencyContactDialog(int editingPosition, JSONObject existingContact) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_add_emergency_contact, null);
        TextView tvTitle = dialogView.findViewById(R.id.tv_dialog_contact_title);
        TextInputEditText etName = dialogView.findViewById(R.id.et_family_contact_name);
        TextInputEditText etMobile = dialogView.findViewById(R.id.et_family_contact_mobile);

        if (editingPosition >= 0 && existingContact != null) {
            tvTitle.setText("Update Emergency Contact");
            etName.setText(existingContact.optString("name", ""));
            etMobile.setText(existingContact.optString("number", ""));
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setPositiveButton(editingPosition >= 0 ? "Update" : "Save Contact", null)
                .setNegativeButton("Cancel", null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = etName.getText() != null ? etName.getText().toString().trim() : "";
            String mobile = etMobile.getText() != null ? etMobile.getText().toString().trim() : "";

            etName.setError(null);
            etMobile.setError(null);

            String error = EmergencyContactStore.saveContact(this, emergencyContactsList, editingPosition, name, mobile);
            if (error != null) {
                if (EmergencyContactValidator.ERROR_EMPTY_NAME.equals(error)
                        || EmergencyContactValidator.ERROR_EMAIL_IN_NAME.equals(error)) {
                    etName.setError(error);
                    etName.requestFocus();
                } else {
                    etMobile.setError(error);
                    etMobile.requestFocus();
                }
                Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
                return;
            }

            emergencyContactAdapter.notifyDataSetChanged();
            updateEmergencyContactsState();
            Toast.makeText(this, editingPosition >= 0 ? "Contact updated" : "Emergency contact added", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        }));
        dialog.show();
    }

    @Override
    public void onEdit(int position, JSONObject contact) {
        showAddEmergencyContactDialog(position, contact);
    }

    @Override
    public void onDelete(int position) {
        if (position < 0 || position >= emergencyContactsList.size()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Delete Contact")
                .setMessage("Remove this emergency contact from Family Circle?")
                .setPositiveButton("Delete", (d, w) -> {
                    if (position >= emergencyContactsList.size()) {
                        return;
                    }
                    emergencyContactsList.remove(position);
                    EmergencyContactStore.saveContacts(this, emergencyContactsList);
                    emergencyContactAdapter.notifyDataSetChanged();
                    updateEmergencyContactsState();
                    Toast.makeText(this, "Contact removed", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void loadDashboardData() {
        refreshEmergencyContacts();
        progressDashboard.setVisibility(View.VISIBLE);
        cleanupRealtimeListeners();
        layoutActiveAlertsContainer.removeAllViews();
        layoutActiveAlertsContainer.setVisibility(View.GONE);

        // 1. Fetch pending invitations for me
        circleRepository.getPendingInvitationsForMe(new FamilyCircleRepository.RepositoryCallback<List<CircleInvitation>>() {
            @Override
            public void onSuccess(List<CircleInvitation> invites) {
                pendingInvitationsList.clear();
                pendingInvitationsList.addAll(invites);
                updateInvitationsBanner();
            }

            @Override
            public void onError(String errorMessage) {
                cardPendingInvitesBanner.setVisibility(View.GONE);
            }
        });

        // 2. Fetch authorized protected wards
        circleRepository.getMyProtectedWards(new FamilyCircleRepository.RepositoryCallback<List<FamilyMember>>() {
            @Override
            public void onSuccess(List<FamilyMember> wards) {
                progressDashboard.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                protectedWardsList.clear();
                protectedWardsList.addAll(wards);
                adapter.notifyDataSetChanged();
                updateUIState();

                // Attach real-time observers to each authorized ward
                for (FamilyMember ward : wards) {
                    attachWardObservers(ward);
                }
            }

            @Override
            public void onError(String errorMessage) {
                progressDashboard.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                updateUIState();
                Toast.makeText(FamilyDashboardActivity.this, "Failed to load circle members: " + errorMessage, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void updateInvitationsBanner() {
        if (!pendingInvitationsList.isEmpty()) {
            cardPendingInvitesBanner.setVisibility(View.VISIBLE);
            tvPendingInvitesCount.setText("You have " + pendingInvitationsList.size() + " pending circle invitation(s) to review.");
        } else {
            cardPendingInvitesBanner.setVisibility(View.GONE);
        }
    }

    private void updateUIState() {
        int count = protectedWardsList.size();
        tvProtectedCountBadge.setText(count + (count == 1 ? " Member" : " Members"));

        if (count == 0) {
            cardEmptyDashboard.setVisibility(View.VISIBLE);
            rvFamilyMembers.setVisibility(View.GONE);
        } else {
            cardEmptyDashboard.setVisibility(View.GONE);
            rvFamilyMembers.setVisibility(View.VISIBLE);
        }
    }

    /**
     * Attaches granular realtime listeners to an authorized ward.
     */
    private void attachWardObservers(FamilyMember ward) {
        String wardUid = ward.getUid();
        if (wardUid == null || wardUid.isEmpty()) return;

        CirclePermissions perms = ward.getPermissions();

        // 1. Live Location Listener (if authorized)
        if (perms != null && perms.isCanViewLocation()) {
            ListenerRegistration locReg = circleRepository.listenToWardLocation(wardUid, (snapshot, error) -> {
                if (error != null) {
                    Log.w(TAG, "Location listener cancelled for: " + wardUid, error);
                    return;
                }
                if (isFinishing() || isDestroyed() || snapshot == null || !snapshot.exists()) return;
                Double lat = snapshot.getDouble("latitude");
                Double lon = snapshot.getDouble("longitude");
                if (lat != null && lon != null) {
                    ward.setLatitude(lat);
                    ward.setLongitude(lon);
                    ward.setSharingActive(true);
                    ward.setLocationTimestamp(System.currentTimeMillis());
                    adapter.notifyDataSetChanged();
                }
            });
            locationListeners.put(wardUid, locReg);
        }

        // 2. Check-In Status Listener (if authorized)
        if (perms != null && perms.isCanViewStatus()) {
            ListenerRegistration checkInReg = circleRepository.listenToWardLatestCheckIn(wardUid, (snapshot, error) -> {
                if (error != null) {
                    Log.w(TAG, "Check-in listener cancelled for: " + wardUid, error);
                    return;
                }
                if (isFinishing() || isDestroyed() || snapshot == null) return;
                for (DocumentSnapshot child : snapshot.getDocuments()) {
                    CheckIn checkIn = child.toObject(CheckIn.class);
                    if (checkIn != null) {
                        applyCheckInToWard(ward, checkIn);
                        adapter.notifyDataSetChanged();
                    }
                }
            });
            checkInListeners.put(wardUid, checkInReg);
        }

        // 3. Alerts Listener (if authorized for SOS or Assistance)
        if (perms != null && (perms.isCanReceiveSos() || perms.isCanReceiveAssistance() || perms.isCanReceiveMissedCheckIns())) {
            ListenerRegistration alertReg = circleRepository.listenToWardAlerts(wardUid, (snapshot, error) -> {
                if (error != null) {
                    Log.w(TAG, "Alerts listener cancelled for: " + wardUid, error);
                    return;
                }
                if (isFinishing() || isDestroyed() || snapshot == null) return;
                for (DocumentSnapshot child : snapshot.getDocuments()) {
                    String alertId = child.getId();
                    String statusMsg = child.getString("status");
                    String ackStatus = child.getString("ackStatus");

                    if (statusMsg != null
                            && !FamilyAlert.STATUS_ACKNOWLEDGED.equalsIgnoreCase(statusMsg)
                            && !FamilyAlert.STATUS_RESOLVED.equalsIgnoreCase(statusMsg)
                            && !FamilyAlert.STATUS_ACKNOWLEDGED.equalsIgnoreCase(ackStatus)) {
                        Double lat = child.getDouble("latitude");
                        Double lon = child.getDouble("longitude");
                        String audioUrl = child.getString("audioUrl");

                        FamilyAlert alert = new FamilyAlert(
                                alertId,
                                wardUid,
                                ward.getDisplayName(),
                                statusMsg.contains("SOS") ? FamilyAlert.TYPE_SOS : FamilyAlert.TYPE_ASSISTANCE,
                                statusMsg,
                                lat != null ? lat : 0,
                                lon != null ? lon : 0,
                                audioUrl
                        );
                        displayActiveEmergencyAlert(alert);
                    }
                }
            });
            alertsListeners.put(wardUid, alertReg);
        }
    }

    private void applyCheckInToWard(FamilyMember ward, CheckIn checkIn) {
        String status = checkIn.getStatus();
        if (CheckIn.STATUS_PENDING.equals(status)) {
            ward.setSafetyStatus(FamilyMember.STATUS_PENDING_CHECKIN);
            ward.setStatusDetails("Safety Check-In Due: " + checkIn.getReason());
        } else if (CheckIn.STATUS_CONFIRMED_SAFE.equals(status)) {
            ward.setSafetyStatus(FamilyMember.STATUS_SAFE);
            ward.setStatusDetails("Confirmed Safe (" + timeFormat.format(new Date(checkIn.getRespondedAt())) + ")");
        } else if (CheckIn.STATUS_ASSISTANCE_REQUESTED.equals(status)) {
            ward.setSafetyStatus(FamilyMember.STATUS_ASSISTANCE_NEEDED);
            ward.setStatusDetails("⚠️ Assistance Requested: " + checkIn.getReason());
        } else if (CheckIn.STATUS_SOS_TRIGGERED.equals(status)) {
            ward.setSafetyStatus(FamilyMember.STATUS_SOS_ACTIVE);
            ward.setStatusDetails("🚨 EMERGENCY SOS DISPATCHED");
        } else if (CheckIn.STATUS_MISSED.equals(status)) {
            ward.setSafetyStatus(FamilyMember.STATUS_ASSISTANCE_NEEDED);
            ward.setStatusDetails("⚠️ Missed Check-In Deadline: " + checkIn.getReason());
        }

        if (checkIn.getRoutineTitle() != null && !checkIn.getRoutineTitle().isEmpty()) {
            ward.setActiveRoutineTitle(checkIn.getRoutineTitle());
            ward.setExpectedArrival(timeFormat.format(new Date(checkIn.getDeadlineAt())));
        }
    }

    private void displayActiveEmergencyAlert(FamilyAlert alert) {
        layoutActiveAlertsContainer.setVisibility(View.VISIBLE);

        View alertView = LayoutInflater.from(this).inflate(R.layout.item_family_alert, layoutActiveAlertsContainer, false);
        TextView tvTitle = alertView.findViewById(R.id.tv_alert_title);
        TextView tvWardName = alertView.findViewById(R.id.tv_alert_ward_name);
        TextView tvMessage = alertView.findViewById(R.id.tv_alert_message);
        TextView tvTime = alertView.findViewById(R.id.tv_alert_time);
        MaterialButton btnMap = alertView.findViewById(R.id.btn_alert_map);
        MaterialButton btnAck = alertView.findViewById(R.id.btn_acknowledge_alert);

        tvTitle.setText(alert.isEmergency() ? "🚨 EMERGENCY SOS ACTIVE" : "⚠️ ASSISTANCE REQUESTED");
        tvWardName.setText("From: " + alert.getWardName());
        tvMessage.setText(alert.getMessage());
        tvTime.setText(timeFormat.format(new Date(alert.getCreatedAt())));

        btnMap.setOnClickListener(v -> {
            if (alert.getLatitude() != 0 && alert.getLongitude() != 0) {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=" + alert.getLatitude() + "," + alert.getLongitude()));
                startActivity(intent);
            }
        });

        btnAck.setOnClickListener(v -> {
            alertRepository.acknowledgeAlert(alert.getWardUid(), alert.getAlertId(), new FamilyAlertRepository.AlertCallback<Void>() {
                @Override
                public void onSuccess(Void result) {
                    Toast.makeText(FamilyDashboardActivity.this, "Alert Acknowledged", Toast.LENGTH_SHORT).show();
                    layoutActiveAlertsContainer.removeView(alertView);
                    if (layoutActiveAlertsContainer.getChildCount() == 0) {
                        layoutActiveAlertsContainer.setVisibility(View.GONE);
                    }
                }

                @Override
                public void onError(String errorMessage) {
                    Toast.makeText(FamilyDashboardActivity.this, "Failed acknowledging: " + errorMessage, Toast.LENGTH_SHORT).show();
                }
            });
        });

        layoutActiveAlertsContainer.removeAllViews();
        layoutActiveAlertsContainer.addView(alertView);
    }

    /**
     * Dialog to invite a new trusted member with granular permissions.
     */
    private void showInviteMemberDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_invite_member, null);
        TextInputEditText etEmail = dialogView.findViewById(R.id.et_invite_email);
        TextInputEditText etPhone = dialogView.findViewById(R.id.et_invite_phone);

        MaterialCheckBox cbStatus = dialogView.findViewById(R.id.cb_perm_status);
        MaterialCheckBox cbLocation = dialogView.findViewById(R.id.cb_perm_location);
        MaterialCheckBox cbJourney = dialogView.findViewById(R.id.cb_perm_journey);
        MaterialCheckBox cbSos = dialogView.findViewById(R.id.cb_perm_sos);
        MaterialCheckBox cbAssistance = dialogView.findViewById(R.id.cb_perm_assistance);
        MaterialCheckBox cbMissed = dialogView.findViewById(R.id.cb_perm_missed);
        RadioGroup rgDuration = dialogView.findViewById(R.id.rg_duration);

        new AlertDialog.Builder(this)
                .setView(dialogView)
                .setPositiveButton("Send Invitation", (dialog, which) -> {
                    String email = etEmail.getText() != null ? etEmail.getText().toString().trim() : "";
                    String phone = etPhone.getText() != null ? etPhone.getText().toString().trim() : "";

                    if (email.isEmpty()) {
                        Toast.makeText(this, "Please enter a valid email address.", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    long expiration = 0;
                    int checkedId = rgDuration.getCheckedRadioButtonId();
                    if (checkedId == R.id.rb_24h) {
                        expiration = System.currentTimeMillis() + (24L * 60L * 60L * 1000L);
                    } else if (checkedId == R.id.rb_7d) {
                        expiration = System.currentTimeMillis() + (7L * 24L * 60L * 60L * 1000L);
                    }

                    CirclePermissions permissions = new CirclePermissions(
                            cbStatus.isChecked(),
                            cbLocation.isChecked(),
                            cbJourney.isChecked(),
                            cbSos.isChecked(),
                            cbAssistance.isChecked(),
                            cbMissed.isChecked(),
                            true,
                            expiration
                    );

                    circleRepository.sendInvitation(email, phone, permissions, new FamilyCircleRepository.RepositoryCallback<CircleInvitation>() {
                        @Override
                        public void onSuccess(CircleInvitation result) {
                            Toast.makeText(FamilyDashboardActivity.this, "Invitation sent to " + email, Toast.LENGTH_LONG).show();
                        }

                        @Override
                        public void onError(String errorMessage) {
                            Toast.makeText(FamilyDashboardActivity.this, "Invite Error: " + errorMessage, Toast.LENGTH_LONG).show();
                        }
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Dialog to review and accept/reject pending invitations.
     */
    private void showPendingInvitationsDialog() {
        if (pendingInvitationsList.isEmpty()) {
            Toast.makeText(this, "No pending invitations.", Toast.LENGTH_SHORT).show();
            return;
        }

        CircleInvitation invitation = pendingInvitationsList.get(0);

        String message = "From: " + invitation.getSenderName() + " (" + invitation.getSenderEmail() + ")\n\n"
                + "Inviting you to join their Trusted Safety Circle.\n"
                + "Permissions: View Status, Live Location, and receive Emergency Alerts.";

        new AlertDialog.Builder(this)
                .setTitle("Circle Invitation")
                .setMessage(message)
                .setPositiveButton("Accept & Monitor", (dialog, which) -> {
                    circleRepository.acceptInvitation(invitation, new FamilyCircleRepository.RepositoryCallback<Void>() {
                        @Override
                        public void onSuccess(Void result) {
                            Toast.makeText(FamilyDashboardActivity.this, "Invitation Accepted! Circle established.", Toast.LENGTH_LONG).show();
                            loadDashboardData();
                        }

                        @Override
                        public void onError(String errorMessage) {
                            Toast.makeText(FamilyDashboardActivity.this, "Error accepting: " + errorMessage, Toast.LENGTH_LONG).show();
                        }
                    });
                })
                .setNegativeButton("Decline", (dialog, which) -> {
                    circleRepository.rejectInvitation(invitation, new FamilyCircleRepository.RepositoryCallback<Void>() {
                        @Override
                        public void onSuccess(Void result) {
                            Toast.makeText(FamilyDashboardActivity.this, "Invitation Declined", Toast.LENGTH_SHORT).show();
                            loadDashboardData();
                        }

                        @Override
                        public void onError(String errorMessage) {
                            Toast.makeText(FamilyDashboardActivity.this, "Error: " + errorMessage, Toast.LENGTH_SHORT).show();
                        }
                    });
                })
                .setNeutralButton("Later", null)
                .show();
    }

    private void showMemberOptionsDialog(FamilyMember member) {
        String[] options = {"Open Live Location in Maps", "Call Member", "Revoke Circle Access"};
        new AlertDialog.Builder(this)
                .setTitle(member.getDisplayName())
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        if (member.getLatitude() != 0 && member.getLongitude() != 0) {
                            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=" + member.getLatitude() + "," + member.getLongitude()));
                            startActivity(intent);
                        } else {
                            Toast.makeText(this, "Location unavailable for " + member.getDisplayName(), Toast.LENGTH_SHORT).show();
                        }
                    } else if (which == 1) {
                        if (member.getPhone() != null && !member.getPhone().isEmpty()) {
                            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + member.getPhone())));
                        } else {
                            Toast.makeText(this, "Phone number unavailable.", Toast.LENGTH_SHORT).show();
                        }
                    } else if (which == 2) {
                        confirmRevokeMembership(member);
                    }
                })
                .show();
    }

    private void confirmRevokeMembership(FamilyMember member) {
        new AlertDialog.Builder(this)
                .setTitle("Revoke Access")
                .setMessage("Are you sure you want to revoke circle access for " + member.getDisplayName() + "? All shared location and status updates will stop immediately.")
                .setPositiveButton("Revoke", (dialog, which) -> {
                    circleRepository.revokeMembership(member.getUid(), new FamilyCircleRepository.RepositoryCallback<Void>() {
                        @Override
                        public void onSuccess(Void result) {
                            Toast.makeText(FamilyDashboardActivity.this, "Access Revoked for " + member.getDisplayName(), Toast.LENGTH_LONG).show();
                            loadDashboardData();
                        }

                        @Override
                        public void onError(String errorMessage) {
                            Toast.makeText(FamilyDashboardActivity.this, "Failed to revoke: " + errorMessage, Toast.LENGTH_LONG).show();
                        }
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void cleanupRealtimeListeners() {
        for (ListenerRegistration reg : locationListeners.values()) {
            if (reg != null) reg.remove();
        }
        locationListeners.clear();

        for (ListenerRegistration reg : checkInListeners.values()) {
            if (reg != null) reg.remove();
        }
        checkInListeners.clear();

        for (ListenerRegistration reg : alertsListeners.values()) {
            if (reg != null) reg.remove();
        }
        alertsListeners.clear();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cleanupRealtimeListeners();
    }
}
