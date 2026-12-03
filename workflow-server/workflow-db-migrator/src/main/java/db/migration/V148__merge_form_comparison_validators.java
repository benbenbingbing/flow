package db.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.workflow.core.serialization.JsonDocumentCodec;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 将原字段比较配置搬到内置校验器绑定，草稿与当前发布快照各自转换。 */
public class V148__merge_form_comparison_validators extends BaseJavaMigration {
    private static final String COMPARISON = "compare_fields";
    private final ObjectMapper json = new ObjectMapper();
    private final JsonDocumentCodec codec = new JsonDocumentCodec(json);

    private record Change(String id, String formId, String document, String hash) { }

    /** 在开启自动提交的数据库也保持草稿、发布摘要和表单元数据的原子性。 */
    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        boolean ownTransaction = connection.getAutoCommit();
        if (ownTransaction) connection.setAutoCommit(false);
        try {
            List<Change> drafts = readChanges(connection, false);
            List<Change> publications = readChanges(connection, true);
            Set<String> changedDrafts = new LinkedHashSet<>();
            Set<String> changedForms = new LinkedHashSet<>();
            for (Change change : drafts) {
                execute(connection, "UPDATE entity_form_node SET rules_document = ?, "
                        + "revision = COALESCE(revision, 0) + 1, update_time = CURRENT_TIMESTAMP WHERE id = ?",
                        change.document(), change.id());
                changedDrafts.add(change.formId());
            }
            for (Change change : publications) {
                execute(connection, "UPDATE entity_form_published SET snapshot_document = ?, content_hash = ? WHERE form_id = ?",
                        change.document(), change.hash(), change.formId());
                execute(connection, "UPDATE entity_form SET active_release_id = ? WHERE id = ?", change.hash(), change.formId());
                changedForms.add(change.formId());
            }
            changedForms.addAll(changedDrafts);
            for (String formId : changedForms) {
                // 发布身份变化需要重算草稿摘要，实际转换草稿时还要拦截旧设计器的并发保存。
                String revision = changedDrafts.contains(formId) ? ", revision = COALESCE(revision, 0) + 1" : "";
                execute(connection, "UPDATE entity_form SET draft_hash = NULL" + revision + " WHERE id = ?", formId);
            }
            if (ownTransaction) connection.commit();
        } catch (Exception error) {
            if (ownTransaction) connection.rollback();
            throw error;
        } finally {
            if (ownTransaction) connection.setAutoCommit(true);
        }
    }

    private List<Change> readChanges(Connection connection, boolean published) throws Exception {
        String query = published
                ? "SELECT form_id, form_id, snapshot_document, content_hash FROM entity_form_published"
                : "SELECT id, form_id, rules_document FROM entity_form_node WHERE rules_document IS NOT NULL";
        List<Change> changes = new ArrayList<>();
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(query)) {
            while (rows.next()) {
                String id = rows.getString(1);
                String raw = rows.getString(3);
                if (raw == null || !raw.contains("crossField")) continue;
                String label = "V148 " + (published ? "发布表单 " : "草稿节点 ") + id;
                JsonNode parsed = json.readTree(raw);
                if (!(parsed instanceof ObjectNode document)) continue;
                boolean changed = published ? migrateSnapshot(document) : migrateRulesDocument(document);
                if (!changed) continue;
                if (published && !hash(codec.canonicalize(raw, label)).equals(rows.getString(4))) {
                    throw new IllegalStateException(label + " 快照哈希不一致，未迁移");
                }
                String canonical = codec.canonicalize(json.writeValueAsString(document), label);
                changes.add(new Change(id, rows.getString(2), canonical, published ? hash(canonical) : null));
            }
        }
        return changes;
    }

    /** 只迁移已知表单节点和字段投影位置，组件参数中的同名键不参与转换。 */
    boolean migrateSnapshot(ObjectNode snapshot) throws Exception {
        boolean changed = false;
        for (JsonNode node : snapshot.path("nodes")) {
            if (node instanceof ObjectNode entry) changed |= migrateDocument(entry, "rulesDocument", true);
        }
        for (JsonNode field : snapshot.path("legacyFields")) {
            if (field instanceof ObjectNode entry) changed |= migrateDocument(entry, "validationRules", false);
        }
        return changed;
    }

    private boolean migrateDocument(ObjectNode entry, String key, boolean wrapped) throws Exception {
        JsonNode value = entry.get(key);
        if (value == null || value.isTextual() && value.asText().isBlank()) return false;
        JsonNode parsed = value.isTextual() ? json.readTree(value.asText()) : value;
        if (!(parsed instanceof ObjectNode document)) return false;
        boolean changed = wrapped ? migrateRulesDocument(document) : migrateValidation(document);
        if (changed && value.isTextual()) entry.put(key, codec.canonicalize(document.toString(), "V148 字段校验配置"));
        return changed;
    }

    boolean migrateRulesDocument(ObjectNode document) {
        JsonNode validation = document.get("validation");
        boolean changed = validation instanceof ObjectNode wrapped && migrateValidation(wrapped);
        return migrateValidation(document) || changed;
    }

    /** 保留原比较规则及顺序。原来有效的空数组只清理旧键，不创建一个无动作的绑定。 */
    private boolean migrateValidation(ObjectNode validation) {
        JsonNode legacy = validation.remove("crossField");
        if (legacy == null) return false;
        if (legacy.isNull()) return true;
        if (!legacy.path("version").isIntegralNumber() || legacy.path("version").intValue() != 1
                || !legacy.path("rules").isArray()) {
            throw new IllegalStateException("V148 无法迁移无效的字段比较配置");
        }
        if (legacy.path("rules").isEmpty()) return true;
        JsonNode existing = validation.get("customValidators");
        ObjectNode custom = existing == null ? validation.putObject("customValidators") : requireObject(existing);
        if (existing == null) custom.put("version", 1);
        if (!custom.path("version").isIntegralNumber() || custom.path("version").intValue() != 1) {
            throw new IllegalStateException("V148 自定义校验版本无效");
        }
        ArrayNode rules = existing == null ? custom.putArray("rules") : requireRules(custom.path("rules"));
        for (JsonNode rule : rules) {
            if (COMPARISON.equals(rule.path("name").asText())) {
                if (rule.path("version").asInt() == 1 && rule.path("params").path("rules").equals(legacy.path("rules"))) return true;
                throw new IllegalStateException("V148 原字段比较规则与已有自定义比较绑定冲突");
            }
        }
        ObjectNode binding = rules.addObject();
        binding.put("name", COMPARISON).put("version", 1).putArray("triggers").add("CHANGE");
        binding.putObject("params").set("rules", legacy.path("rules"));
        return true;
    }

    private static ObjectNode requireObject(JsonNode value) {
        if (value instanceof ObjectNode object) return object;
        throw new IllegalStateException("V148 自定义校验配置必须为对象");
    }

    private static ArrayNode requireRules(JsonNode value) {
        if (value instanceof ArrayNode rules) return rules;
        throw new IllegalStateException("V148 自定义校验规则必须为数组");
    }

    private static String hash(String document) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(document.getBytes(StandardCharsets.UTF_8)));
    }

    private static void execute(Connection connection, String sql, String... arguments) throws Exception {
        try (var statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < arguments.length; index++) statement.setString(index + 1, arguments[index]);
            statement.executeUpdate();
        }
    }
}
