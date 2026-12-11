package com.example.woshield;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Normalizes emergency phone numbers and formats clear, GSM-7 compatible SOS SMS payloads.
 */
public final class EmergencyMessageFormatter {

    private static final Pattern DIALABLE_NUMBER_PATTERN = Pattern.compile("^\\+?[0-9]{10,15}$");

    private EmergencyMessageFormatter() {
    }

    /**
     * Strips formatting whitespace/punctuation and returns a dialable number, or {@code null} if invalid.
     */
    public static String normalizeDialableNumber(String rawNumber) {
        if (rawNumber == null) {
            return null;
        }
        String cleaned = rawNumber.trim().replaceAll("[\\s\\-()]+", "");
        if (!DIALABLE_NUMBER_PATTERN.matcher(cleaned).matches()) {
            return null;
        }
        return cleaned;
    }

    /**
     * Parses the saved emergency contacts JSON array and returns deduplicated valid numbers in order.
     */
    public static List<String> extractValidNumbers(String contactsJson) {
        Set<String> uniqueNumbers = new LinkedHashSet<>();
        if (contactsJson == null || contactsJson.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            JsonElement root = JsonParser.parseString(contactsJson);
            if (!root.isJsonArray()) {
                return new ArrayList<>();
            }
            JsonArray array = root.getAsJsonArray();
            for (JsonElement element : array) {
                if (element == null || !element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                JsonElement numberElement = obj.get("number");
                if (numberElement == null || numberElement.isJsonNull() || !numberElement.isJsonPrimitive()) {
                    continue;
                }
                String normalized = normalizeDialableNumber(numberElement.getAsString());
                if (normalized != null) {
                    uniqueNumbers.add(normalized);
                }
            }
        } catch (JsonSyntaxException | IllegalStateException ignored) {
            return new ArrayList<>();
        }
        return new ArrayList<>(uniqueNumbers);
    }

    /**
     * Returns {@code true} when coordinates represent a real non-zero GPS fix.
     */
    public static boolean hasValidCoordinates(double latitude, double longitude) {
        return !Double.isNaN(latitude)
                && !Double.isNaN(longitude)
                && !Double.isInfinite(latitude)
                && !Double.isInfinite(longitude)
                && (latitude != 0.0 || longitude != 0.0);
    }

    /**
     * Builds an accurate ASCII emergency SMS message so carriers keep standard 160-char GSM-7 segmentation.
     */
    public static String buildEmergencyMessage(
            String alertHeader,
            String reason,
            String details,
            double latitude,
            double longitude,
            boolean hasLocation,
            String audioUrl) {
        StringBuilder sb = new StringBuilder();
        String header = (alertHeader != null && !alertHeader.trim().isEmpty())
                ? alertHeader.trim()
                : "EMERGENCY SOS ALERT!";
        sb.append(header).append("\nI am in danger and need help.");

        if (reason != null && !reason.trim().isEmpty()) {
            sb.append("\nReason: ").append(reason.trim());
        }
        if (details != null && !details.trim().isEmpty()) {
            sb.append("\nDetails: ").append(details.trim());
        }

        if (hasLocation && hasValidCoordinates(latitude, longitude)) {
            String coords = String.format(Locale.US, "%.6f,%.6f", latitude, longitude);
            sb.append("\nLocation: https://maps.google.com/?q=").append(coords);
        } else {
            sb.append("\nLocation: Unavailable (GPS off or no fix)");
        }

        if (audioUrl != null && !audioUrl.trim().isEmpty()) {
            sb.append("\nAudio Evidence: ").append(audioUrl.trim());
        }
        return sb.toString();
    }
}
