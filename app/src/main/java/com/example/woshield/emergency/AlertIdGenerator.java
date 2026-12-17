package com.example.woshield.emergency;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.UUID;

/**
 * Generates collision-resistant unique emergency alert IDs usable as idempotent Firebase keys.
 */
public final class AlertIdGenerator {

    private AlertIdGenerator() {
    }

    @NonNull
    public static String nextAlertId(@Nullable String ownerUid, @Nullable String triggerSource, long timestampMs) {
        long safeTs = timestampMs > 0 ? timestampMs : System.currentTimeMillis();
        String sourceTag = sanitizeTag(triggerSource);
        String ownerHash = shortHash(ownerUid != null ? ownerUid : "anon");
        String nonce = UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        return String.format(Locale.US, "ws_%d_%s_%s_%s", safeTs, sourceTag, ownerHash, nonce);
    }

    public static boolean isValidAlertId(@Nullable String alertId) {
        if (alertId == null || alertId.trim().isEmpty()) {
            return false;
        }
        return alertId.startsWith("ws_") && alertId.length() >= 12 && !alertId.contains("/");
    }

    private static String sanitizeTag(@Nullable String triggerSource) {
        if (triggerSource == null || triggerSource.trim().isEmpty()) {
            return "sos";
        }
        String cleaned = triggerSource.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
        if (cleaned.isEmpty()) {
            return "sos";
        }
        return cleaned.length() > 8 ? cleaned.substring(0, 8) : cleaned;
    }

    private static String shortHash(@NonNull String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return String.format(Locale.US, "%02x%02x%02x", digest[0], digest[1], digest[2]);
        } catch (Exception e) {
            return Integer.toHexString(Math.abs(input.hashCode()));
        }
    }
}
