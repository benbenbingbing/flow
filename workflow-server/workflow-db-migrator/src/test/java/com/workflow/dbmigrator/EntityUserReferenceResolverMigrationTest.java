package com.workflow.dbmigrator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Objects;
import java.util.HashSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 实体用户关系字段人员解析器目录的初始登记与后续升级测试。
 */
class EntityUserReferenceResolverMigrationTest {

    private static final String MIGRATION_FILE =
            "V072__entity_user_reference_person_resolver.sql";
    private static final Pattern VERSIONED_MIGRATION =
            Pattern.compile("^V(\\d+)__.+\\.sql$");

    @TempDir Path migrations;

    @Test
    void v072FollowsV071AndSeedsTheEnabledResolverContract()
            throws Exception {
        Path migrationDirectory = migrationDirectory();
        List<Integer> versions;
        try (var paths = Files.list(migrationDirectory)) {
            versions = paths
                    .filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .map(VERSIONED_MIGRATION::matcher)
                    .filter(Matcher::matches)
                    .map(matcher -> Integer.parseInt(matcher.group(1)))
                    .sorted()
                    .toList();
        }

        assertEquals(versions.size(), new HashSet<>(versions).size());
        assertTrue(versions.containsAll(List.of(71, 72)));
        assertTrue(versions.indexOf(72) > versions.indexOf(71));

        String sql = Files.readString(migrationDirectory.resolve(
                MIGRATION_FILE));
        assertTrue(sql.contains("'entityUserReferenceField'"));
        assertTrue(sql.contains(
                "'entityUserReferenceFieldPersonResolver'"));
        assertTrue(sql.contains(
                "'[\"ASSIGNEE\",\"CANDIDATE\",\"MULTI_INSTANCE\"]'"));
        assertTrue(sql.contains(
                "'{\"type\":\"object\",\"additionalProperties\":false,"
                        + "\"required\":[\"schemaVersion\",\"entityCode\","
                        + "\"fieldCode\"],\"properties\":{"
                        + "\"schemaVersion\":{\"const\":1},"
                        + "\"entityCode\":{\"type\":\"string\","
                        + "\"minLength\":1,\"maxLength\":128},"
                        + "\"fieldCode\":{\"type\":\"string\","
                        + "\"minLength\":1,\"maxLength\":100,"
                        + "\"pattern\":\"^[A-Za-z][A-Za-z0-9_]"
                        + "{0,99}$\"}}}'"));
        assertTrue(Pattern.compile(
                        "(?s)\\}\\}\\}'\\s*,\\s*0\\s*,\\s*1\\s*,\\s*1\\s*,")
                .matcher(sql)
                .find(),
                "dynamic_extra_params=0, enabled=1, revision=1 must remain ordered");

    }

    @ParameterizedTest
    @ValueSource(strings = {"MySQL", "PostgreSQL", "Oracle"})
    void v149AddsTextEndpointsToTheActiveResolverContract(String mode) throws Exception {
        String url = "jdbc:h2:mem:user_path_" + UUID.randomUUID() + ";MODE=" + mode + ";DB_CLOSE_DELAY=-1";
        Files.writeString(migrations.resolve("V148__fixture.sql"), """
                CREATE TABLE process_person_resolver_definition (
                    id INT PRIMARY KEY, resolver_code VARCHAR(100), description VARCHAR(1000),
                    extra_param_schema_document VARCHAR(4000), implementation_version INT,
                    enabled INT, revision INT, update_time TIMESTAMP, deleted INT
                );
                INSERT INTO process_person_resolver_definition VALUES
                    (1, 'entityUserReferenceField', '本地说明', '{}', 2, 0, 6, CURRENT_TIMESTAMP, 0),
                    (2, 'entityUserReferenceField', '旧定义', '{}', 2, 1, 2, CURRENT_TIMESTAMP, 1),
                    (3, 'other', '其他解析器', '{}', 1, 1, 1, CURRENT_TIMESTAMP, 0);
                """);
        var flyway = Flyway.configure().dataSource(url, "sa", "").locations("filesystem:" + migrations).load();
        flyway.migrate();
        String name = "V149__entity_user_path_text_field.sql";
        Files.copy(migrationDirectory().resolve(name), migrations.resolve(name));
        assertEquals(1, flyway.migrate().migrationsExecuted);
        flyway.validate();
        assertEquals(0, flyway.migrate().migrationsExecuted);

        try (var connection = DriverManager.getConnection(url, "sa", "");
             var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT * FROM process_person_resolver_definition ORDER BY id")) {
            assertTrue(rows.next());
            var contracts = new ObjectMapper().readTree(rows.getString("extra_param_schema_document")).path("oneOf");
            assertEquals(1, contracts.get(0).at("/properties/schemaVersion/const").asInt());
            assertEquals(2, contracts.get(1).at("/properties/schemaVersion/const").asInt());
            var stepTypes = contracts.get(1).at("/properties/path/items/properties/type/enum");
            assertEquals("USER_ID_FIELD", stepTypes.get(stepTypes.size() - 1).asText());
            assertEquals(3, rows.getInt("implementation_version"));
            assertEquals(7, rows.getInt("revision"));
            assertEquals(0, rows.getInt("enabled"));
            assertEquals("本地说明", rows.getString("description"));
            assertTrue(rows.next());
            assertEquals("{}", rows.getString("extra_param_schema_document"));
            assertEquals(2, rows.getInt("revision"));
            assertTrue(rows.next());
            assertEquals("{}", rows.getString("extra_param_schema_document"));
            assertFalse(rows.next());
        }
    }

    private Path migrationDirectory() throws URISyntaxException {
        return Path.of(Objects.requireNonNull(
                getClass().getResource("/db/migration"),
                "migration resources are unavailable").toURI());
    }

}
