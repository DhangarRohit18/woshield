package com.example.woshield;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Single source of truth for WoShield emergency contacts (name + 10-digit mobile number),
 * shared across {@link EmergencyContactActivity}, {@link FamilyDashboardActivity}, SOS SMS dispatch,
 * and Cloud Firestore ({@code emergencyContacts/{uid}}).
 */
public final class EmergencyContactStore {

    private static final String TAG = "EmergencyContactStore";
    public static final String PREF_KEY_CONTACTS = "emergency_contacts";
    private static final String COLLECTION_EMERGENCY_CONTACTS = "emergencyContacts";
    public static final String ERROR_DUPLICATE_NUMBER = EmergencyContactValidator.ERROR_DUPLICATE_NUMBER;

    private EmergencyContactStore() {
    }

    public interface SyncCallback {
        void onUpdated(@NonNull List<JSONObject> contacts);
    }

    @NonNull
    public static List<JSONObject> loadContacts(@NonNull Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return parseContactsJson(prefs.getString(PREF_KEY_CONTACTS, "[]"));
    }

    @NonNull
    public static List<JSONObject> parseContactsJson(@Nullable String contactsJson) {
        List<JSONObject> contacts = new ArrayList<>();
        if (contactsJson == null || contactsJson.trim().isEmpty()) {
            return contacts;
        }
        try {
            JSONArray array = new JSONArray(contactsJson);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) {
                    contacts.add(item);
                }
            }
        } catch (JSONException e) {
            Log.w(TAG, "Failed parsing emergency contacts JSON", e);
        }
        return contacts;
    }

    public static void saveContacts(@NonNull Context context, @NonNull List<JSONObject> contacts) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        JSONArray array = new JSONArray();
        for (JSONObject contact : contacts) {
            if (contact != null) {
                array.put(contact);
            }
        }
        prefs.edit().putString(PREF_KEY_CONTACTS, array.toString()).commit();
        syncToFirestore(contacts);
    }

    /**
     * Checks whether {@code number} already exists in {@code contacts} (ignoring {@code excludeIndex}).
     */
    public static boolean isDuplicateNumber(
            @NonNull List<JSONObject> contacts,
            @NonNull String number,
            int excludeIndex) {
        String target = number.trim();
        for (int i = 0; i < contacts.size(); i++) {
            if (i == excludeIndex) {
                continue;
            }
            JSONObject existing = contacts.get(i);
            if (existing != null && target.equals(existing.optString("number", "").trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Validates {@code name} and 10-digit {@code number}, checks duplicates, and persists immediately.
     *
     * @return {@code null} on success, or a user-facing validation error message.
     */
    @Nullable
    public static String saveContact(
            @NonNull Context context,
            @NonNull List<JSONObject> contacts,
            int editingPosition,
            @Nullable String rawName,
            @Nullable String rawNumber) {
        String name = rawName != null ? rawName.trim() : "";
        String number = rawNumber != null ? rawNumber.trim() : "";

        List<String> existingNumbers = new ArrayList<>(contacts.size());
        for (JSONObject c : contacts) {
            existingNumbers.add(c != null ? c.optString("number", "").trim() : "");
        }
        String validationError = EmergencyContactValidator.validateContactEntry(
                name, number, existingNumbers, editingPosition);
        if (validationError != null) {
            return validationError;
        }

        try {
            if (editingPosition >= 0 && editingPosition < contacts.size()) {
                JSONObject existing = contacts.get(editingPosition);
                existing.put("name", name);
                existing.put("number", number);
            } else {
                JSONObject entry = new JSONObject();
                entry.put("name", name);
                entry.put("number", number);
                contacts.add(entry);
            }
            saveContacts(context, contacts);
            return null;
        } catch (JSONException e) {
            return "Unable to save contact";
        }
    }

    public static void hydrateFromFirestoreIfEmpty(
            @NonNull Context context,
            @Nullable SyncCallback callback) {
        List<JSONObject> local = loadContacts(context);
        if (!local.isEmpty()) {
            return;
        }
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user == null) {
                return;
            }
            FirebaseFirestore.getInstance()
                    .collection(COLLECTION_EMERGENCY_CONTACTS)
                    .document(user.getUid())
                    .get()
                    .addOnSuccessListener((DocumentSnapshot snapshot) -> {
                        if (snapshot == null || !snapshot.exists()) {
                            return;
                        }
                        Object rawList = snapshot.get("contacts");
                        if (!(rawList instanceof List)) {
                            return;
                        }
                        List<JSONObject> restored = new ArrayList<>();
                        for (Object item : (List<?>) rawList) {
                            if (item instanceof Map) {
                                Map<?, ?> map = (Map<?, ?>) item;
                                Object nObj = map.get("name");
                                Object pObj = map.get("number");
                                String n = nObj != null ? nObj.toString().trim() : "";
                                String p = pObj != null ? pObj.toString().trim() : "";
                                if (EmergencyContactValidator.isValidContact(n, p)
                                        && !isDuplicateNumber(restored, p, -1)) {
                                    try {
                                        JSONObject obj = new JSONObject();
                                        obj.put("name", n);
                                        obj.put("number", p);
                                        restored.add(obj);
                                    } catch (JSONException ignored) {
                                    }
                                }
                            }
                        }
                        if (!restored.isEmpty() && loadContacts(context).isEmpty()) {
                            JSONArray array = new JSONArray();
                            for (JSONObject c : restored) {
                                array.put(c);
                            }
                            PreferenceManager.getDefaultSharedPreferences(context)
                                    .edit()
                                    .putString(PREF_KEY_CONTACTS, array.toString())
                                    .commit();
                            if (callback != null) {
                                callback.onUpdated(restored);
                            }
                        }
                    });
        } catch (Exception e) {
            Log.w(TAG, "Skipping Firestore emergency contact hydration", e);
        }
    }

    private static void syncToFirestore(@NonNull List<JSONObject> contacts) {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user == null) {
                return;
            }
            List<Map<String, Object>> serialized = new ArrayList<>();
            for (JSONObject contact : contacts) {
                if (contact == null) {
                    continue;
                }
                String name = contact.optString("name", "").trim();
                String number = contact.optString("number", "").trim();
                if (!EmergencyContactValidator.isValidContact(name, number)) {
                    continue;
                }
                Map<String, Object> item = new HashMap<>();
                item.put("name", name);
                item.put("number", number);
                serialized.add(item);
            }
            Map<String, Object> payload = new HashMap<>();
            payload.put("ownerUid", user.getUid());
            payload.put("updatedAt", System.currentTimeMillis());
            payload.put("contacts", serialized);

            FirebaseFirestore.getInstance()
                    .collection(COLLECTION_EMERGENCY_CONTACTS)
                    .document(user.getUid())
                    .set(payload)
                    .addOnFailureListener(e -> Log.w(TAG, "Failed syncing emergencyContacts to Firestore", e));
        } catch (Exception e) {
            Log.w(TAG, "Skipping Firestore emergencyContacts sync", e);
        }
    }
}
