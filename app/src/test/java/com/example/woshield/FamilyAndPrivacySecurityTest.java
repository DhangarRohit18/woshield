package com.example.woshield;

import com.example.woshield.auth.PermissionValidator;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.*;

/**
 * Verifies Family Circle authorization, unauthorized location rejection,
 * invitation acceptance/expiry transitions, CheckIn terminal transitions,
 * privacy sharing-session expiry, and SOS override over concurrent signals.
 */
public class FamilyAndPrivacySecurityTest {

    @Test
    public void permissionValidator_enforcesOwnerAndGranularGuardianPermissions() {
        long now = 1_700_000_000_000L;
        CirclePermissions restricted = new CirclePermissions(
                true,   // canViewStatus
                false,  // canViewLocation DENIED
                false,  // canViewJourney DENIED
                true,   // canReceiveSos
                true,
                true,
                false,  // canReceiveRoutineUpdates DENIED
                now + 60_000L
        );

        // Owner always authorized for their own data
        assertTrue(PermissionValidator.canViewLiveLocation("owner_1", "owner_1", null, now));

        // Guardian can receive SOS but MUST be blocked from location and routines
        assertTrue(PermissionValidator.canReceiveSosAlerts("guard_1", "owner_1", restricted, now));
        assertFalse(PermissionValidator.canViewLiveLocation("guard_1", "owner_1", restricted, now));
        assertFalse(PermissionValidator.canViewRoutines("guard_1", "owner_1", restricted, now));

        // Null or unauthorized actor rejected
        assertFalse(PermissionValidator.canViewLiveLocation("stranger_1", "owner_1", null, now));
        assertFalse(PermissionValidator.canViewLiveLocation(null, "owner_1", restricted, now));
    }

    @Test
    public void permissionValidator_andCirclePermissions_rejectExpiredGrants() {
        long pastExpiry = System.currentTimeMillis() - 10_000L;
        CirclePermissions expiredPerms = new CirclePermissions(
                true, true, true, true, true, true, true, pastExpiry
        );

        assertTrue(expiredPerms.isExpired());
        assertFalse(expiredPerms.isCanViewLocation());
        assertFalse(expiredPerms.isCanReceiveSos());
        assertFalse(PermissionValidator.canViewLiveLocation("guard_1", "owner_1", expiredPerms, System.currentTimeMillis()));
    }

    @Test
    public void sharingSession_transitionsToExpiredWhenDeadlinePasses() {
        SharingSession activeSession = new SharingSession(
                "sess_1",
                "owner_1",
                "Late Walk Home",
                Collections.singletonList("guard_1"),
                Collections.singletonList("Mom"),
                System.currentTimeMillis() + 300_000L
        );
        assertTrue(activeSession.isActive());
        assertFalse(activeSession.isExpired());
        assertEquals(SharingSession.STATUS_ACTIVE, activeSession.getStatus());

        SharingSession expiredSession = new SharingSession(
                "sess_2",
                "owner_1",
                "Past Walk",
                Collections.singletonList("guard_1"),
                Collections.singletonList("Mom"),
                System.currentTimeMillis() - 5_000L
        );
        assertFalse(expiredSession.isActive());
        assertTrue(expiredSession.isExpired());
        assertEquals(SharingSession.STATUS_EXPIRED, expiredSession.getStatus());
    }

    @Test
    public void circleInvitation_validatesPendingAcceptAndExpiry() {
        CircleInvitation inv = new CircleInvitation(
                "inv_1",
                "sender_uid",
                "Alex",
                "alex@example.com",
                "GUARDIAN@EXAMPLE.COM",
                "9876543210",
                new CirclePermissions()
        );
        assertEquals(CircleInvitation.STATUS_PENDING, inv.getStatus());
        assertEquals("guardian@example.com", inv.getRecipientEmail());
        assertFalse(inv.isExpired());

        inv.setExpiresAt(System.currentTimeMillis() - 1000L);
        assertTrue(inv.isExpired());

        inv.setStatus(CircleInvitation.STATUS_ACCEPTED);
        assertFalse(inv.isExpired());
    }

    @Test
    public void checkInTransitions_areTerminalOnceResolved() {
        CheckIn checkIn = new CheckIn("chk_1", "owner_1", "r1", "Night Return", "j1", "Return safe",
                System.currentTimeMillis() + 600_000L);

        assertTrue(checkIn.canTransitionTo(CheckIn.STATUS_CONFIRMED_SAFE));
        checkIn.setStatus(CheckIn.STATUS_MISSED);
        assertTrue(checkIn.isTerminal());
        // Must not allow downgrading back after missed
        assertFalse(checkIn.canTransitionTo(CheckIn.STATUS_CONFIRMED_SAFE));
    }

    @Test
    public void safetyIntelligence_explicitSosOverridesStaleGpsAndMissedCheckIn() {
        SafetyIntelligenceEngine engine = new SafetyIntelligenceEngine();
        SafetyRuleConfig config = SafetyRuleConfig.defaultConfig();
        long now = 1_700_000_000_000L;

        SafetyContext ctx = new SafetyContext();
        ctx.setOwnerUid("owner_1");
        ctx.setLocationAvailable(false);
        ctx.setMissedCheckIn(true);
        ctx.setExplicitAssistanceActive(true);
        ctx.setExplicitSosActive(true);

        SafetyDecision decision = engine.evaluate(ctx, config, null, now);
        assertEquals(SafetyDecision.OUTCOME_EMERGENCY_ACTIVE, decision.getOutcome());
        assertEquals(SafetyDecision.RULE_EXPLICIT_SOS, decision.getTriggeringRule());

        FamilyMember staleMember = new FamilyMember();
        staleMember.setSharingActive(true);
        staleMember.setLocationTimestamp(now - (45 * 60 * 1000L));
        assertTrue(staleMember.isLocationStale());
    }
}
