package com.example.woshield;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.*;

/**
 * Verifies Module 4 (NightShift Navigator) honesty & data verification invariants:
 * unverified/synthetic safe places are never promoted to VERIFIED,
 * expired verifications degrade to OUTDATED/false, and unknown destinations return null.
 */
public class NightShiftAndSafePlaceTest {

    @Test
    public void nightOwlRecord_neverMarksSyntheticOrUnsourcedAsVerified() {
        NightOwlRecord syntheticRecord = new NightOwlRecord(
                "SYN_1", "Nagpur", "hospital", "Mock Care ER", "Central",
                "hospital", "Unknown hours", "verified", "https://example.org",
                21.1458, 79.0882, "2026-01-01", "unknown", true,
                "approximate", "Synthetic", 0L, ""
        );
        assertEquals("UNVERIFIED", syntheticRecord.verificationStatus);
        assertFalse(syntheticRecord.isVerified());

        NightOwlRecord noSourceRecord = new NightOwlRecord(
                "REC_2", "Pune", "pharmacy", "Unnamed Shop", "Camp",
                "pharmacy", "Check local hours", "known", "",
                18.5126, 73.8792, "2026-01-01", "unknown", false,
                "exact", "", 0L, ""
        );
        assertEquals("UNVERIFIED", noSourceRecord.verificationStatus);
        assertFalse(noSourceRecord.isVerified());

        long pastExpiry = System.currentTimeMillis() - 60_000L;
        NightOwlRecord expiredRecord = new NightOwlRecord(
                "REC_3", "Pune", "police", "Sample Post", "Main",
                "police", "24/7", "verified", "https://police.gov.in",
                18.5204, 73.8567, "2024-01-01", "open", false,
                "exact", "", pastExpiry, "112"
        );
        assertEquals("OUTDATED", expiredRecord.verificationStatus);
        assertFalse(expiredRecord.isVerified());

        long futureExpiry = System.currentTimeMillis() + 86_400_000L;
        NightOwlRecord validVerified = new NightOwlRecord(
                "REC_4", "Pune", "hospital", "Ruby Hall ER", "Sangamwadi",
                "hospital", "24/7 Verified", "verified", "https://hospital.example.org/er",
                18.5333, 73.8772, "2026-12-01", "open_24_7", false,
                "exact", "", futureExpiry, "+91-20-66455100"
        );
        assertEquals("VERIFIED", validVerified.verificationStatus);
        assertTrue(validVerified.isVerified());
    }

    @Test
    public void safePlaceAndNearbySafePlace_enforceEvidenceAndExpiryForVerifiedState() {
        long now = 1_700_000_000_000L;

        SafePlace sp = new SafePlace();
        assertEquals("UNVERIFIED", sp.getVerificationStatus());
        assertFalse(sp.isVerified(now));

        sp.setVerificationStatus("VERIFIED");
        // Missing sourceUrl & lastVerifiedAt -> must STILL be false
        assertFalse(sp.isVerified(now));

        sp.setSourceUrl("https://official.example.org/shelter/1");
        sp.setLastVerifiedAt(now - 10_000L);
        sp.setExpiresAt(now + 100_000L);
        assertTrue(sp.isVerified(now));

        // Expired timestamp revokes verified state
        assertFalse(sp.isVerified(now + 200_000L));

        NearbySafePlace nearbyUnverified = new NearbySafePlace(
                "n1", "Local Chemist", "Pharmacy", "Station Rd", 18.52, 73.85, 250f, "250 m", "", "Hours unknown", "Confirm open hours locally"
        );
        assertFalse(nearbyUnverified.isVerified());
        assertEquals("UNVERIFIED", nearbyUnverified.getVerificationStatus());
    }

    @Test
    public void mathematicalRouter_resolvesExplicitOrMatchedDestination_returnsNullWhenUnknown() {
        double[] direct = NightOwlMathematicalRouter.resolveDestinationCoordinates(
                null, "18.5204, 73.8567", 18.50, 73.85, Collections.emptyList());
        assertNotNull(direct);
        assertEquals(18.5204, direct[0], 0.0001);
        assertEquals(73.8567, direct[1], 0.0001);

        double[] matched = NightOwlMathematicalRouter.resolveDestinationCoordinates(
                null, "hinjawadi", 18.50, 73.85, Collections.emptyList());
        assertNotNull(matched);

        double[] empty = NightOwlMathematicalRouter.resolveDestinationCoordinates(
                null, "", 18.50, 73.85, Collections.emptyList());
        assertNull(empty);

        double[] unknown = NightOwlMathematicalRouter.resolveDestinationCoordinates(
                null, "Nonexistent_City_XYZ_99999", 18.50, 73.85, Collections.emptyList());
        assertNull(unknown);
    }
}
