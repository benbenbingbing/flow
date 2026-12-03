package com.workflow.dbmigrator;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 校验升级仅更新有效动态实体的系统审计定义，保留已记录的身份。 */
class EntityAuditUserReferenceMigrationTest {
    @TempDir Path migrations;

    @ParameterizedTest
    @ValueSource(strings = {"MySQL", "PostgreSQL", "Oracle"})
    void upgradesDynamicAuditMetadataWithoutChangingAuditData(String mode) throws Exception {
        String url = "jdbc:h2:mem:audit_reference_" + UUID.randomUUID() + ";MODE=" + mode + ";DB_CLOSE_DELAY=-1";
        Files.writeString(migrations.resolve("V149__fixture.sql"), """
                CREATE TABLE entity_definition (id BIGINT PRIMARY KEY, entity_code VARCHAR(100),
                    storage_mode VARCHAR(20), deleted SMALLINT);
                CREATE TABLE entity_field (id BIGINT PRIMARY KEY, entity_id BIGINT, field_code VARCHAR(100),
                    field_type VARCHAR(50), is_system SMALLINT, deleted SMALLINT, editable SMALLINT,
                    db_column_name VARCHAR(100), ref_entity_type VARCHAR(20), ref_entity_id VARCHAR(64));
                CREATE TABLE entity_publish_history (id BIGINT PRIMARY KEY, fields_snapshot VARCHAR(200));
                CREATE TABLE biz_expense (id VARCHAR(64), create_by VARCHAR(64), update_by VARCHAR(64));
                INSERT INTO entity_definition VALUES (100, 'sys_user', 'SYSTEM', 0);
                INSERT INTO entity_definition VALUES (200, 'expense', 'DYNAMIC', 0);
                INSERT INTO entity_definition VALUES (201, 'custom', 'DYNAMIC', 0);
                INSERT INTO entity_definition VALUES (202, 'sys_menu', 'SYSTEM', 0);
                INSERT INTO entity_definition VALUES (203, 'deleted', 'DYNAMIC', 1);
                INSERT INTO entity_field VALUES (1, 200, 'create_by', 'STRING', 1, 0, 0, 'create_by', NULL, NULL);
                INSERT INTO entity_field VALUES (2, 200, 'update_by', 'STRING', 1, 0, 1, 'update_by', NULL, NULL);
                INSERT INTO entity_field VALUES (3, 201, 'create_by', 'STRING', 0, 0, 1, 'create_by', NULL, NULL);
                INSERT INTO entity_field VALUES (4, 202, 'update_by', 'STRING', 1, 0, 0, 'update_by', NULL, NULL);
                INSERT INTO entity_field VALUES (5, 200, 'update_by', 'STRING', 1, 1, 0, 'update_by', NULL, NULL);
                INSERT INTO entity_field VALUES (6, 203, 'create_by', 'STRING', 1, 0, 0, 'create_by', NULL, NULL);
                INSERT INTO entity_field VALUES (7, 200, 'name', 'STRING', 1, 0, 1, 'name', NULL, NULL);
                INSERT INTO entity_publish_history VALUES (9, '[{"fieldCode":"create_by","fieldType":"STRING"}]');
                INSERT INTO biz_expense VALUES ('record', 'system', 'legacy-user');
                """);
        var flyway = Flyway.configure().dataSource(url, "sa", "").locations("filesystem:" + migrations).load();
        flyway.migrate();
        String migration = "V150__entity_audit_user_references.sql";
        Files.copy(Path.of("src/main/resources/db/migration", migration), migrations.resolve(migration));

        assertEquals(1, flyway.migrate().migrationsExecuted);
        flyway.validate();
        assertEquals(0, flyway.migrate().migrationsExecuted);

        try (var connection = DriverManager.getConnection(url, "sa", "");
             var statement = connection.createStatement()) {
            try (var rows = statement.executeQuery("SELECT * FROM entity_field WHERE field_type = 'REFERENCE' ORDER BY id")) {
                for (String column : new String[] {"create_by", "update_by"}) {
                    assertTrue(rows.next());
                    assertEquals(200, rows.getLong("entity_id"));
                    assertEquals(0, rows.getInt("deleted"));
                    assertEquals(column, rows.getString("field_code"));
                    assertEquals(column, rows.getString("db_column_name"));
                    assertEquals("100", rows.getString("ref_entity_id"));
                    assertEquals("USER", rows.getString("ref_entity_type"));
                    assertEquals(0, rows.getInt("editable"));
                }
                assertFalse(rows.next());
            }
            try (var rows = statement.executeQuery("SELECT fields_snapshot FROM entity_publish_history WHERE id = 9")) {
                assertTrue(rows.next());
                assertEquals("[{\"fieldCode\":\"create_by\",\"fieldType\":\"STRING\"}]", rows.getString(1));
            }
            try (var rows = statement.executeQuery("SELECT create_by, update_by FROM biz_expense")) {
                assertTrue(rows.next());
                assertEquals("system", rows.getString("create_by"));
                assertEquals("legacy-user", rows.getString("update_by"));
            }
        }
    }
}
