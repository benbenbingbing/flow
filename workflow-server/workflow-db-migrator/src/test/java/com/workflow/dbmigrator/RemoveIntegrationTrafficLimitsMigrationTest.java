package com.workflow.dbmigrator;

import db.migration.V154__remove_integration_traffic_limits;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 验证退役限流结构后，会话历史及生命周期约束仍能使用。 */
class RemoveIntegrationTrafficLimitsMigrationTest {
    @TempDir Path migrations;

    @ParameterizedTest
    @ValueSource(strings = {"MySQL", "PostgreSQL", "Oracle"})
    void preservesSessionTerminationForRetention(String mode) throws Exception {
        String url = "jdbc:h2:mem:integration_limits_" + UUID.randomUUID()
                + ";MODE=" + mode + ";DB_CLOSE_DELAY=-1";
        Files.writeString(migrations.resolve("V153__fixture.sql"), """
                CREATE TABLE integration_application (
                    id VARCHAR(64) PRIMARY KEY,
                    rate_limit_per_minute INT, max_concurrency INT,
                    CONSTRAINT chk_integration_application_rate_limit CHECK (rate_limit_per_minute > 0),
                    CONSTRAINT chk_integration_application_concurrency CHECK (max_concurrency > 0)
                );
                CREATE TABLE embed_application_grant (
                    id VARCHAR(64) PRIMARY KEY, max_session_seconds INT,
                    max_active_sessions_per_user INT, launch_limit_per_minute INT,
                    runtime_limit_per_minute INT, max_concurrency INT,
                    CONSTRAINT chk_embed_grant_limits CHECK (
                        max_session_seconds BETWEEN 60 AND 86400 AND max_active_sessions_per_user > 0
                        AND launch_limit_per_minute > 0 AND runtime_limit_per_minute > 0 AND max_concurrency > 0)
                );
                CREATE TABLE embed_session (
                    id VARCHAR(64) PRIMARY KEY, status VARCHAR(20), slot_released SMALLINT,
                    slot_released_at TIMESTAMP(6), revoked_at TIMESTAMP(6), revoke_reason VARCHAR(40),
                    CONSTRAINT chk_embed_session_slot CHECK (
                        (status = 'ACTIVE' AND slot_released = 0 AND slot_released_at IS NULL)
                        OR (status <> 'ACTIVE' AND slot_released = 1 AND slot_released_at IS NOT NULL))
                );
                CREATE INDEX idx_embed_session_counter_reconcile ON embed_session (status, slot_released);
                CREATE INDEX idx_embed_session_terminal_cleanup ON embed_session (status, slot_released_at, id);
                CREATE TABLE embed_session_counter (id VARCHAR(64) PRIMARY KEY);
                CREATE TABLE integration_api_request_lease (id VARCHAR(64) PRIMARY KEY);
                CREATE TABLE integration_rate_limit_bucket (id VARCHAR(64) PRIMARY KEY);
                INSERT INTO embed_session (id, status, slot_released, slot_released_at)
                    VALUES ('existing', 'LOGGED_OUT', 1, TIMESTAMP '2026-12-05 01:00:00.123456');
                INSERT INTO embed_session (id, status, slot_released) VALUES ('live', 'ACTIVE', 0);
                """);
        var configuration = Flyway.configure().dataSource(url, "sa", "").locations("filesystem:" + migrations)
                .javaMigrations(new V154__remove_integration_traffic_limits());
        assertEquals(1, configuration.target("153").load().migrate().migrationsExecuted);
        var flyway = configuration.target("154").load();
        assertEquals(1, flyway.migrate().migrationsExecuted);
        flyway.validate();
        assertEquals(0, flyway.migrate().migrationsExecuted);

        try (var connection = DriverManager.getConnection(url, "sa", "");
             var statement = connection.createStatement()) {
            try (var rows = statement.executeQuery("SELECT terminated_at FROM embed_session WHERE id = 'existing'")) {
                assertTrue(rows.next());
                assertEquals(LocalDateTime.parse("2026-12-05T01:00:00.123456"), rows.getObject(1, LocalDateTime.class));
            }
            assertEquals(1, statement.executeUpdate("""
                    UPDATE embed_session SET status = 'EXPIRED', terminated_at = CURRENT_TIMESTAMP WHERE id = 'live'
                    """));
            assertThrows(SQLException.class,
                    () -> statement.execute("UPDATE embed_session SET terminated_at = NULL WHERE id = 'live'"));
            assertThrows(SQLException.class, () -> statement.execute(
                    "INSERT INTO embed_application_grant (id, max_session_seconds) VALUES ('invalid', 59)"));
            assertThrows(SQLException.class, () -> statement.execute("SELECT max_concurrency FROM integration_application"));
            assertThrows(SQLException.class, () -> statement.execute("SELECT max_active_sessions_per_user FROM embed_application_grant"));
            assertThrows(SQLException.class, () -> statement.execute("SELECT slot_released FROM embed_session"));
            for (String table : new String[]{"embed_session_counter", "integration_api_request_lease",
                    "integration_rate_limit_bucket"}) {
                assertThrows(SQLException.class, () -> statement.execute("SELECT * FROM " + table));
            }
            try (var indexes = connection.getMetaData().getIndexInfo(null, "PUBLIC", "EMBED_SESSION", false, false)) {
                boolean cleanupIndexUsesTermination = false;
                while (indexes.next()) {
                    String name = indexes.getString("INDEX_NAME");
                    String column = indexes.getString("COLUMN_NAME");
                    cleanupIndexUsesTermination |= "IDX_EMBED_SESSION_TERMINAL_CLEANUP".equals(name)
                            && "TERMINATED_AT".equals(column);
                }
                assertTrue(cleanupIndexUsesTermination);
            }
        }
    }
}
