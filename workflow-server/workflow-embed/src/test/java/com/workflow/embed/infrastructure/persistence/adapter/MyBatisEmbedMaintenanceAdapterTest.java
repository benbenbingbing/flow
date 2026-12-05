package com.workflow.embed.infrastructure.persistence.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.workflow.embed.infrastructure.persistence.mapper.EmbedMaintenanceMapper;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class MyBatisEmbedMaintenanceAdapterTest {

    private static final Instant NOW = Instant.parse("2026-08-28T08:00:00Z");

    @Test
    void translatesPersistenceFailuresWithoutLeakingDatabaseDetails() {
        EmbedMaintenanceMapper mapper = mock(EmbedMaintenanceMapper.class);
        when(mapper.deleteExpiredAssertionReplays(LocalDateTime.parse("2026-08-28T08:00"), 10))
                .thenThrow(new DataAccessResourceFailureException("secret jdbc url"));
        MyBatisEmbedMaintenanceAdapter adapter = new MyBatisEmbedMaintenanceAdapter(mapper);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> adapter.deleteExpiredAssertionReplays(NOW, 10));

        assertEquals("Embed maintenance persistence is unavailable", error.getMessage());
    }

    @Test
    void validatesBatchBeforeExecutingSql() {
        EmbedMaintenanceMapper mapper = mock(EmbedMaintenanceMapper.class);
        MyBatisEmbedMaintenanceAdapter adapter = new MyBatisEmbedMaintenanceAdapter(mapper);

        assertThrows(IllegalArgumentException.class,
                () -> adapter.expireIssuedLaunches(NOW, 0));
        assertThrows(IllegalArgumentException.class,
                () -> adapter.expireIssuedLaunches(NOW, 1001));
    }

    @Test
    void maintenanceMethodsUseIndependentSmallTransactions() {
        for (Method method : MyBatisEmbedMaintenanceAdapter.class.getMethods()) {
            if (method.getDeclaringClass() != MyBatisEmbedMaintenanceAdapter.class) {
                continue;
            }
            Transactional transaction = method.getAnnotation(Transactional.class);
            assertTrue(transaction != null, method.getName());
            assertEquals(Propagation.REQUIRES_NEW, transaction.propagation(), method.getName());
        }
    }

    @Test
    void terminalCleanupPassesUtcCutoffAndLimitExactly() {
        EmbedMaintenanceMapper mapper = mock(EmbedMaintenanceMapper.class);
        MyBatisEmbedMaintenanceAdapter adapter = new MyBatisEmbedMaintenanceAdapter(mapper);

        adapter.deleteTerminalSessions(NOW, 25);

        verify(mapper).deleteTerminalSessions(LocalDateTime.parse("2026-08-28T08:00"), 25);
    }
}
