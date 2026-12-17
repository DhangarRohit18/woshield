package com.example.woshield;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.voice.VoicePredictionResult;
import com.example.woshield.voice.VoiceProtectionConfig;
import com.example.woshield.voice.VoiceThreatEngine;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Suraksha Voice AI on-device distress classifier supporting configurable phrases,
 * sensitivity thresholds, explainable confidence scoring, and false-positive cooldowns.
 * Explicit Manual SOS always retains absolute priority.
 */
public class SurakshaVoiceAI implements VoiceThreatEngine {

    private static final class PhraseRule {
        final String category;
        final double baseConfidence;

        PhraseRule(String category, double baseConfidence) {
            this.category = category;
            this.baseConfidence = baseConfidence;
        }
    }

    private final Map<String, PhraseRule> defaultRules = new LinkedHashMap<>();
    private VoiceProtectionConfig config;
    private long falsePositiveSuppressedUntilMs = 0L;

    public SurakshaVoiceAI() {
        this(VoiceProtectionConfig.defaults());
    }

    public SurakshaVoiceAI(@NonNull VoiceProtectionConfig config) {
        this.config = config;
        // Ordered most-specific multi-word emergency phrases first
        defaultRules.put("i will kill you", new PhraseRule("VIOLENCE", 0.96));
        defaultRules.put("i am in trouble", new PhraseRule("EMERGENCY", 0.92));
        defaultRules.put("medical emergency", new PhraseRule("EMERGENCY", 0.94));
        defaultRules.put("call an ambulance", new PhraseRule("EMERGENCY", 0.94));
        defaultRules.put("call the police", new PhraseRule("EMERGENCY", 0.94));
        defaultRules.put("get your hands off me", new PhraseRule("ASSAULT", 0.93));
        defaultRules.put("he is abusing me", new PhraseRule("DOMESTIC_ABUSE", 0.94));
        defaultRules.put("she is hurting me", new PhraseRule("DOMESTIC_ABUSE", 0.94));
        defaultRules.put("he's attacking me", new PhraseRule("ASSAULT", 0.93));
        defaultRules.put("she's hitting me", new PhraseRule("ASSAULT", 0.92));
        defaultRules.put("stop following me", new PhraseRule("THREAT", 0.88));
        defaultRules.put("get away from me", new PhraseRule("THREAT", 0.84));
        defaultRules.put("get in the car", new PhraseRule("ABDUCTION", 0.80));
        defaultRules.put("don't touch me", new PhraseRule("ASSAULT", 0.86));
        defaultRules.put("leave me alone", new PhraseRule("THREAT", 0.78));
        defaultRules.put("i will hurt you", new PhraseRule("VIOLENCE", 0.90));
        defaultRules.put("let me go", new PhraseRule("ABDUCTION", 0.84));
        defaultRules.put("abduction", new PhraseRule("ABDUCTION", 0.90));
        defaultRules.put("kidnap", new PhraseRule("ABDUCTION", 0.88));
        defaultRules.put("save me", new PhraseRule("EMERGENCY", 0.88));
        defaultRules.put("emergency", new PhraseRule("EMERGENCY", 0.85));
        defaultRules.put("danger", new PhraseRule("EMERGENCY", 0.74));
        defaultRules.put("help", new PhraseRule("EMERGENCY", 0.62));
    }

    @Override
    public synchronized void updateConfig(@NonNull VoiceProtectionConfig newConfig) {
        this.config = newConfig;
    }

    @Override
    public synchronized void reportFalsePositive(long timestampMs) {
        this.falsePositiveSuppressedUntilMs = timestampMs + config.getFalsePositiveCooldownMs();
    }

    @NonNull
    @Override
    public synchronized VoicePredictionResult analyzeTranscript(
            @Nullable String transcript,
            long timestampMs,
            boolean manualSosActive) {

        if (transcript == null || transcript.trim().isEmpty()) {
            return new VoicePredictionResult(false, null, null, 0.0, false, false,
                    "Empty voice transcript; no distress phrase evaluated.", "ON_DEVICE");
        }

        String lowerText = transcript.trim().toLowerCase(Locale.US);

        if (manualSosActive) {
            return new VoicePredictionResult(false, "MANUAL_SOS_ACTIVE", null, 1.0, false, true,
                    "Explicit Manual SOS is already active and retains priority; AI voice classifier cannot cancel or alter it.",
                    "ON_DEVICE");
        }

        if (timestampMs < falsePositiveSuppressedUntilMs) {
            return new VoicePredictionResult(false, null, null, 0.0, true, false,
                    "Voice trigger suppressed temporarily following user false-positive feedback.",
                    "ON_DEVICE");
        }

        // 1. Evaluate user-configured custom emergency phrases first (high priority)
        for (String customPhrase : config.getCustomEmergencyPhrases()) {
            if (customPhrase != null && !customPhrase.isEmpty() && lowerText.contains(customPhrase)) {
                double conf = 0.95;
                return new VoicePredictionResult(
                        true,
                        "CUSTOM_EMERGENCY",
                        customPhrase,
                        conf,
                        false,
                        false,
                        String.format(Locale.US, "Matched user-configured emergency phrase '%s' (confidence=%.2f >= %.2f).",
                                customPhrase, conf, config.getSensitivity().minConfidence),
                        "ON_DEVICE"
                );
            }
        }

        // 2. Evaluate structured threat rules against configured sensitivity
        for (Map.Entry<String, PhraseRule> entry : defaultRules.entrySet()) {
            String phrase = entry.getKey();
            if (lowerText.contains(phrase)) {
                PhraseRule rule = entry.getValue();
                double minThreshold = config.getSensitivity().minConfidence;
                boolean triggered = rule.baseConfidence >= minThreshold;
                String explanation = triggered
                        ? String.format(Locale.US, "Detected %s phrase '%s' (confidence=%.2f >= threshold=%.2f).",
                                rule.category, phrase, rule.baseConfidence, minThreshold)
                        : String.format(Locale.US, "Matched low-confidence %s keyword '%s' (confidence=%.2f < %s threshold=%.2f); ignored to reduce false positives.",
                                rule.category, phrase, rule.baseConfidence, config.getSensitivity().name(), minThreshold);
                return new VoicePredictionResult(
                        triggered,
                        triggered ? rule.category : null,
                        phrase,
                        rule.baseConfidence,
                        false,
                        false,
                        explanation,
                        "ON_DEVICE"
                );
            }
        }

        return new VoicePredictionResult(false, null, null, 0.0, false, false,
                "No configured emergency or threat keywords detected.", "ON_DEVICE");
    }

    public String getThreatCategory(String text) {
        if (text == null) return null;
        VoicePredictionResult result = analyzeTranscript(text, System.currentTimeMillis(), false);
        return result.detected ? result.threatCategory : null;
    }

    public String getMatchingKeyword(String text) {
        if (text == null) return null;
        VoicePredictionResult result = analyzeTranscript(text, System.currentTimeMillis(), false);
        return result.detected ? result.matchedPhrase : null;
    }
}
