package com.example.woshield;

import com.example.woshield.core.UnifiedLocationManager;
import com.example.woshield.data.local.PendingEmergencyEventEntity;
import com.example.woshield.emergency.AlertIdGenerator;
import com.example.woshield.emergency.DuplicateAlertSuppressor;
import com.example.woshield.emergency.EmergencyOutboxSyncWorker;
import com.example.woshield.emergency.MeshPacketValidator;
import com.google.firebase.firestore.FieldValue;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

/**
 * Verifies Emergency Core deduplication, non-downgrading SOS priority,
 * unique alert ID generation, SMS delivery tracking states, coordinate bounds,
 * and BLE/UDP mesh packet security (integrity, replay protection, rate limiting).
 */
public class EmergencyReliabilityTest {

    @Test
    public void duplicateSuppressor_blocksBurstSamePriority_butNeverBlocksManualSos() {
        DuplicateAlertSuppressor suppressor = new DuplicateAlertSuppressor(15_000L, 4_000L);
        long t0 = 1_700_000_000_000L;

        assertFalse(suppressor.shouldSuppress("uid_1", "VOICE_THREAT", t0, "a1"));
        assertTrue(suppressor.shouldSuppress("uid_1", "VOICE_THREAT", t0 + 2_000L, "a2"));

        // Manual SOS must override lower-priority cooldown immediately
        assertFalse(suppressor.shouldSuppress("uid_1", "MANUAL_SOS_HOLD", t0 + 2_500L, "a3"));

        // Duplicate manual tap within 4s debounce is suppressed
        assertTrue(suppressor.shouldSuppress("uid_1", "MANUAL_SOS_HOLD", t0 + 3_500L, "a4"));

        // After manual debounce window elapses, fresh trigger succeeds
        assertFalse(suppressor.shouldSuppress("uid_1", "MANUAL_SOS_HOLD", t0 + 8_000L, "a5"));
    }

    @Test
    public void alertIdGenerator_generatesUniqueFirebaseSafeIds() {
        String id1 = AlertIdGenerator.nextAlertId("user_abc", "MANUAL_SOS", 1_700_000_000_000L);
        String id2 = AlertIdGenerator.nextAlertId("user_abc", "MANUAL_SOS", 1_700_000_000_000L);

        assertTrue(AlertIdGenerator.isValidAlertId(id1));
        assertTrue(AlertIdGenerator.isValidAlertId(id2));
        assertNotEquals(id1, id2);
        assertFalse(AlertIdGenerator.isValidAlertId(""));
        assertFalse(AlertIdGenerator.isValidAlertId("bad/key"));
    }

    @Test
    public void pendingEmergencyEntity_distinguishesSentFromDelivered() {
        PendingEmergencyEventEntity entity = new PendingEmergencyEventEntity(
                "ws_1700000000_sos_123456_abc123",
                "uid_owner",
                "POWER_BUTTON",
                "3x Power Press",
                18.5204,
                73.8567,
                12.0f,
                true,
                1_700_000_000_000L,
                null
        );

        assertEquals(PendingEmergencyEventEntity.DISPATCH_PENDING, entity.dispatchStatus);
        assertEquals(PendingEmergencyEventEntity.SMS_NOT_SENT, entity.smsDeliveryStatus);
        assertNotEquals(PendingEmergencyEventEntity.SMS_SENT, PendingEmergencyEventEntity.SMS_DELIVERED);
        assertNotEquals(PendingEmergencyEventEntity.SMS_SENT, PendingEmergencyEventEntity.SMS_FAILED);
    }

    @Test
    public void locationValidator_rejectsZeroOutOfRangeAndNaN() {
        assertFalse(UnifiedLocationManager.isValidLatLng(0.0, 0.0));
        assertFalse(UnifiedLocationManager.isValidLatLng(Double.NaN, 73.8));
        assertFalse(UnifiedLocationManager.isValidLatLng(18.5, Double.POSITIVE_INFINITY));
        assertFalse(UnifiedLocationManager.isValidLatLng(95.0, 73.8));
        assertFalse(UnifiedLocationManager.isValidLatLng(18.5, -181.0));
        assertTrue(UnifiedLocationManager.isValidLatLng(18.5204, 73.8567));
    }

    @Test
    public void meshPacketValidator_verifiesDigest_blocksReplayAndTamperAndRateLimits() throws Exception {
        MeshPacketValidator validator = new MeshPacketValidator();
        long now = 1_700_000_100_000L;

        String rawJson = MeshPacketValidator.encodePacketJson(
                "ws_1700000100_sos_abc123_112233",
                "sender_device_xyz",
                19.0760,
                72.8777,
                "Emergency Help",
                now
        );

        // No raw phone/email leakage in packet
        assertFalse(rawJson.contains("@"));

        // Valid packet accepted and canonical Google Maps URL constructed
        MeshPacketValidator.ValidationResult valid = validator.validateIncomingJson(rawJson, "receiver_device_1", now);
        assertTrue(valid.valid);
        assertNotNull(valid.packet);
        assertTrue(valid.packet.safeMapUrl.startsWith("https://www.google.com/maps/search/?api=1&query=19.076000,72.877700"));

        // Replay of same alertId rejected
        MeshPacketValidator.ValidationResult replay = validator.validateIncomingJson(rawJson, "receiver_device_1", now + 1000L);
        assertFalse(replay.valid);
        assertTrue(replay.replayDetected);

        // Self-originated packet rejected
        MeshPacketValidator.ValidationResult self = validator.validateIncomingJson(rawJson, "sender_device_xyz", now);
        assertFalse(self.valid);

        // Expired timestamp (>120s window) rejected
        MeshPacketValidator.ValidationResult stale = validator.validateIncomingJson(rawJson, "receiver_device_2", now + 300_000L);
        assertFalse(stale.valid);

        // Tampered coordinate fails SHA-256 digest check
        String tampered = rawJson.replace("19.076", "19.999");
        MeshPacketValidator.ValidationResult tamperedRes = validator.validateIncomingJson(tampered, "receiver_device_2", now);
        assertFalse(tamperedRes.valid);

        // Rate limiting: >5 distinct packets in 60s from same sender triggers rateLimit
        for (int i = 1; i <= 5; i++) {
            String pkt = MeshPacketValidator.encodePacketJson(
                    "ws_burst_" + i,
                    "burst_sender",
                    19.0760,
                    72.8777,
                    "SOS",
                    now + i
            );
            MeshPacketValidator.ValidationResult r = validator.validateIncomingJson(pkt, "receiver_device_1", now + i);
            assertTrue("Packet #" + i + " should be allowed", r.valid);
        }
        String sixthPkt = MeshPacketValidator.encodePacketJson(
                "ws_burst_6", "burst_sender", 19.0760, 72.8777, "SOS", now + 6);
        MeshPacketValidator.ValidationResult sixth = validator.validateIncomingJson(sixthPkt, "receiver_device_1", now + 6);
        assertFalse(sixth.valid);
        assertTrue(sixth.rateLimited);
    }

    @Test
    public void outboxPayload_containsFirestoreRequiredFields() {
        PendingEmergencyEventEntity event = new PendingEmergencyEventEntity(
                "ws_1700000200_sos_112233_abcdef",
                "uid_owner_1",
                "MANUAL_SOS_HOLD",
                "User held SOS button",
                18.4628,
                73.8649,
                8.5f,
                true,
                1_700_000_200_000L,
                "https://example.com/evidence.m4a"
        );
        Map<String, Object> payload = EmergencyOutboxSyncWorker.buildFirebaseAlertPayload(event, "uid_owner_1");
        assertEquals("ws_1700000200_sos_112233_abcdef", payload.get("alertId"));
        assertEquals("uid_owner_1", payload.get("ownerUid"));
        assertEquals("MANUAL_SOS_HOLD", payload.get("triggerSource"));
        assertEquals(1_700_000_200_000L, payload.get("timestamp"));
        assertEquals(1_700_000_200_000L, payload.get("timestampMs"));
        assertEquals("ACTIVE", payload.get("status"));
        assertEquals("ANDROID_APP", payload.get("sourceDevice"));
        assertTrue(payload.get("serverTimestamp") instanceof FieldValue);
        assertEquals("https://example.com/evidence.m4a", payload.get("evidenceRef"));
    }
}
