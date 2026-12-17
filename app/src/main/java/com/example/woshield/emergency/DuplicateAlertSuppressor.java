package com.example.woshield.emergency;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Suppresses redundant emergency/warning bursts within configurable cooldown windows while
 * enforcing the non-downgrading hierarchy (Manual SOS is never blocked by AI/warning triggers).
 */
public class DuplicateAlertSuppressor {

    public static final int PRIORITY_INFO = 10;
    public static final int PRIORITY_ASSISTANCE = 20;
    public static final int PRIORITY_AUTO_SOS = 30;
    public static final int PRIORITY_MANUAL_SOS = 100;

    public static final long DEFAULT_COOLDOWN_MS = 15_000L;
    public static final long MANUAL_DEBOUNCE_MS = 4_000L;

    private static final class DispatchEntry {
        final long timestampMs;
        final int priority;
        final String alertId;

        DispatchEntry(long timestampMs, int priority, String alertId) {
            this.timestampMs = timestampMs;
            this.priority = priority;
            this.alertId = alertId;
        }
    }

    private final long defaultCooldownMs;
    private final long manualDebounceMs;
    private final Map<String, DispatchEntry> recentByOwner = new HashMap<>();

    public DuplicateAlertSuppressor() {
        this(DEFAULT_COOLDOWN_MS, MANUAL_DEBOUNCE_MS);
    }

    public DuplicateAlertSuppressor(long defaultCooldownMs, long manualDebounceMs) {
        this.defaultCooldownMs = Math.max(0L, defaultCooldownMs);
        this.manualDebounceMs = Math.max(0L, manualDebounceMs);
    }

    public synchronized boolean shouldSuppress(
            @Nullable String ownerKey,
            @Nullable String triggerSource,
            long nowMs,
            @NonNull String candidateAlertId) {

        String normalizedOwner = (ownerKey == null || ownerKey.trim().isEmpty()) ? "_global_" : ownerKey.trim();
        int candidatePriority = resolvePriority(triggerSource);
        DispatchEntry previous = recentByOwner.get(normalizedOwner);

        if (previous != null) {
            long elapsed = nowMs - previous.timestampMs;
            if (elapsed < 0) {
                elapsed = 0;
            }
            if (candidatePriority > previous.priority) {
                // Higher-priority trigger (e.g. Manual SOS after an Assistance or Voice alert) must never be blocked.
                recentByOwner.put(normalizedOwner, new DispatchEntry(nowMs, candidatePriority, candidateAlertId));
                return false;
            }
            long window = (candidatePriority == PRIORITY_MANUAL_SOS) ? manualDebounceMs : defaultCooldownMs;
            if (elapsed < window) {
                return true;
            }
        }

        recentByOwner.put(normalizedOwner, new DispatchEntry(nowMs, candidatePriority, candidateAlertId));
        return false;
    }

    public synchronized void clearForOwner(@Nullable String ownerKey) {
        if (ownerKey == null) {
            recentByOwner.clear();
        } else {
            recentByOwner.remove(ownerKey.trim());
        }
    }

    public static int resolvePriority(@Nullable String triggerSource) {
        if (triggerSource == null) {
            return PRIORITY_AUTO_SOS;
        }
        String norm = triggerSource.trim().toUpperCase(Locale.US);
        if (norm.contains("MANUAL") || norm.equals("SOS") || norm.contains("QUICK_SOS") || norm.contains("HOLD")) {
            return PRIORITY_MANUAL_SOS;
        }
        if (norm.contains("POWER") || norm.contains("SHAKE") || norm.contains("VOICE") || norm.contains("BUZZER") || norm.contains("CHECKIN") || norm.contains("OVERDUE")) {
            return PRIORITY_AUTO_SOS;
        }
        if (norm.contains("ASSIST") || norm.contains("DEVIATION") || norm.contains("DELAY")) {
            return PRIORITY_ASSISTANCE;
        }
        return PRIORITY_INFO;
    }
}
