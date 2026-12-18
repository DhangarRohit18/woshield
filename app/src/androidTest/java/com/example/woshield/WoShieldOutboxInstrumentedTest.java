package com.example.woshield;

import android.content.Context;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.woshield.data.local.PendingEmergencyDao;
import com.example.woshield.data.local.PendingEmergencyEventEntity;
import com.example.woshield.data.local.ReplayGuardDao;
import com.example.woshield.data.local.ReplayGuardEntity;
import com.example.woshield.data.local.SafetyAuditLogDao;
import com.example.woshield.data.local.SafetyAuditLogEntity;
import com.example.woshield.data.local.WoShieldDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Instrumented Android tests validating Room offline emergency outbox durability,
 * SMS SENT vs DELIVERED state updates, retry idempotency, ReplayGuard persistence,
 * audit log pruning, and NightOwl CSV verification metadata parsing.
 */
@RunWith(AndroidJUnit4.class)
public class WoShieldOutboxInstrumentedTest {

    private Context context;
    private WoShieldDatabase db;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        db = Room.inMemoryDatabaseBuilder(context, WoShieldDatabase.class)
                .allowMainThreadQueries()
                .build();
    }

    @After
    public void tearDown() {
        if (db != null) {
            db.close();
        }
    }

    @Test
    public void pendingEmergencyOutbox_persistsUpsertIdempotently_andTracksSmsStates() {
        PendingEmergencyDao dao = db.pendingEmergencyDao();
        String alertId = "ws_1700000100_sos_112233_aabbcc";

        PendingEmergencyEventEntity event = new PendingEmergencyEventEntity(
                alertId,
                "uid_real_user",
                "MANUAL_SOS_HOLD",
                "Manual emergency trigger",
                18.5204,
                73.8567,
                14.0f,
                true,
                1_700_000_100_000L,
                null
        );
        event.smsDeliveryStatus = PendingEmergencyEventEntity.SMS_QUEUED;
        dao.upsert(event);

        // Retry upsert with same alertId updates rather than duplicating rows
        event.retryCount = 1;
        dao.upsert(event);

        List<PendingEmergencyEventEntity> pending = dao.getPendingCloudSyncEvents();
        assertEquals(1, pending.size());
        assertEquals(alertId, pending.get(0).alertId);
        assertEquals(1, pending.get(0).retryCount);

        // Distinguish SMS SENT vs DELIVERED
        dao.updateSmsStatus(alertId, PendingEmergencyEventEntity.SMS_SENT, 1_700_000_102_000L);
        assertEquals(PendingEmergencyEventEntity.SMS_SENT, dao.findById(alertId).smsDeliveryStatus);

        dao.updateSmsStatus(alertId, PendingEmergencyEventEntity.SMS_DELIVERED, 1_700_000_105_000L);
        assertEquals(PendingEmergencyEventEntity.SMS_DELIVERED, dao.findById(alertId).smsDeliveryStatus);

        // Sync completion removes item from pending queue
        dao.updateCloudSync(
                alertId,
                PendingEmergencyEventEntity.CLOUD_SYNCED,
                PendingEmergencyEventEntity.DISPATCH_SYNCED,
                1,
                null,
                1_700_000_110_000L
        );
        assertEquals(0, dao.getPendingCloudSyncEvents().size());
    }

    @Test
    public void replayGuardDao_rejectsDuplicatePacketId_andCountsSenderRateWindow() {
        ReplayGuardDao dao = db.replayGuardDao();
        long now = 1_700_000_200_000L;

        ReplayGuardEntity first = new ReplayGuardEntity("pkt_1", "fp_sender_1", now, now, now + 120_000L);
        long insertedRow = dao.insertIfNew(first);
        assertTrue(insertedRow > 0);

        long duplicateRow = dao.insertIfNew(new ReplayGuardEntity("pkt_1", "fp_sender_1", now, now + 500L, now + 120_000L));
        assertEquals(-1L, duplicateRow);

        assertEquals(1, dao.countRecentFromSender("fp_sender_1", now - 60_000L));
    }

    @Test
    public void safetyAuditLogDao_prunesExpiredLogs() {
        SafetyAuditLogDao dao = db.safetyAuditLogDao();
        long now = 1_700_000_300_000L;

        dao.upsert(new SafetyAuditLogEntity("log_old", "u1", "PRIVACY", "SHARE", "Expired", now - 10000L, now - 1000L, true));
        dao.upsert(new SafetyAuditLogEntity("log_new", "u1", "PRIVACY", "SHARE", "Active", now, now + 60000L, false));

        dao.pruneExpired(now);
        List<SafetyAuditLogEntity> remaining = dao.getRecentForUser("u1", 10);
        assertEquals(1, remaining.size());
        assertEquals("log_new", remaining.get(0).logId);
    }

    @Test
    public void nightOwlCsvRepository_enforcesUnverifiedBadgeOnSyntheticRecords() {
        NightOwlCsvRepository repo = NightOwlCsvRepository.getInstance(context);
        List<NightOwlRecord> records = repo.getAllRecords();
        assertFalse(records.isEmpty());
        for (NightOwlRecord r : records) {
            if (r.isSynthetic || r.sourceUrl == null || r.sourceUrl.trim().isEmpty()) {
                assertFalse("Unsourced/synthetic record must never be marked verified: " + r.recordId, r.isVerified());
            }
        }
    }
}
