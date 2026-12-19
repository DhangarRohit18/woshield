#pragma once

// Copy this file to secrets.h (which is gitignored) and fill in your credentials.
// Do NOT commit real Wi-Fi passwords or account credentials.

#define WIFI_SSID               "YOUR_WIFI_SSID"
#define WIFI_PASSWORD           "YOUR_WIFI_PASSWORD"

// Active Firebase project: woshield-48a63 (Web SDK apiKey paired with Android google-services.json)
#define FIREBASE_PROJECT_ID     "woshield-48a63"
#define FIREBASE_WEB_API_KEY    "AIzaSyBOhrlOmoDfv1eif9qbt9q-cPltK0BX-C0"

// Firebase Auth user account matching your signed-in WoShield Android app user
// so Firestore security rules (request.auth.uid == ownerUid) authorize uploads.
#define WOSHIELD_USER_EMAIL     "user@example.com"
#define WOSHIELD_USER_PASSWORD  "REPLACE_WITH_USER_PASSWORD"
