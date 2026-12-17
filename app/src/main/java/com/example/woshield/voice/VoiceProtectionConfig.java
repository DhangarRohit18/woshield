package com.example.woshield.voice;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Configurable settings for Suraksha Voice AI: custom emergency phrases, sensitivity,
 * false-positive suppression window, and explicit evidence recording consent.
 */
public class VoiceProtectionConfig {

    public enum Sensitivity {
        LOW(0.82),
        MEDIUM(0.60),
        HIGH(0.45);

        public final double minConfidence;

        Sensitivity(double minConfidence) {
            this.minConfidence = minConfidence;
        }
    }

    private static final String PREF_CUSTOM_PHRASES = "voice_custom_emergency_phrases";
    private static final String PREF_SENSITIVITY = "voice_detection_sensitivity";
    private static final String PREF_AUDIO_CONSENT = "evidence_recording_consent";

    private final List<String> customEmergencyPhrases;
    private final Sensitivity sensitivity;
    private final long falsePositiveCooldownMs;
    private final boolean recordingConsented;

    public VoiceProtectionConfig(
            @NonNull List<String> customEmergencyPhrases,
            @NonNull Sensitivity sensitivity,
            long falsePositiveCooldownMs,
            boolean recordingConsented) {
        this.customEmergencyPhrases = Collections.unmodifiableList(new ArrayList<>(customEmergencyPhrases));
        this.sensitivity = sensitivity;
        this.falsePositiveCooldownMs = Math.max(0L, falsePositiveCooldownMs);
        this.recordingConsented = recordingConsented;
    }

    public static VoiceProtectionConfig defaults() {
        return new VoiceProtectionConfig(Collections.emptyList(), Sensitivity.MEDIUM, 20_000L, false);
    }

    public static VoiceProtectionConfig fromPreferences(@NonNull Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
        String raw = prefs.getString(PREF_CUSTOM_PHRASES, "");
        List<String> phrases = parsePhraseCsv(raw);
        String sensStr = prefs.getString(PREF_SENSITIVITY, Sensitivity.MEDIUM.name());
        Sensitivity sens;
        try {
            sens = Sensitivity.valueOf(sensStr.toUpperCase(Locale.US));
        } catch (IllegalArgumentException e) {
            sens = Sensitivity.MEDIUM;
        }
        boolean consented = prefs.getBoolean(PREF_AUDIO_CONSENT, true);
        return new VoiceProtectionConfig(phrases, sens, 20_000L, consented);
    }

    public static void saveCustomPhrases(@NonNull Context context, @NonNull List<String> phrases) {
        Set<String> clean = new LinkedHashSet<>();
        for (String p : phrases) {
            if (p != null && !p.trim().isEmpty()) {
                clean.add(p.trim().toLowerCase(Locale.US));
            }
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
        prefs.edit().putString(PREF_CUSTOM_PHRASES, String.join("|", clean)).apply();
    }

    public static void saveSensitivity(@NonNull Context context, @NonNull Sensitivity sensitivity) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
        prefs.edit().putString(PREF_SENSITIVITY, sensitivity.name()).apply();
    }

    public static List<String> parsePhraseCsv(String raw) {
        List<String> list = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return list;
        }
        for (String token : raw.split("\\|")) {
            if (token != null && !token.trim().isEmpty()) {
                list.add(token.trim().toLowerCase(Locale.US));
            }
        }
        return list;
    }

    public List<String> getCustomEmergencyPhrases() {
        return customEmergencyPhrases;
    }

    public Sensitivity getSensitivity() {
        return sensitivity;
    }

    public long getFalsePositiveCooldownMs() {
        return falsePositiveCooldownMs;
    }

    public boolean isRecordingConsented() {
        return recordingConsented;
    }
}
