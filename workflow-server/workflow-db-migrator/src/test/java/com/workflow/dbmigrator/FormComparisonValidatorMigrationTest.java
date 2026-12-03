package com.workflow.dbmigrator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.serialization.JsonDocumentCodec;
import db.migration.V148__merge_form_comparison_validators;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FormComparisonValidatorMigrationTest {
    private final ObjectMapper json = new ObjectMapper();
    private final JsonDocumentCodec codec = new JsonDocumentCodec(json);

    @Test
    void migratesDraftAndPublicationIndependentlyAndKeepsRuleDetails() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:comparison_rules")) {
            execute(connection, "CREATE TABLE entity_form_node(id VARCHAR PRIMARY KEY, form_id VARCHAR,"
                    + " rules_document CLOB, revision INT, update_time TIMESTAMP)");
            execute(connection, "CREATE TABLE entity_form(id VARCHAR PRIMARY KEY, active_release_id VARCHAR, draft_hash VARCHAR, revision INT)");
            execute(connection, "CREATE TABLE entity_form_published(form_id VARCHAR PRIMARY KEY, snapshot_document CLOB, content_hash VARCHAR)");
            var draftRules = List.of(rule("draft"), rule("draft-second"));
            var publishedRules = List.of(rule("published"));
            String draft = canonical(Map.of("validation", validation(draftRules)));
            String snapshot = canonical(Map.of(
                    "nodes", List.of(Map.of("rulesDocument", canonical(Map.of("validation", validation(publishedRules))))),
                    "legacyFields", List.of(Map.of("validationRules", canonical(validation(publishedRules)))),
                    "interfaceData", Map.of("crossField", "保留业务参数")));
            execute(connection, "INSERT INTO entity_form_node(id, form_id, rules_document, revision) VALUES('node','form',?,3)", draft);
            execute(connection, "INSERT INTO entity_form VALUES('form',?,'draft-hash',4)", hash(snapshot));
            execute(connection, "INSERT INTO entity_form_published VALUES('form',?,?)", snapshot, hash(snapshot));

            migrate(connection);

            assertBinding(json.readTree(scalar(connection, "SELECT rules_document FROM entity_form_node")).get("validation"), draftRules);
            String updated = scalar(connection, "SELECT snapshot_document FROM entity_form_published");
            JsonNode updatedSnapshot = json.readTree(updated);
            assertBinding(json.readTree(updatedSnapshot.at("/nodes/0/rulesDocument").asText()).get("validation"), publishedRules);
            assertBinding(json.readTree(updatedSnapshot.at("/legacyFields/0/validationRules").asText()), publishedRules);
            assertEquals("保留业务参数", updatedSnapshot.at("/interfaceData/crossField").asText());
            assertEquals(hash(updated), scalar(connection, "SELECT content_hash FROM entity_form_published"));
            assertEquals(hash(updated), scalar(connection, "SELECT active_release_id FROM entity_form"));
            assertNull(scalar(connection, "SELECT draft_hash FROM entity_form"));
            assertEquals("4", scalar(connection, "SELECT revision FROM entity_form_node"));
            assertEquals("5", scalar(connection, "SELECT revision FROM entity_form"));
            migrate(connection);
            assertEquals(updated, scalar(connection, "SELECT snapshot_document FROM entity_form_published"));
            assertEquals("5", scalar(connection, "SELECT revision FROM entity_form"));
        }
    }

    private void assertBinding(JsonNode validation, List<Map<String, Object>> rules) {
        assertFalse(validation.has("crossField"));
        assertEquals("amount", validation.at("/customValidators/rules/0/name").asText());
        JsonNode binding = validation.at("/customValidators/rules/1");
        assertEquals("compare_fields", binding.get("name").asText());
        assertEquals("CHANGE", binding.at("/triggers/0").asText());
        assertEquals(json.valueToTree(rules), binding.at("/params/rules"));
    }

    private Map<String, Object> validation(List<Map<String, Object>> rules) {
        return Map.of("crossField", Map.of("version", 1, "rules", rules),
                "customValidators", Map.of("version", 1, "rules", List.of(
                        Map.of("name", "amount", "version", 1, "params", Map.of(), "triggers", List.of("BLUR")))));
    }

    private Map<String, Object> rule(String id) {
        return Map.of("id", id, "operator", "GE", "targetFieldCode", "start",
                "condition", Map.of("version", 2, "root", Map.of("operator", "AND")), "message", "比较失败");
    }

    private String canonical(Object value) throws Exception {
        return codec.canonicalize(json.writeValueAsString(value), "测试表单配置");
    }

    private static String hash(String document) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(document.getBytes(StandardCharsets.UTF_8)));
    }

    private static void migrate(Connection connection) throws Exception {
        new V148__merge_form_comparison_validators().migrate(new Context() {
            public Configuration getConfiguration() { return null; }
            public Connection getConnection() { return connection; }
        });
    }

    private static void execute(Connection connection, String sql, String... arguments) throws Exception {
        try (var statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < arguments.length; index++) statement.setString(index + 1, arguments[index]);
            statement.executeUpdate();
        }
    }

    private static String scalar(Connection connection, String sql) throws Exception {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }
}
