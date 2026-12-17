package com.example.woshield.intelligence;

import androidx.annotation.NonNull;

import com.example.woshield.SafetyContext;
import com.example.woshield.SafetyDecision;
import com.example.woshield.SafetyIntelligenceEngine;
import com.example.woshield.SafetyRuleConfig;

/**
 * Authoritative bridge to the deterministic non-downgrading SafetyIntelligenceEngine.
 */
public class UnifiedSafetyIntelligenceEngine implements SafetyDecisionService {

    private final SafetyIntelligenceEngine engine = new SafetyIntelligenceEngine();

    @NonNull
    @Override
    public SafetyDecision evaluateSafety(@NonNull SafetyContext context, @NonNull SafetyRuleConfig config) {
        return engine.evaluate(context, config, null, System.currentTimeMillis());
    }
}
