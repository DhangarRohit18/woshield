package com.example.woshield;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Verifies generalized personal-safety prompts, offline guidance, and multi-scenario threat detection.
 */
public class GeneralSafetyScopeTest {

    @Test
    public void groqSystemPrompt_targetsGeneralPersonsAndUnifiedHelplines() {
        String prompt = GroqSafetyService.SYSTEM_SAFETY_PROMPT.toLowerCase();
        assertTrue(prompt.contains("commuters"));
        assertTrue(prompt.contains("seniors"));
        assertTrue(prompt.contains("students"));
        assertTrue(prompt.contains("112"));
        assertTrue(prompt.contains("108"));
        assertFalse(prompt.contains("empowher"));
    }

    @Test
    public void groqOfflineHelplines_coversAllEmergencyAndCivicNumbers() {
        String reply = GroqSafetyService.generateIntelligentSafetyResponse("emergency helpline numbers");
        assertTrue(reply.contains("112"));
        assertTrue(reply.contains("100"));
        assertTrue(reply.contains("108"));
        assertTrue(reply.contains("101"));
        assertTrue(reply.contains("14567"));
        assertTrue(reply.contains("1930"));
        assertTrue(reply.contains("1098"));
        assertFalse(reply.toLowerCase().contains("empowher"));
    }

    @Test
    public void surakshaVoiceAi_detectsMedicalAssaultAndGeneralEmergencyPhrases() {
        SurakshaVoiceAI voiceAi = new SurakshaVoiceAI();
        assertEquals("EMERGENCY", voiceAi.getThreatCategory("Please call an ambulance right now"));
        assertEquals("EMERGENCY", voiceAi.getThreatCategory("This is a medical emergency"));
        assertEquals("THREAT", voiceAi.getThreatCategory("Stop following me"));
        assertEquals("DOMESTIC_ABUSE", voiceAi.getThreatCategory("he is abusing me"));
        assertEquals("DOMESTIC_ABUSE", voiceAi.getThreatCategory("she is hurting me"));
    }

    @Test
    public void surakshaVoiceAi_detectsBullyingHarassmentAndHindiEmergencyPhrases() {
        SurakshaVoiceAI voiceAi = new SurakshaVoiceAI();
        assertEquals("BULLYING", voiceAi.getThreatCategory("Please stop bullying me right now"));
        assertEquals("HARASSMENT", voiceAi.getThreatCategory("Stop harassing me"));
        assertEquals("THREAT", voiceAi.getThreatCategory("Stop threatening me"));
        assertEquals("EMERGENCY", voiceAi.getThreatCategory("Mujhe bachao koi"));

        com.example.woshield.voice.VoiceProtectionConfig customCfg =
                new com.example.woshield.voice.VoiceProtectionConfig(
                        java.util.Collections.singletonList("code red"),
                        com.example.woshield.voice.VoiceProtectionConfig.Sensitivity.MEDIUM,
                        20_000L,
                        true
                );
        SurakshaVoiceAI customVoiceAi = new SurakshaVoiceAI(customCfg);
        assertEquals("CUSTOM_EMERGENCY", customVoiceAi.getThreatCategory("Whispering code red now"));
    }
}
