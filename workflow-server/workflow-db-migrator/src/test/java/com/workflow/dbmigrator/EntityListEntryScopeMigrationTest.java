package com.workflow.dbmigrator;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EntityListEntryScopeMigrationTest {
    @TempDir Path migrations;

    @Test
    void addsEmptyEntryTableWithoutChangingExistingLists() throws Exception {
        String jdbc = "jdbc:h2:mem:entry_scope_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1";
        Files.writeString(migrations.resolve("V150__fixture.sql"), """
                CREATE TABLE entity_list_config (id VARCHAR(64) PRIMARY KEY, list_key VARCHAR(100));
                INSERT INTO entity_list_config VALUES ('l1', 'main');
                """);
        var flyway = Flyway.configure().dataSource(jdbc, "sa", "").locations("filesystem:" + migrations).load();
        flyway.migrate();

        String migration = "V151__entity_list_entry_scope.sql";
        Files.copy(Path.of("src/main/resources/db/migration", migration), migrations.resolve(migration));
        assertEquals(1, flyway.migrate().migrationsExecuted);
        flyway.validate();
        assertEquals(0, flyway.migrate().migrationsExecuted);

        try (var connection = DriverManager.getConnection(jdbc, "sa", "");
             var statement = connection.createStatement()) {
            try (var rows = statement.executeQuery("SELECT * FROM entity_list_entry_scope")) {
                assertEquals(7, rows.getMetaData().getColumnCount());
                assertFalse(rows.next());
            }
            try (var rows = statement.executeQuery("SELECT list_key FROM entity_list_config WHERE id = 'l1'")) {
                assertTrue(rows.next());
                assertEquals("main", rows.getString(1));
            }
            String store = """
                    INSERT INTO entity_list_entry_scope
                    VALUES ('menu-hash', 'MENU', 'menu-1', 'main', 'expense', 'main', '["team"]')
                    """;
            assertEquals(1, statement.executeUpdate(store));
            assertThrows(SQLException.class, () -> statement.executeUpdate(store));
        }
    }
}
