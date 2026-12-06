package com.workflow.embed.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/** 接入方请求的实体与操作。具体表单由 Flow 解析，列表标识仅在打开列表时使用。 */
public record EmbedDirectTarget(String entityCode, String listKey, EmbedEntryMode mode,
                                String recordId, String formMode, String taskId) {
    public static final String VIEW_PREFIX = "flow.internal.embed.direct-";
    private static final Pattern ENTITY = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private static final Pattern LIST = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private static final Pattern RECORD = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}");
    private static final Pattern TASK = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}");

    /** 拒绝与操作不相符的坐标。编辑和审批沿用同一个记录会话协议。 */
    public static EmbedDirectTarget parse(String entityCode, String recordId, String operation, String listKey, String taskId) {
        if (entityCode == null || !ENTITY.matcher(entityCode).matches() || operation == null
                || (listKey != null && (!"LIST".equals(operation) || !LIST.matcher(listKey).matches()))
                || (taskId != null && (!"APPROVE".equals(operation) || !TASK.matcher(taskId).matches()))) {
            throw invalid();
        }
        boolean hasRecord = recordId != null && RECORD.matcher(recordId).matches();
        EmbedEntryMode entryMode = switch (operation) {
            case "LIST" -> recordId == null ? EmbedEntryMode.LIST : null;
            case "CREATE" -> recordId == null ? EmbedEntryMode.CREATE : null;
            case "VIEW", "EDIT", "APPROVE" -> hasRecord ? EmbedEntryMode.VIEW : null;
            default -> null;
        };
        if (entryMode == null) throw invalid();
        return new EmbedDirectTarget(entityCode, listKey, entryMode, recordId, operation, taskId);
    }

    /** 密文绑定本次动作与完整请求坐标，空参数保留位置，防止将查询证明用于其他入口。 */
    public String requestBinding(boolean options) {
        if (options) return String.join("\n", "OPTIONS", entityCode, recordId);
        return String.join("\n", "OPEN", entityCode, formMode, Objects.toString(recordId, ""),
                Objects.toString(listKey, ""), Objects.toString(taskId, ""));
    }

    public static boolean isDirectView(String key) {
        return key != null && key.startsWith(VIEW_PREFIX);
    }

    /** 实体授权共享，两类入口各有自己的不可变运行快照。保留现有全实体视图的键。 */
    public static String viewKey(String applicationId, String entity, boolean list) {
        String scope = String.join("\0", applicationId, entity, "*");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(scope.getBytes(StandardCharsets.UTF_8));
            return VIEW_PREFIX + (list ? "list." : "form.") + HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private static EmbedException invalid() {
        return new EmbedException(400, EmbedErrorCode.INVALID_REQUEST, "Invalid embed entity or operation coordinates");
    }
}
