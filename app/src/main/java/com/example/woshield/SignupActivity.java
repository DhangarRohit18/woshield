package com.example.woshield;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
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

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.FirebaseFirestore;

public class SignupActivity extends AppCompatActivity {

    private static final int SMS_PERMISSION_CODE = 101;
    private ShakeDetector shakeDetector;

    private EditText nameEditText, emailEditText, passwordEditText, confirmPasswordEditText;
    private Button signUpButton;
    private TextView loginTextView;
    private FirebaseAuth mAuth;
    private FirebaseFirestore firestore;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_signup);

        checkSmsPermission();

        shakeDetector = new ShakeDetector(() -> sendEmergencySms());
        shakeDetector.registerSensor(this);

        try {
            Intent serviceIntent = new Intent(this, PowerButtonService.class);
            startService(serviceIntent);
        } catch (Exception ignored) {
        }

        mAuth = FirebaseAuth.getInstance();
        firestore = FirebaseFirestore.getInstance();

        nameEditText = findViewById(R.id.nameEditText);
        emailEditText = findViewById(R.id.emailEditText);
        passwordEditText = findViewById(R.id.passwordEditText);
        confirmPasswordEditText = findViewById(R.id.confirmPasswordEditText);
        signUpButton = findViewById(R.id.signUpButton);
        loginTextView = findViewById(R.id.tvlogin);

        signUpButton.setOnClickListener(v -> registerUser());
        loginTextView.setOnClickListener(v -> {
            startActivity(new Intent(SignupActivity.this, LoginActivity.class));
            finish();
        });
    }

    protected void onStart() {
        super.onStart();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {

            ActivityCompat.requestPermissions(this, new String[]{
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.CAMERA
            }, 100);
        }
    }

    private void checkSmsPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.SEND_SMS}, SMS_PERMISSION_CODE);
        }
    }

    private void sendEmergencySms() {
        com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest req =
                com.example.woshield.emergency.EmergencyDispatchService.EmergencyRequest.quickSos(
                        "SHAKE_EMERGENCY_SOS",
                        "Emergency Shake Triggered"
                );
        com.example.woshield.core.ServiceLocator.getInstance(this)
                .getEmergencyDispatcher()
                .dispatchEmergency(req, new com.example.woshield.emergency.EmergencyDispatchService.DispatchCallback() {
                    @Override
                    public void onDispatched(@NonNull com.example.woshield.emergency.EmergencyDispatchService.DispatchResult result) {
                        runOnUiThread(() -> Toast.makeText(SignupActivity.this, result.statusSummary, Toast.LENGTH_SHORT).show());
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        runOnUiThread(() -> Toast.makeText(SignupActivity.this, "Failed to send SMS: " + errorMessage, Toast.LENGTH_SHORT).show());
                    }
                });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (shakeDetector != null) {
            shakeDetector.unregisterSensor(this);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == SMS_PERMISSION_CODE && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "SMS Permission Granted!", Toast.LENGTH_SHORT).show();
        }
    }

    private void registerUser() {
        String name = nameEditText.getText().toString().trim();
        String email = emailEditText.getText().toString().trim();
        String password = passwordEditText.getText().toString().trim();
        String confirmPassword = confirmPasswordEditText.getText().toString().trim();

        if (TextUtils.isEmpty(name)) { nameEditText.setError("Name required!"); return; }
        if (TextUtils.isEmpty(email)) { emailEditText.setError("Email required!"); return; }
        if (TextUtils.isEmpty(password)) { passwordEditText.setError("Password required!"); return; }
        if (password.length() < 6) { passwordEditText.setError("Min 6 chars!"); return; }
        if (!password.equals(confirmPassword)) { confirmPasswordEditText.setError("Mismatch!"); return; }

        mAuth.createUserWithEmailAndPassword(email, password)
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful()) {
                        String userId = mAuth.getCurrentUser().getUid();
                        SessionManager.saveSession(SignupActivity.this, userId, email, SessionManager.ROLE_USER, SessionManager.AUTH_FIREBASE);
                        User user = new User(name, email, "user");
                        firestore.collection("Users").document(userId).set(user)
                                .addOnCompleteListener(dbTask -> {
                                    if (dbTask.isSuccessful()) {
                                        Toast.makeText(SignupActivity.this, "Registration Successful!", Toast.LENGTH_SHORT).show();
                                    } else {
                                        Toast.makeText(SignupActivity.this, "Account created; profile sync pending", Toast.LENGTH_SHORT).show();
                                    }
                                    Intent homeIntent = new Intent(SignupActivity.this, HomePage.class);
                                    homeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                                    startActivity(homeIntent);
                                    finish();
                                });
                    } else {
                        Toast.makeText(SignupActivity.this, "Auth Failed: " + task.getException().getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
    }
}
