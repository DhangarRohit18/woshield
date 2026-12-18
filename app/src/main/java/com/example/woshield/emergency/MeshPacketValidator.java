package com.example.woshield.emergency;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.woshield.core.UnifiedLocationManager;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Explicit versioned packet codec, validator, rate limiter, and replay guard for offline
 * Wi-Fi/BLE SOS broadcasts. Enforces data minimization (no personal email/phone in clear)
 * and builds Maps URIs strictly from validated coordinates.
 */
public final class MeshPacketValidator {

    public static final int PROTOCOL_VERSION = 1;
    public static final String PACKET_TYPE = "WOSHIELD_OFFLINE_SOS_V1";
    public static final String LEGACY_PACKET_TYPE = "SAFEVAANI_OFFLINE_SOS";
    public static final long MAX_CLOCK_SKEW_MS = 120_000L;
    public static final long RATE_WINDOW_MS = 60_000L;
    public static final int MAX_PACKETS_PER_SENDER_PER_WINDOW = 5;

    public static final class ValidatedPacket {
        public final int version;
        public final String alertId;
        public final String senderFingerprint;
        public final long timestampMs;
        public final String nonce;
        public final double latitude;
        public final double longitude;
        public final String reason;
        public final String safeMapUrl;

        public ValidatedPacket(
                int version,
                @NonNull String alertId,
                @NonNull String senderFingerprint,
                long timestampMs,
                @NonNull String nonce,
                double latitude,
                double longitude,
                @NonNull String reason,
                @NonNull String safeMapUrl) {
            this.version = version;
            this.alertId = alertId;
            this.senderFingerprint = senderFingerprint;
            this.timestampMs = timestampMs;
            this.nonce = nonce;
            this.latitude = latitude;
            this.longitude = longitude;
            this.reason = reason;
            this.safeMapUrl = safeMapUrl;
        }
    }

    public static final class ValidationResult {
        public final boolean valid;
        public final boolean replayDetected;
        public final boolean rateLimited;
        public final String rejectReason;
        public final ValidatedPacket packet;

        private ValidationResult(boolean valid, boolean replayDetected, boolean rateLimited,
                                 String rejectReason, ValidatedPacket packet) {
            this.valid = valid;
            this.replayDetected = replayDetected;
            this.rateLimited = rateLimited;
            this.rejectReason = rejectReason;
            this.packet = packet;
        }

        public static ValidationResult accepted(@NonNull ValidatedPacket packet) {
            return new ValidationResult(true, false, false, null, packet);
        }

        public static ValidationResult rejected(String reason, boolean replay, boolean rateLimit) {
            return new ValidationResult(false, replay, rateLimit, reason, null);
        }
    }

    private final Set<String> seenPacketIds = Collections.synchronizedSet(new HashSet<>());
    private final Map<String, long[]> senderRateBuckets = new HashMap<>();

    @NonNull
    public static String encodePacketJson(
            @NonNull String alertId,
            @NonNull String senderDeviceId,
            double latitude,
            double longitude,
            @Nullable String reason,
            long timestampMs) throws Exception {

        String safeAlertId = sanitizeText(alertId, 64);
        String senderFp = fingerprint(senderDeviceId);
        String nonce = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String safeReason = sanitizeText(reason != null ? reason : "Emergency SOS", 120);
        String canonical = buildCanonicalString(PROTOCOL_VERSION, safeAlertId, senderFp, timestampMs, nonce, latitude, longitude);
        String integrityTag = sha256Hex(canonical);

        JsonObject json = new JsonObject();
        json.addProperty("v", PROTOCOL_VERSION);
        json.addProperty("type", PACKET_TYPE);
        json.addProperty("alertId", safeAlertId);
        json.addProperty("senderFp", senderFp);
        json.addProperty("timestamp", timestampMs);
        json.addProperty("nonce", nonce);
        json.addProperty("latitude", latitude);
        json.addProperty("longitude", longitude);
        json.addProperty("reason", safeReason);
        json.addProperty("digest", integrityTag);
        return json.toString();
    }

    @NonNull
    public synchronized ValidationResult validateIncomingJson(
            @Nullable String jsonStr,
            @Nullable String localDeviceId,
            long nowMs) {
        if (jsonStr == null || jsonStr.trim().isEmpty() || jsonStr.length() > 2048) {
            return ValidationResult.rejected("Empty or oversized packet", false, false);
        }
        try {
            JsonElement parsed = JsonParser.parseString(jsonStr);
            if (!parsed.isJsonObject()) {
                return ValidationResult.rejected("Malformed JSON packet", false, false);
            }
            JsonObject json = parsed.getAsJsonObject();
            String type = json.has("type") && !json.get("type").isJsonNull() ? json.get("type").getAsString() : "";
            int version = json.has("v") && !json.get("v").isJsonNull() ? json.get("v").getAsInt() : 1;
            if (!PACKET_TYPE.equals(type) && !LEGACY_PACKET_TYPE.equals(type)) {
                return ValidationResult.rejected("Unsupported packet type", false, false);
            }

            String alertId = sanitizeText(json.has("alertId") && !json.get("alertId").isJsonNull() ? json.get("alertId").getAsString() : "", 64);
            String rawSender = json.has("senderFp") && !json.get("senderFp").isJsonNull()
                    ? json.get("senderFp").getAsString()
                    : fingerprint(json.has("senderDeviceId") && !json.get("senderDeviceId").isJsonNull() ? json.get("senderDeviceId").getAsString() : "");
            String senderFp = sanitizeText(rawSender, 32);
            if (alertId.isEmpty() || senderFp.isEmpty()) {
                return ValidationResult.rejected("Missing alertId or sender fingerprint", false, false);
            }

            if (localDeviceId != null && !localDeviceId.isEmpty() && senderFp.equals(fingerprint(localDeviceId))) {
                return ValidationResult.rejected("Self-originated packet ignored", false, false);
            }

            long ts = json.has("timestamp") && !json.get("timestamp").isJsonNull() ? json.get("timestamp").getAsLong() : 0L;
            if (ts <= 0L || Math.abs(nowMs - ts) > MAX_CLOCK_SKEW_MS) {
                return ValidationResult.rejected("Packet timestamp outside freshness window", true, false);
            }

            double lat = json.has("latitude") && !json.get("latitude").isJsonNull() ? json.get("latitude").getAsDouble() : Double.NaN;
            double lon = json.has("longitude") && !json.get("longitude").isJsonNull() ? json.get("longitude").getAsDouble() : Double.NaN;
            if (!UnifiedLocationManager.isValidLatLng(lat, lon)) {
                return ValidationResult.rejected("Invalid packet coordinates", false, false);
            }

            String nonce = sanitizeText(json.has("nonce") && !json.get("nonce").isJsonNull() ? json.get("nonce").getAsString() : "", 32);
            if (PACKET_TYPE.equals(type)) {
                if (nonce.isEmpty()) {
                    return ValidationResult.rejected("Missing replay nonce", false, false);
                }
                String suppliedDigest = json.has("digest") && !json.get("digest").isJsonNull() ? json.get("digest").getAsString() : "";
                String expectedDigest = sha256Hex(buildCanonicalString(version, alertId, senderFp, ts, nonce, lat, lon));
                if (!expectedDigest.equalsIgnoreCase(suppliedDigest)) {
                    return ValidationResult.rejected("Packet integrity digest mismatch", false, false);
                }
            }

            String dedupKey = alertId + ":" + senderFp;
            if (!seenPacketIds.add(dedupKey)) {
                return ValidationResult.rejected("Replay packet rejected", true, false);
            }

            if (isRateLimited(senderFp, nowMs)) {
                return ValidationResult.rejected("Sender rate limit exceeded", false, true);
            }

            String safeReason = sanitizeText(json.has("reason") && !json.get("reason").isJsonNull() ? json.get("reason").getAsString() : "Emergency SOS Alert", 120);
            String safeMapUrl = String.format(Locale.US,
                    "https://www.google.com/maps/search/?api=1&query=%.6f,%.6f", lat, lon);

            return ValidationResult.accepted(new ValidatedPacket(
                    version, alertId, senderFp, ts, nonce, lat, lon, safeReason, safeMapUrl));
        } catch (Exception e) {
            return ValidationResult.rejected("Malformed JSON packet", false, false);
        }
    }

    private boolean isRateLimited(@NonNull String senderFp, long nowMs) {
        long[] bucket = senderRateBuckets.get(senderFp);
        if (bucket == null || (nowMs - bucket[0]) > RATE_WINDOW_MS) {
            senderRateBuckets.put(senderFp, new long[]{nowMs, 1L});
            return false;
        }
        if (bucket[1] >= MAX_PACKETS_PER_SENDER_PER_WINDOW) {
            return true;
        }
        bucket[1] += 1L;
        return false;
    }

    @NonNull
    public static String fingerprint(@Nullable String rawId) {
        if (rawId == null || rawId.trim().isEmpty()) {
            return "";
        }
        return sha256Hex(rawId.trim()).substring(0, 16);
    }

    private static String buildCanonicalString(int v, String alertId, String senderFp, long ts,
                                               String nonce, double lat, double lon) {
        return String.format(Locale.US, "%d|%s|%s|%d|%s|%.6f|%.6f",
                v, alertId, senderFp, ts, nonce, lat, lon);
    }

    private static String sha256Hex(@NonNull String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format(Locale.US, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static String sanitizeText(@Nullable String raw, int maxLen) {
        if (raw == null) return "";
        String trimmed = raw.replaceAll("[\\r\\n\\t]", " ").trim();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }
}
