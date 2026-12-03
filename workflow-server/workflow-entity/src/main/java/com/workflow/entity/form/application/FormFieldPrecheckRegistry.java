package com.workflow.entity.form.application;

import com.workflow.contracts.entity.form.spi.FormFieldPrecheckProvider;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 按编码和版本装配预检实现，发布和运行读取同一份规则契约。 */
@Component
public class FormFieldPrecheckRegistry {
    private static final Pattern CODE = Pattern.compile("[A-Za-z][A-Za-z0-9_.:-]{0,99}");
    private final Map<String, FormFieldPrecheckProvider> providers = new LinkedHashMap<>();

    public FormFieldPrecheckRegistry(List<FormFieldPrecheckProvider> implementations) {
        for (FormFieldPrecheckProvider provider : implementations) {
            String code = provider.getCode();
            if (code == null || !CODE.matcher(code).matches() || provider.getVersion() < 1
                    || providers.putIfAbsent(key(code, provider.getVersion()), provider) != null) {
                throw new IllegalArgumentException("字段预检实现编码或版本无效或重复: " + code);
            }
        }
    }

    public record Option(String code, int version, String label, Map<String, Object> configurationSchema) { }

    public record Binding(FormFieldPrecheckProvider provider, List<String> fieldCodes, Map<String, Object> configuration) { }

    public List<Option> options() {
        return providers.values().stream().map(provider -> new Option(provider.getCode(), provider.getVersion(),
                provider.getDisplayName(), provider.configurationSchema())).toList();
    }

    /** 验证绑定及关联字段，保证运行时不会把任意请求字段或参数传给实现。 */
    public Binding validate(Map<?, ?> rule, String owner, Set<String> availableFields) {
        if (!"1".equals(String.valueOf(rule.get("version")))
                || !(rule.get("triggers") instanceof List<?> triggers) || triggers.isEmpty()
                || !(rule.get("params") instanceof Map<?, ?> params)
                || !Set.of("providerCode", "providerVersion", "fieldCodes", "configuration").containsAll(params.keySet())
                || !(params.get("providerCode") instanceof String code)
                || !(params.get("providerVersion") instanceof Number version)
                || !version.toString().equals(String.valueOf(version.intValue()))) {
            throw new IllegalArgumentException("请配置有效的字段预检接口和触发时机");
        }
        FormFieldPrecheckProvider provider = providers.get(key(code, version.intValue()));
        if (provider == null) throw new IllegalArgumentException("字段预检接口未注册: " + key(code, version.intValue()));
        Object selected = params.containsKey("fieldCodes") ? params.get("fieldCodes") : List.of();
        if (!(selected instanceof List<?> codes) || codes.stream().distinct().count() != codes.size()
                || codes.stream().anyMatch(item -> !(item instanceof String fieldCode)
                        || owner.equals(fieldCode) || !availableFields.contains(fieldCode))) {
            throw new IllegalArgumentException("字段预检的关联字段必须属于当前表单");
        }
        Map<String, Object> configuration = new LinkedHashMap<>();
        if (params.containsKey("configuration")) {
            if (!(params.get("configuration") instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("字段预检参数必须为对象");
            }
            map.forEach((name, value) -> configuration.put((String) name, value));
        }
        Map<String, Object> publishedConfiguration = Collections.unmodifiableMap(configuration);
        provider.validateConfiguration(publishedConfiguration);
        return new Binding(provider, codes.stream().map(String.class::cast).toList(), publishedConfiguration);
    }

    private static String key(String code, int version) {
        return code + "@" + version;
    }
}
