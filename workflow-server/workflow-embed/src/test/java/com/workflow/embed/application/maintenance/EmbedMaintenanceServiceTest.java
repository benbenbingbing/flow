package com.workflow.embed.application.maintenance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.workflow.port.platform.model.audit.SystemAuditEvent;
import com.workflow.embed.application.port.EmbedMaintenancePort;
import com.workflow.embed.infrastructure.config.EmbedProperties;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

class EmbedMaintenanceServiceTest {

    private static final Instant NOW = Instant.parse("2026-08-28T08:00:00Z");

    @Test
    void scheduledBatchUsesConfiguredBounds() throws Exception {
        FakeMaintenancePort port = new FakeMaintenancePort();
        List<SystemAuditEvent> audits = new ArrayList<>();
        EmbedProperties properties = new EmbedProperties();
        properties.setMaintenanceBatchSize(50);
        EmbedMaintenanceService service = new EmbedMaintenanceService(
                port, audits::add, properties, Clock.fixed(NOW, ZoneOffset.UTC));

        EmbedMaintenanceService.BatchResult result = service.maintainBatch();

        assertEquals(50, port.limit);
        assertEquals(NOW, port.now);
        assertEquals(NOW.minusSeconds(3600), port.contextCutoff);
        assertEquals(NOW.minusSeconds(2_592_000), port.receiptCutoff);
        assertEquals(NOW.minusSeconds(7_776_000), port.sessionCutoff);
        assertEquals(NOW.minusSeconds(7_776_000), port.launchCutoff);
        assertEquals(3, result.erasedSessionContexts());
        assertTrue(audits.isEmpty());

        Method method = EmbedMaintenanceService.class.getMethod("maintainBatch");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertEquals("${workflow.embed.maintenance-scan-ms:60000}",
                scheduled.fixedDelayString());
    }

    @Test
    void oneFailedStepDoesNotBlockLaterCleanupAndDoesNotAuditExceptionMessage() {
        FakeMaintenancePort port = new FakeMaintenancePort();
        port.replayFailure = new IllegalStateException("secret ciphertext must not escape");
        List<SystemAuditEvent> audits = new ArrayList<>();
        EmbedMaintenanceService service = new EmbedMaintenanceService(
                port, audits::add, new EmbedProperties(),
                Clock.fixed(NOW, ZoneOffset.UTC));

        EmbedMaintenanceService.BatchResult result = service.maintainBatch();

        assertEquals(0, result.deletedAssertionReplays());
        assertTrue(port.expireLaunchCalled);
        assertTrue(port.receiptCleanupCalled);
        assertTrue(port.sessionCleanupCalled);
        assertTrue(port.launchCleanupCalled);
        assertEquals(1, audits.size());
        SystemAuditEvent audit = audits.get(0);
        assertEquals("EMBED_MAINTENANCE_FAILED", audit.errorCode());
        assertNull(audit.errorMessage());
        assertFalse(String.valueOf(audit.afterData()).contains("ciphertext"));
        assertFalse(String.valueOf(audit.afterData()).contains("secret"));
        assertTrue(String.valueOf(audit.afterData()).contains("IllegalStateException"));
    }

    private static final class FakeMaintenancePort implements EmbedMaintenancePort {

        private RuntimeException replayFailure;
        private Instant now;
        private Instant contextCutoff;
        private Instant receiptCutoff;
        private Instant sessionCutoff;
        private Instant launchCutoff;
        private int limit;
        private boolean expireLaunchCalled;
        private boolean receiptCleanupCalled;
        private boolean sessionCleanupCalled;
        private boolean launchCleanupCalled;

        @Override
        public int deleteExpiredAssertionReplays(Instant now, int limit) {
            if (replayFailure != null) {
                throw replayFailure;
            }
            this.now = now;
            this.limit = limit;
            return 1;
        }

        @Override
        public int expireIssuedLaunches(Instant now, int limit) {
            expireLaunchCalled = true;
            this.now = now;
            this.limit = limit;
            return 2;
        }

        @Override
        public int eraseTerminalSessionContexts(Instant cutoff, Instant now, int limit) {
            contextCutoff = cutoff;
            return 3;
        }

        @Override
        public int deleteOrphanOperationReceipts(Instant cutoff, int limit) {
            receiptCleanupCalled = true;
            receiptCutoff = cutoff;
            return 4;
        }

        @Override
        public int deleteTerminalSessions(Instant cutoff, int limit) {
            sessionCleanupCalled = true;
            sessionCutoff = cutoff;
            return 5;
        }

        @Override
        public int deleteUnreferencedTerminalLaunches(Instant cutoff, int limit) {
            launchCleanupCalled = true;
            launchCutoff = cutoff;
            return 6;
        }
    }
}
