package com.workflow.entity.form.application;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 自定义校验的持久化协议。普通实现由前端注册表校验，平台内置规则也从此协议读取。
 */
public final class FormCustomValidatorRulePolicy {
    public static final String COMPARE_FIELDS = "compare_fields";
    public static final String REMOTE_PRECHECK = "remote_field_precheck";
    private static final Pattern NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9_.:-]{0,99}$");
    private static final Set<String> CONFIG_KEYS = Set.of("version", "rules");
    private static final Set<String> RULE_KEYS = Set.of("name", "version", "params", "triggers");

    /**
     * 初始化表单自定义校验器规则策略，保存构造参数供后续方法使用。
     */
    private FormCustomValidatorRulePolicy() {}

    /**
     * 校验已存在的 customValidators 配置；未配置时调用方不调用本方法。
     * rules=[] 是合法的显式清空，不能被通用 JSON 裁剪删除。
     *
     * @param value 待校验表单自定义校验器规则策略的原始输入，结果供调用方继续使用
     * @throws IllegalArgumentException 结构、名称、版本、重复规则或触发时机不合法。
     */
    public static void validate(Object value) {
        if (!(value instanceof Map<?, ?> config) || !CONFIG_KEYS.equals(config.keySet())
                || !isVersion(config.get("version")) || ((Number) config.get("version")).longValue() != 1
                || !(config.get("rules") instanceof List<?> rules)) {
            throw new IllegalArgumentException("自定义校验必须包含 version: 1 和 rules 数组");
        }
        // 比较项承载原先独立的最多 20 条子规则，合并后不挤占既有自定义校验名额。
        if (rules.size() > 21 || rules.stream().filter(item -> !(item instanceof Map<?, ?> rule)
                || !COMPARE_FIELDS.equals(rule.get("name"))).count() > 20) {
            throw new IllegalArgumentException("每个字段最多配置 20 个自定义校验器及一组比较规则");
        }
        Set<String> seen = new HashSet<>();
        for (Object item : rules) {
            if (!(item instanceof Map<?, ?> rule) || !RULE_KEYS.equals(rule.keySet())
                    || !(rule.get("name") instanceof String name) || !NAME.matcher(name).matches()
                    || !isVersion(rule.get("version")) || !(rule.get("params") instanceof Map<?, ?> params)
                    || !(rule.get("triggers") instanceof List<?> triggers)) {
                throw new IllegalArgumentException("自定义校验规则需要 name、正整数 version、params 对象和 triggers 数组");
            }
            if (!seen.add(name + "@" + ((Number) rule.get("version")).longValue())) {
                throw new IllegalArgumentException("同名同版本的自定义校验不能重复配置");
            }
            if (triggers.size() > 2 || new HashSet<>(triggers).size() != triggers.size()
                    || triggers.stream().anyMatch(trigger -> !"BLUR".equals(trigger) && !"CHANGE".equals(trigger))) {
                throw new IllegalArgumentException("自定义校验触发时机只允许 BLUR、CHANGE；空数组表示仅提交");
            }
            if (COMPARE_FIELDS.equals(name)) {
                if (((Number) rule.get("version")).longValue() != 1 || !Set.of("rules").equals(params.keySet())
                        || !(params.get("rules") instanceof List<?>)) {
                    throw new IllegalArgumentException("比较校验器必须使用 v1 和 rules 数组");
                }
            } else {
                if (REMOTE_PRECHECK.equals(name) && (((Number) rule.get("version")).longValue() != 1 || triggers.isEmpty())) {
                    throw new IllegalArgumentException("字段远程预检必须使用 v1 并配置填写触发时机");
                }
                validateJson(params, 0, new int[]{0});
            }
        }
    }

    /** 从发布字段的统一校验配置定位平台规则；实现版本由发布契约固定。 */
    public static Map<?, ?> binding(Map<?, ?> validation, String name) {
        if (validation.get("customValidators") instanceof Map<?, ?> config
                && config.get("rules") instanceof List<?> rules) {
            for (Object item : rules) {
                if (item instanceof Map<?, ?> rule && name.equals(rule.get("name"))) return rule;
            }
        }
        return Map.of();
    }

    /** 将比较项参数交给既有结构校验器，保留子规则 ID、顺序和条件。 */
    public static Object comparison(Map<?, ?> validation) {
        Map<?, ?> binding = binding(validation, COMPARE_FIELDS);
        if (binding.isEmpty()) return null;
        if (!"1".equals(String.valueOf(binding.get("version"))) || !(binding.get("params") instanceof Map<?, ?> params)
                || !(params.get("rules") instanceof List<?> rules)) {
            throw new IllegalArgumentException("比较校验器必须使用 v1 和 rules 数组");
        }
        return Map.of("version", 1, "rules", rules);
    }

    /**
     * 判断是否版本；判断结果决定调用方的后续分支。
     *
     * @param value 待判断是否版本的原始输入，结果供调用方继续使用
     * @return 版本条件成立时为 true，否则为 false
     */
    private static boolean isVersion(Object value) {
        if (!(value instanceof Number)) return false;
        try {
            BigDecimal number = new BigDecimal(value.toString());
            return number.scale() <= 0 && number.signum() > 0
                    && number.compareTo(BigDecimal.valueOf(9_007_199_254_740_991L)) <= 0;
        } catch (NumberFormatException error) {
            return false;
        }
    }

    /**
     * 限制嵌套深度与大小，避免扩展参数使设计器、发布快照和浏览器校验消耗失控。
     *
     * @param value 待校验JSON的原始输入，结果供调用方继续使用
     * @param depth 深度，作为 {@code list.forEach} 的输入影响后续处理
     * @param count 数量，作为 {@code list.forEach} 的输入影响后续处理
     */
    private static void validateJson(Object value, int depth, int[] count) {
        if (depth > 12 || ++count[0] > 1000) throw new IllegalArgumentException("自定义校验参数过大或嵌套过深");
        if (value == null || value instanceof Boolean) return;
        if (value instanceof String text && text.length() <= 10_000) return;
        if (value instanceof Number number && Double.isFinite(number.doubleValue())) return;
        if (value instanceof List<?> list) {
            list.forEach(item -> validateJson(item, depth + 1, count));
            return;
        }
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, item) -> {
                if (!(key instanceof String text) || text.length() > 100) throw new IllegalArgumentException("自定义校验参数键不合法");
                validateJson(item, depth + 1, count);
            });
            return;
        }
        throw new IllegalArgumentException("自定义校验参数必须是有限大小的 JSON 数据");
    }
}
