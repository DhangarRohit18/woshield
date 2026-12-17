package com.example.woshield.voice;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Contract for Suraksha Voice AI distress classification and false-positive management.
 */
public interface VoiceThreatEngine {

    @NonNull
    VoicePredictionResult analyzeTranscript(@Nullable String transcript, long timestampMs, boolean manualSosActive);

    void reportFalsePositive(long timestampMs);

    void updateConfig(@NonNull VoiceProtectionConfig config);
}
