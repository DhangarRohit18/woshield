package com.example.woshield;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import androidx.appcompat.app.AppCompatActivity;

public class Helpline extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_helpline);
    }

    public void callNationalEmergency(View view) {
        dialNumber("112");  // Unified National Emergency Number (Police, Fire, Medical)
    }

    public void callFireRescue(View view) {
        dialNumber("101");  // Fire & Rescue Emergency
    }

    public void callSeniorHelpline(View view) {
        dialNumber("14567");  // Elder Line / Senior Citizen Helpline
    }

    public void callCyberHelpline(View view) {
        dialNumber("1930");  // National Cyber Crime Helpline
    }

    public void callWomenDistress(View view) {
        dialNumber("1091");  // Specialized Women Support Helpline
    }

    public void callDomesticAbuse(View view) {
        dialNumber("181");  // Domestic & Family Support Helpline
    }

    public void callPolice(View view) {
        dialNumber("100");  // Police Emergency Number
    }

    public void callStudentHelpline(View view) {
        dialNumber("1098");  // Child / Student Helpline
    }
    public void callAmbulance(View view) {
        dialNumber("108");
    }
    private void dialNumber(String phoneNumber) {
        Intent intent = new Intent(Intent.ACTION_DIAL);
        intent.setData(Uri.parse("tel:" + phoneNumber));
        startActivity(intent);
    }
}
