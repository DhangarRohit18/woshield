package com.example.woshield.checkin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.CheckIn;
import com.example.woshield.Routine;
import com.example.woshield.SafetyContext;
import com.example.woshield.SafetyDecision;
import com.example.woshield.core.ResultCallback;

/**
 * Authoritative Smart Check-In & Journey Monitoring service contract (Module 5).
 */
public interface CheckInService {

    void startJourneyCheckIn(@NonNull String routineTitle, int durationMinutes, @Nullable String reason, @NonNull ResultCallback<CheckIn> callback);

    void confirmSafeArrival(@NonNull String checkInId, @NonNull ResultCallback<Void> callback);

    @NonNull
    SafetyDecision evaluateJourneyProgress(@Nullable Routine routine, @NonNull SafetyContext currentContext);
}
