package com.workflow.process.assignment.domain;

import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code relativeOrgPosition} extraParams 的 V1 值对象与唯一解析器。
 *
 * <p>运行时、发布校验和设计试算必须共用本类，避免三条链路对默认值
 * 或层级语义作出不同解释。</p>
 *
 * @param schemaVersion 结构版本，保存在对象中供后续校验、查询或展示
 * @param subject 相对人员来源，决定组织链读取发起快照还是在节点激活时解析
 * @param entityCode 实体字段所属实体，用于核对运行时绑定并支持跨环境字段映射
 * @param fieldCode 实体上的单选用户字段编码，用于读取已保存的人员值
 * @param sourceNodeId 前序用户任务的 BPMN ID，用于定位本实例实际办理记录
 * @param anchor 锚点，保存在对象中供后续校验、查询或展示
 * @param positionCode 位置编码，后续用于处理相对组织位置配置时定位或关联目标
 * @param hierarchy 层级，保存在对象中供后续校验、查询或展示
 * @param multipleMatchPolicy {@code multiple}匹配策略，保存在对象中供后续校验、查询或展示
 */
public record RelativeOrgPositionConfig(
        int schemaVersion,
        Subject subject,
        String entityCode,
        String fieldCode,
        String sourceNodeId,
        Anchor anchor,
        String positionCode,
        Hierarchy hierarchy,
        MultipleMatchPolicy multipleMatchPolicy) {

    public static final String RESOLVER_CODE = "relativeOrgPosition";
    public static final int SCHEMA_VERSION = 1;
    public static final int MAX_CHAIN_DEPTH = 32;
    private static final Set<String> TOP_LEVEL_FIELDS = Set.of(
            "schemaVersion",
            "subject",
            "entityCode",
            "fieldCode",
            "sourceNodeId",
            "anchor",
            "positionCode",
            "hierarchy",
            "multipleMatchPolicy");

    /**
     * 对外部 JSON 执行严格、失败关闭的 V1 解析。
     *
     * @param extraParams 附加参数，作为 {@code rejectUnknownFields} 的输入影响后续处理
     * @return 解析后的相对组织位置配置结果，供调用方继续处理
     */
    public static RelativeOrgPositionConfig parse(
            Map<String, Object> extraParams) {
        Map<String, Object> source = extraParams == null
                ? Map.of() : extraParams;
        rejectUnknownFields(source, TOP_LEVEL_FIELDS, "extraParams");
        int schemaVersion = requiredInteger(
                source, "schemaVersion", "extraParams");
        if (schemaVersion != SCHEMA_VERSION) {
            throw invalid("不支持的 schemaVersion: " + schemaVersion);
        }
        Subject subject = enumValue(Subject.class,
                requiredText(source, "subject", "extraParams"), "subject");
        String entityCode = subject == Subject.ENTITY_USER_FIELD
                ? requiredText(source, "entityCode", "extraParams") : null;
        String fieldCode = subject == Subject.ENTITY_USER_FIELD
                ? requiredText(source, "fieldCode", "extraParams") : null;
        String sourceNodeId = subject == Subject.PREDECESSOR_HANDLER
                ? requiredText(source, "sourceNodeId", "extraParams") : null;
        if (fieldCode != null && (!fieldCode.matches("[A-Za-z][A-Za-z0-9_]{0,99}") || entityCode.length() > 128)) {
            throw invalid("实体字段编码格式不合法");
        }
        if (sourceNodeId != null && (sourceNodeId.contains("${") || sourceNodeId.contains("#{"))) {
            throw invalid("前序节点必须使用 BPMN 节点 ID");
        }
        if ((entityCode == null && (source.containsKey("entityCode") || source.containsKey("fieldCode")))
                || (sourceNodeId == null && source.containsKey("sourceNodeId"))) {
            throw invalid("相对人员参数与来源不匹配");
        }
        Anchor anchor = enumValue(
                Anchor.class,
                requiredText(source, "anchor", "extraParams"),
                "anchor");
        String positionCode = requiredText(
                source, "positionCode", "extraParams")
                .toUpperCase(Locale.ROOT);
        if (!positionCode.matches("[A-Za-z][A-Za-z0-9_\\-]{0,99}")) {
            throw invalid("positionCode 格式不合法");
        }
        Object rawHierarchy = source.get("hierarchy");
        if (!(rawHierarchy instanceof Map<?, ?> hierarchyMap)) {
            throw invalid("hierarchy 必须是对象");
        }
        Hierarchy hierarchy = parseHierarchy(
                stringKeyMap(hierarchyMap), anchor);
        // 兼容已部署 BPMN 的旧主职策略；当前模型仅允许唯一人员，多人必须明确报错。
        String policyCode = requiredText(source, "multipleMatchPolicy", "extraParams");
        if ("PRIMARY_OR_ERROR".equalsIgnoreCase(policyCode)) policyCode = "ERROR";
        MultipleMatchPolicy policy = enumValue(MultipleMatchPolicy.class, policyCode, "multipleMatchPolicy");
        return new RelativeOrgPositionConfig(
                schemaVersion,
                subject,
                entityCode,
                fieldCode,
                sourceNodeId,
                anchor,
                positionCode,
                hierarchy,
                policy);
    }

    public enum Subject {
        PROCESS_INITIATOR, ENTITY_USER_FIELD, PREDECESSOR_HANDLER
    }

    /**
     * 校验人员数量策略与实际任务模式一致。
     *
     * @param assignmentMode 普通任务的 DIRECT/CANDIDATE
     * @param multiInstance 当前节点是否由 BPMN loop 定义为多实例
     */
    public void validateAssignmentMode(
            String assignmentMode,
            boolean multiInstance) {
        if (multiInstance) {
            if (multipleMatchPolicy != MultipleMatchPolicy.ALL) {
                throw invalid("多实例任务 multipleMatchPolicy 只允许 ALL");
            }
            return;
        }
        String mode = StringUtils.hasText(assignmentMode)
                ? assignmentMode.trim().toUpperCase(Locale.ROOT)
                : "DIRECT";
        if ("DIRECT".equals(mode)) {
            if (multipleMatchPolicy == MultipleMatchPolicy.ALL) {
                throw invalid("DIRECT 任务只允许 ERROR");
            }
            return;
        }
        if ("CANDIDATE".equals(mode)) {
            if (multipleMatchPolicy != MultipleMatchPolicy.ALL) {
                throw invalid("CANDIDATE 任务 multipleMatchPolicy 只允许 ALL");
            }
            return;
        }
        throw invalid("assignmentMode 只支持 DIRECT 或 CANDIDATE");
    }

    /**
     * 解析层级；输出作为后续校验或处理的输入。
     *
     * @param source 待解析层级的原始输入，结果供调用方继续使用
     * @param anchor 锚点，供本方法解析层级时使用
     * @return 解析后的层级结果，供调用方继续处理
     */
    private static Hierarchy parseHierarchy(
            Map<String, Object> source,
            Anchor anchor) {
        LookupMode mode = enumValue(
                LookupMode.class,
                requiredText(source, "mode", "hierarchy"),
                "hierarchy.mode");
        Set<String> allowed = switch (mode) {
            case SELF -> Set.of("mode", "eligibleUnitTypes");
            case FIXED_ANCESTOR -> Set.of(
                    "mode", "ancestorHops", "eligibleUnitTypes");
            case NEAREST_WITH_HOLDER -> Set.of(
                    "mode", "startLevel", "maxHops", "eligibleUnitTypes");
            case BUSINESS_LEVEL -> Set.of(
                    "mode", "businessLevelCode", "eligibleUnitTypes");
        };
        rejectUnknownFields(source, allowed, "hierarchy." + mode.name());
        Set<String> eligibleUnitTypes = unitTypes(
                source.get("eligibleUnitTypes"), anchor);

        Integer ancestorHops = null;
        Integer startLevel = null;
        Integer maxHops = null;
        String businessLevelCode = null;
        switch (mode) {
            case SELF -> {
                // SELF 没有可隐式上溯的参数。
            }
            case FIXED_ANCESTOR -> ancestorHops = boundedInteger(
                    source,
                    "ancestorHops",
                    1,
                    MAX_CHAIN_DEPTH,
                    "hierarchy");
            case NEAREST_WITH_HOLDER -> {
                startLevel = boundedInteger(
                        source, "startLevel", 0, MAX_CHAIN_DEPTH, "hierarchy");
                maxHops = boundedInteger(
                        source, "maxHops", 1, MAX_CHAIN_DEPTH, "hierarchy");
                if (startLevel > maxHops) {
                    throw invalid("hierarchy.startLevel 不能大于 maxHops");
                }
            }
            case BUSINESS_LEVEL -> {
                businessLevelCode = requiredText(
                        source, "businessLevelCode", "hierarchy")
                        .toUpperCase(Locale.ROOT);
                // BUSINESS_LEVEL 按冻结链查找最近匹配，对外不暴露另一个截断参数；
                // 链长由快照捕获边界统一限制为 32 层。
                maxHops = MAX_CHAIN_DEPTH;
            }
        }
        return new Hierarchy(
                mode,
                ancestorHops,
                startLevel,
                maxHops,
                businessLevelCode,
                eligibleUnitTypes);
    }

    /**
     * 整理单元类型集合数据，供调用方遍历或继续处理。
     *
     * @param raw 待处理单元类型集合的原始输入，结果供调用方继续使用
     * @param anchor 锚点，供本方法处理单元类型集合时使用
     * @return 相对组织位置配置集合，供调用方遍历或展示
     */
    private static Set<String> unitTypes(Object raw, Anchor anchor) {
        if (raw == null) {
            return Set.of(anchor == Anchor.DEPARTMENT ? "dept" : "org");
        }
        if (!(raw instanceof Collection<?> values) || values.isEmpty()) {
            throw invalid("hierarchy.eligibleUnitTypes 必须是非空数组");
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (Object value : values) {
            String type = value == null
                    ? "" : String.valueOf(value).trim().toLowerCase(Locale.ROOT);
            if (!Set.of("dept", "org").contains(type)) {
                throw invalid("eligibleUnitTypes 只支持 dept/org: " + value);
            }
            normalized.add(type);
        }
        return Set.copyOf(normalized);
    }

    /**
     * 整理字符串键映射数据，供调用方遍历或继续处理。
     *
     * @param raw 待处理字符串键映射的原始输入，结果供调用方继续使用
     * @return 字符串键映射键值结果，供调用方继续处理
     */
    private static Map<String, Object> stringKeyMap(Map<?, ?> raw) {
        java.util.LinkedHashMap<String, Object> result =
                new java.util.LinkedHashMap<>();
        raw.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    /**
     * 处理驳回{@code unknown}字段，并将结果传给后续步骤。
     *
     * @param source 待处理驳回{@code unknown}字段的原始输入，结果供调用方继续使用
     * @param allowed 允许，供本方法处理驳回{@code unknown}字段时使用
     * @param path 路径，作为 {@code invalid} 的输入影响后续处理
     */
    private static void rejectUnknownFields(
            Map<String, Object> source,
            Set<String> allowed,
            String path) {
        for (String field : source.keySet()) {
            if (!allowed.contains(field)) {
                throw invalid(path + " 包含不支持的字段: " + field);
            }
        }
    }

    /**
     * 生成必填文本文本，供后续匹配或展示。
     *
     * @param source 待处理必填文本的原始输入，结果供调用方继续使用
     * @param field 字段，作为 {@code source.get} 的输入影响后续处理
     * @param path 路径，作为 {@code invalid} 的输入影响后续处理
     * @return 处理后的必填文本文本，供调用方比较或展示
     */
    private static String requiredText(
            Map<String, Object> source,
            String field,
            String path) {
        Object value = source.get(field);
        if (value == null || !StringUtils.hasText(String.valueOf(value))) {
            throw invalid(path + "." + field + " 不能为空");
        }
        return String.valueOf(value).trim();
    }

    /**
     * 处理必填整数，并将结果传给后续步骤。
     *
     * @param source 待处理必填整数的原始输入，结果供调用方继续使用
     * @param field 字段，作为 {@code source.get} 的输入影响后续处理
     * @param path 路径，作为 {@code invalid} 的输入影响后续处理
     * @return 处理后的必填整数结果，供调用方继续处理
     */
    private static int requiredInteger(
            Map<String, Object> source,
            String field,
            String path) {
        Object value = source.get(field);
        if (!(value instanceof Number number)) {
            throw invalid(path + "." + field + " 必须是整数");
        }
        double decimal = number.doubleValue();
        int result = number.intValue();
        if (decimal != result) {
            throw invalid(path + "." + field + " 必须是整数");
        }
        return result;
    }

    /**
     * 处理{@code bounded}整数，并将结果传给后续步骤。
     *
     * @param source 待处理{@code bounded}整数的原始输入，结果供调用方继续使用
     * @param field 字段，作为 {@code requiredInteger} 的输入影响后续处理
     * @param min {@code min}，作为 {@code invalid} 的输入影响后续处理
     * @param max 最大，作为 {@code invalid} 的输入影响后续处理
     * @param path 路径，作为 {@code requiredInteger} 的输入影响后续处理
     * @return 处理后的{@code bounded}整数结果，供调用方继续处理
     */
    private static int boundedInteger(
            Map<String, Object> source,
            String field,
            int min,
            int max,
            String path) {
        int value = requiredInteger(source, field, path);
        if (value < min || value > max) {
            throw invalid(path + "." + field + " 必须介于 "
                    + min + ".." + max);
        }
        return value;
    }

    /**
     * 处理枚举值，并将结果传给后续步骤。
     *
     * @param enumType 枚举类型标识，决定后续枚举值采用的处理分支
     * @param raw 待处理枚举值的原始输入，结果供调用方继续使用
     * @param field 字段，作为 {@code invalid} 的输入影响后续处理
     * @return 处理后的枚举值结果，供调用方继续处理
     */
    private static <T extends Enum<T>> T enumValue(
            Class<T> enumType,
            String raw,
            String field) {
        try {
            return Enum.valueOf(
                    enumType,
                    raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw invalid(field + " 不支持: " + raw);
        }
    }

    /**
     * 构造无效输入异常，阻止后续业务处理。
     *
     * @param message 消息，作为 {@code IllegalArgumentException} 的输入影响后续处理
     * @return 处理后的无效结果，供调用方继续处理
     */
    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(
                "relativeOrgPosition 配置无效: " + message);
    }

    /**
     * 定义锚点的可选值；调用方据此选择对应的处理分支。
     */
    public enum Anchor {
        DEPARTMENT,
        ORGANIZATION
    }

    /**
     * 定义查找模式的可选值；调用方据此选择对应的处理分支。
     */
    public enum LookupMode {
        SELF,
        FIXED_ANCESTOR,
        NEAREST_WITH_HOLDER,
        BUSINESS_LEVEL
    }

    /**
     * 定义{@code multiple}匹配策略的可选值；调用方据此选择对应的处理分支。
     */
    public enum MultipleMatchPolicy {
        ERROR,
        ALL
    }

    /**
     * 封装层级的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param mode 模式标识，决定后续层级采用的处理分支
     * @param ancestorHops {@code ancestor}{@code hops}，保存在对象中供后续校验、查询或展示
     * @param startLevel 启动层级，保存在对象中供后续校验、查询或展示
     * @param maxHops 最大{@code hops}，保存在对象中供后续校验、查询或展示
     * @param businessLevelCode 业务层级编码，后续用于处理层级时定位或关联目标
     * @param eligibleUnitTypes {@code eligible}单元类型集合，保存在对象中供后续校验、查询或展示
     */
    public record Hierarchy(
            LookupMode mode,
            Integer ancestorHops,
            Integer startLevel,
            Integer maxHops,
            String businessLevelCode,
            Set<String> eligibleUnitTypes) {

        /**
         * 初始化层级，保存构造参数供后续方法使用。
         *
         * @param mode 模式标识，决定后续层级采用的处理分支
         * @param ancestorHops {@code ancestor}{@code hops}，保存在对象中供后续校验、查询或展示
         * @param startLevel 启动层级，保存在对象中供后续校验、查询或展示
         * @param maxHops 最大{@code hops}，保存在对象中供后续校验、查询或展示
         * @param businessLevelCode 业务层级编码，后续用于初始化层级时定位或关联目标
         * @param eligibleUnitTypes {@code eligible}单元类型集合，保存在对象中供后续校验、查询或展示
         */
        public Hierarchy {
            eligibleUnitTypes = eligibleUnitTypes == null
                    ? Set.of() : Set.copyOf(eligibleUnitTypes);
        }
    }
}
