package com.example.woshield.voice;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * Result of analyzing spoken text or acoustic transcript for safety distress signals.
 */
public final class VoicePredictionResult {
    public final boolean detected;
    public final String threatCategory;
    public final String matchedPhrase;
    public final double confidence;
    public final boolean suppressedByCooldown;
    public final boolean suppressedByManualSosPriority;
    public final String explanation;
    public final String source; // ON_DEVICE or CLOUD_ENRICHED

    public VoicePredictionResult(
            boolean detected,
            @Nullable String threatCategory,
            @Nullable String matchedPhrase,
            double confidence,
            boolean suppressedByCooldown,
            boolean suppressedByManualSosPriority,
            @NonNull String explanation,
            @NonNull String source) {
        this.detected = detected;
        this.threatCategory = threatCategory;
        this.matchedPhrase = matchedPhrase;
        this.confidence = confidence;
        this.suppressedByCooldown = suppressedByCooldown;
        this.suppressedByManualSosPriority = suppressedByManualSosPriority;
        this.explanation = explanation;
        this.source = source;
    }
}
