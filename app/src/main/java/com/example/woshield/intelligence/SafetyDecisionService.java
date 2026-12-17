package com.example.woshield.intelligence;

import androidx.annotation.NonNull;

import com.example.woshield.SafetyContext;
import com.example.woshield.SafetyDecision;
import com.example.woshield.SafetyRuleConfig;

/**
 * Authoritative contract for deterministic, non-downgrading safety evaluation.
 */
public interface SafetyDecisionService {

    @NonNull
    SafetyDecision evaluateSafety(@NonNull SafetyContext context, @NonNull SafetyRuleConfig config);
}
