package com.workflow.process.task.application.autoskip;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.port.process.model.ProcessValues;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 用户任务自动跳过接口的节点扩展配置与受控表达式约定；前端和发布器只生成固定入口。 */
public record AutoSkipDecisionConfig(String providerCode, Map<String, Object> extraParams) {

    public static final String PROPERTY = "autoSkipDecision";
    public static final String EVALUATOR_BEAN = "autoSkipDecisionEvaluator";
    private static final String NODE_ID_PATTERN = "[A-Za-z_][A-Za-z0-9_.-]*";
    private static final Pattern EXPRESSION_PATTERN = Pattern.compile(
            "^\\$\\{" + EVALUATOR_BEAN
                    + "\\.evaluate\\(execution, '(" + NODE_ID_PATTERN + ")'\\)\\}$");

    /** 解析已保存的接口配置；拒绝非对象参数，参数快照与引擎变量隔离。 */
    public static AutoSkipDecisionConfig parse(String json, ObjectMapper mapper) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("自动跳过接口需要 providerCode 和对象类型的 extraParams");
        }
        try {
            JsonNode root = mapper.readTree(json);
            if (root == null || !root.isObject()
                    || !root.path("providerCode").isTextual()
                    || root.path("providerCode").asText().isBlank()
                    || root.has("extraParams") && !root.get("extraParams").isObject()) {
                throw new IllegalArgumentException("自动跳过接口需要 providerCode 和对象类型的 extraParams");
            }
            Map<String, Object> params = root.has("extraParams")
                    ? mapper.convertValue(root.get("extraParams"),
                            new TypeReference<Map<String, Object>>() {})
                    : Map.of();
            return new AutoSkipDecisionConfig(
                    root.get("providerCode").asText().trim(),
                    ProcessValues.snapshot(params));
        } catch (java.io.IOException exception) {
            throw new IllegalArgumentException("自动跳过接口配置不是合法 JSON", exception);
        }
    }

    /** 只引用当前节点；接口编码与业务参数存扩展属性，不拼接到可执行表达式中。 */
    public static String expression(String nodeId) {
        if (nodeId == null || !nodeId.matches(NODE_ID_PATTERN)) {
            throw new IllegalArgumentException("自动跳过节点 ID 不合法: " + nodeId);
        }
        return "${" + EVALUATOR_BEAN + ".evaluate(execution, '" + nodeId + "')}";
    }

    /** 判断表达式是否为当前节点的固定入口，发布校验与部署安全闸共用。 */
    public static boolean matchesExpression(String expression, String nodeId) {
        if (expression == null || nodeId == null) {
            return false;
        }
        try {
            return expression(nodeId).equals(expression.trim());
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /** 提取固定入口表达式中的节点 ID；不匹配时返回 null。 */
    public static String nodeIdOf(String expression) {
        if (expression == null) {
            return null;
        }
        Matcher matcher = EXPRESSION_PATTERN.matcher(expression.trim());
        return matcher.matches() ? matcher.group(1) : null;
    }
}
