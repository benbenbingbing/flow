package com.workflow.embed.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.regex.Pattern;

/** 直连目标只接受 Flow 资源坐标，并由服务端选定对应的内部授权视图。 */
public record EmbedDirectTarget(
        String entityCode, String listKey, String formId, EmbedEntryMode mode, String recordId,
        String formMode, String taskId) {

    public static final String VIEW_PREFIX = "flow.internal.embed.direct-";
    private static final Pattern COORDINATE = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private static final Pattern RECORD_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}");
    private static final Pattern TASK_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}");
    private static final Set<String> FORM_MODES = Set.of("CREATE", "VIEW", "EDIT", "APPROVE");

    public static EmbedDirectTarget parse(String target, String recordId) {
        return parse(target, recordId, null, null);
    }

    /** 保留一次性协议的记录入口规范，编辑和审批意图另存于受保护的会话上下文。 */
    public static EmbedDirectTarget parse(String target, String recordId, String mode, String taskId) {
        if (target == null || target.length() > 206
                || (recordId != null && !RECORD_ID.matcher(recordId).matches())
                || (taskId != null && !TASK_ID.matcher(taskId).matches())) {
            throw invalid();
        }
        String[] parts = target.split(":", -1);
        if (parts.length == 3 && "list".equals(parts[0]) && recordId == null
                && (mode == null || "LIST".equals(mode)) && taskId == null
                && coordinate(parts[1]) && coordinate(parts[2])) {
            return new EmbedDirectTarget(parts[1], parts[2], null, EmbedEntryMode.LIST, null, null, null);
        }
        if (parts.length == 2 && "form".equals(parts[0])
                && parts[1].length() <= 64 && coordinate(parts[1])) {
            String formMode = mode == null ? (recordId == null ? "CREATE" : "VIEW") : mode;
            if (!FORM_MODES.contains(formMode)
                    || ("CREATE".equals(formMode) != (recordId == null))
                    || (taskId != null && !"APPROVE".equals(formMode))) {
                throw invalid();
            }
            return new EmbedDirectTarget(null, null, parts[1],
                    recordId == null ? EmbedEntryMode.CREATE : EmbedEntryMode.VIEW, recordId, formMode, taskId);
        }
        throw invalid();
    }

    public static boolean isDirectView(String key) {
        return key != null && key.startsWith(VIEW_PREFIX);
    }

    /**
     * 为应用生成稳定的内部视图 ID，各应用各自锁定其列表或表单快照，避免共用全局行锁。
     */
    public static String viewKey(String applicationId, String entity, String resource, boolean list) {
        String scope = String.join("\0", applicationId, entity, resource);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(scope.getBytes(StandardCharsets.UTF_8));
            return VIEW_PREFIX + (list ? "list." : "form.") + HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private static boolean coordinate(String value) {
        return COORDINATE.matcher(value).matches();
    }

    private static EmbedException invalid() {
        return new EmbedException(400, EmbedErrorCode.INVALID_REQUEST,
                "target, mode, recordId or taskId is invalid");
    }
}
