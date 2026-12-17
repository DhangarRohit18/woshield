package com.example.woshield.checkin;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.CheckIn;
import com.example.woshield.CheckInRepository;
import com.example.woshield.CheckInScheduler;
import com.example.woshield.Routine;
import com.example.woshield.SafetyContext;
import com.example.woshield.SafetyDecision;
import com.example.woshield.SafetyRuleConfig;
import com.example.woshield.core.ResultCallback;
import com.example.woshield.core.ServiceLocator;
import com.example.woshield.emergency.EmergencyDispatchService;
import com.example.woshield.intelligence.UnifiedSafetyIntelligenceEngine;

/**
 * Coordinates Smart Check-In lifecycles, deterministic Safety Intelligence journey monitoring,
 * pre-escalation warnings, and automatic overdue escalations through EmergencyDispatcher.
 */
public class SmartCheckInManager implements CheckInService {

    private final Context appContext;
    private final CheckInRepository repository;
    private final UnifiedSafetyIntelligenceEngine intelligenceEngine;

    public SmartCheckInManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.repository = new CheckInRepository();
        this.intelligenceEngine = new UnifiedSafetyIntelligenceEngine();
    }

    @Override
    public void startJourneyCheckIn(
            @NonNull String routineTitle,
            int durationMinutes,
            @Nullable String reason,
            @NonNull ResultCallback<CheckIn> callback) {
        long now = System.currentTimeMillis();
        long deadlineMs = now + (Math.max(1, durationMinutes) * 60_000L);
        CheckIn checkIn = new CheckIn();
        checkIn.setRoutineTitle(routineTitle);
        checkIn.setReason(reason != null ? reason : ("Journey: " + routineTitle));
        checkIn.setCreatedAt(now);
        checkIn.setDeadlineAt(deadlineMs);
        checkIn.setStatus(CheckIn.STATUS_PENDING);

        repository.createCheckIn(checkIn, new CheckInRepository.RepositoryCallback<CheckIn>() {
            @Override
            public void onSuccess(CheckIn result) {
                CheckInScheduler.scheduleDeadline(appContext, result);
                callback.onSuccess(result);
            }

            @Override
            public void onError(String errorMessage) {
                callback.onError(errorMessage);
            }
        });
    }

    @Override
    public void confirmSafeArrival(@NonNull String checkInId, @NonNull ResultCallback<Void> callback) {
        repository.respondCheckIn(
                checkInId,
                CheckIn.STATUS_CONFIRMED_SAFE,
                "Confirmed safe arrival",
                0.0,
                0.0,
                new CheckInRepository.RepositoryCallback<CheckIn>() {
                    @Override
                    public void onSuccess(CheckIn result) {
                        CheckInScheduler.cancelDeadline(appContext, checkInId);
                        callback.onSuccess(null);
                    }

                    @Override
                    public void onError(String errorMessage) {
                        callback.onError(errorMessage);
                    }
                }
        );
    }

    @NonNull
    @Override
    public SafetyDecision evaluateJourneyProgress(@Nullable Routine routine, @NonNull SafetyContext currentContext) {
        SafetyDecision decision = intelligenceEngine.evaluateSafety(currentContext, new SafetyRuleConfig());
        if (SafetyDecision.OUTCOME_EMERGENCY_ACTIVE.equals(decision.getOutcome())
                || SafetyDecision.ACTION_SOS_ACTIVE.equals(decision.getActionTaken())) {
            ServiceLocator.getInstance(appContext).getEmergencyDispatcher().dispatchEmergency(
                    new EmergencyDispatchService.EmergencyRequest(
                            "CHECKIN_INTELLIGENCE_ESCALATION",
                            decision.getExplanation() != null ? decision.getExplanation() : "Overdue/Emergency escalation",
                            null,
                            null,
                            currentContext.getLatitude(),
                            currentContext.getLongitude(),
                            currentContext.getAccuracyMeters(),
                            currentContext.isLocationAvailable(),
                            true
                    ),
                    null
            );
        }
        return decision;
    }
}
