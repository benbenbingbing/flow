package com.workflow.entity.ui.application.validation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.contracts.entity.ui.model.UiDataSourceUsages;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityFieldMapper;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityField;
import com.workflow.entity.list.infrastructure.persistence.record.EntityListField;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiExtensionDefinitionMapper;
import com.workflow.entity.ui.infrastructure.persistence.record.UiExtensionDefinition;
import com.workflow.port.system.SysDictPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 校验发布快照中的接口扩展、上下文和作用域引用。
 */
@Component
@RequiredArgsConstructor
public class UiConfigInterfaceReferenceValidator {

    /** 统一扩展定义查询入口。 */
    private final UiExtensionDefinitionMapper dataSourceMapper;
    /** 发布快照和操作文档 JSON 编解码器。 */
    private final JsonDocumentCodec codec;
    private final EntityFieldMapper entityFields;
    private final SysDictPort dictionaries;

    /**
     * 校验界面配置接口引用；不满足约束时阻止后续处理。
     *
     * @param snapshot 快照，作为 {@code codec.write} 的输入影响后续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    public void validate(Map<String, Object> snapshot) {
        String document = codec.write(
                snapshot,
                "待发布UI配置");
        if (document.contains("\"sourceType\":\"SQL\"")
                || document.contains("\"sourceType\":\"SCRIPT\"")
                || document.contains("\"sourceType\":\"URL\"")
                || document.contains("\"sql\":")
                || document.contains("\"script\":")
                || document.contains("\"url\":")) {
            throw new IllegalArgumentException(
                    "发布配置禁止包含任意 SQL、脚本或外网 URL 数据源");
        }
        validateValue(snapshot, "$", owner(snapshot));
        validatePickerTargets(snapshot);
    }

    /**
     * 校验可编辑列表草稿中的直接接口引用。
     *
     * <p>mutable DTO 只接受 extensionId，不解析历史 serviceId + operationCode；
     * 旧 pair 仅由不可变发布快照和导入适配器处理。</p>
     *
     * @param listId 列表 ID；新建列表可为空，此时 LIST 作用域接口不会匹配
     * @param entityId 列表所属实体 ID
     * @param queryExtensionId 列表查询接口扩展 ID
     * @param fields 列表字段草稿
     */
    public void validateListDraft(
            String listId,
            String entityId,
            String queryExtensionId,
            List<EntityListField> fields) {
        Owner owner = new Owner("LIST", listId, entityId);
        if (StringUtils.hasText(queryExtensionId)) {
            validateReference(
                    Map.of("queryInterfaceExtensionId", queryExtensionId),
                    "queryInterfaceExtensionId",
                    null,
                    UiDataSourceUsages.LIST_QUERY,
                    "$.list",
                    owner);
        }
        List<EntityListField> safeFields = fields == null
                ? List.of() : fields;
        for (int index = 0; index < safeFields.size(); index++) {
            EntityListField field = safeFields.get(index);
            if (field == null || !StringUtils.hasText(
                    field.getInterfaceExtensionId())) {
                continue;
            }
            validateReference(
                    Map.of("interfaceExtensionId",
                            field.getInterfaceExtensionId()),
                    "interfaceExtensionId",
                    null,
                    UiDataSourceUsages.LIST_COLUMN,
                    "$.fields[" + index + "]",
                    owner);
        }
    }

    /**
     * 校验值；不满足约束时阻止后续处理。
     *
     * @param value 待校验值的原始输入，结果供调用方继续使用
     * @param path 路径，作为 {@code validateReference} 的输入影响后续处理
     * @param owner 归属方，供本方法校验值时使用
     */
    private void validateValue(
            Object value,
            String path,
            Owner owner) {
        if (value instanceof Map<?, ?> map) {
            validateCascader(map, path, owner);
            validatePicker(map, path, owner);
            validateReference(
                    map,
                    "extensionId",
                    null,
                    null,
                    path,
                    owner);
            validateReference(
                    map,
                    "interfaceExtensionId",
                    null,
                    UiDataSourceUsages.LIST_COLUMN,
                    path,
                    owner);
            validateReference(
                    map,
                    "queryInterfaceExtensionId",
                    null,
                    UiDataSourceUsages.LIST_QUERY,
                    path,
                    owner);
            // 历史发布快照不可改写 hash，继续只读识别旧 pair。
            validateReference(
                    map,
                    "serviceId",
                    "operationCode",
                    null,
                    path,
                    owner);
            validateReference(
                    map,
                    "dataSourceId",
                    "dataSourceOperationCode",
                    UiDataSourceUsages.LIST_COLUMN,
                    path,
                    owner);
            validateReference(
                    map,
                    "queryDataSourceId",
                    "queryOperationCode",
                    UiDataSourceUsages.LIST_QUERY,
                    path,
                    owner);
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                validateValue(
                        entry.getValue(),
                        path + "." + entry.getKey(),
                        owner);
            }
        } else if (value instanceof List<?> list) {
            for (int index = 0;
                    index < list.size();
                    index++) {
                validateValue(
                        list.get(index),
                        path + "[" + index + "]",
                        owner);
            }
        }
    }

    /**
     * 级联接口必须在字段自己的 FIELD_OPTIONS 中声明，不能借用同页其他接口。
     * 节点持久化文档与导入后的结构化快照均在此检查，避免绕过设计器发布非法配置。
     */
    private void validateCascader(Map<?, ?> node, String path, Owner owner) {
        // 配置中的任意业务对象也可能含 componentType；仅处理真实字段节点/旧字段投影。
        if (!node.containsKey("nodeType")
                && !(node.containsKey("componentType")
                && path.matches(".*\\.(?:nodes|legacyFields|fields)\\[\\d+\\]"))) return;
        Map<String, Object> props = configurationMap(
                node.containsKey("props") ? node.get("props") : node.get("propsDocument"),
                "级联字段属性");
        String component = text(props.get("componentType"));
        if (!StringUtils.hasText(component)) component = text(node.get("componentType"));
        if (!"CASCADER".equals(normalize(component))) return;
        Map<String, Object> componentProps = configurationMap(
                props.containsKey("componentProps") ? props.get("componentProps") : node.get("componentProps"),
                "级联组件参数");
        Map<String, Object> bindings = configurationMap(
                node.containsKey("dataSourceBindings") ? node.get("dataSourceBindings")
                        : node.get("dataSourceBindingsDocument"), "级联接口绑定");
        Map<?, ?> binding = CascaderFieldConfigurationPolicy.validate(componentProps, bindings, path);
        if (binding.isEmpty()) return;
        boolean direct = StringUtils.hasText(text(binding.get("extensionId")));
        validateReference(binding, direct ? "extensionId" : "serviceId",
                direct ? null : "operationCode", UiDataSourceUsages.FIELD_OPTIONS, path, owner);
    }

    private Map<String, Object> configurationMap(Object value, String label) {
        if (value == null) return Map.of();
        if (value instanceof Map<?, ?>) return stringMap(value);
        if (value instanceof String document) {
            return StringUtils.hasText(document) ? codec.readObject(document, label) : Map.of();
        }
        throw new IllegalArgumentException(label + "必须为 JSON 对象");
    }

    /** 按选择器来源校验当前字段的配置，接口必须属于字段允许的作用域。 */
    private void validatePicker(Map<?, ?> node, String path, Owner owner) {
        if (!node.containsKey("nodeType") && !path.matches(".*\\.(?:nodes|legacyFields|fields)\\[\\d+\\]")) return;
        Map<String, Object> props = configurationMap(node.containsKey("props") ? node.get("props") : node.get("propsDocument"), "选择器字段属性");
        String component = firstText(props.get("componentType"), node.get("componentType"));
        if (!"DATA_PICKER".equals(normalize(component))) return;
        if (!"ENTITY_FIELD".equals(normalize(text(node.get("bindingType"))))
                && !StringUtils.hasText(firstText(props.get("fieldId"), node.get("fieldId")))) {
            throw new IllegalArgumentException("数据选择器必须绑定实体属性");
        }
        String fieldType = firstText(props.get("fieldType"), node.get("fieldType"));
        Map<String, Object> componentProps = configurationMap(props.containsKey("componentProps") ? props.get("componentProps") : node.get("componentProps"), "选择器组件参数");
        Map<String, Object> bindings = configurationMap(node.containsKey("dataSourceBindings") ? node.get("dataSourceBindings") : node.get("dataSourceBindingsDocument"), "选择器接口绑定");
        var validated = DataPickerConfigurationPolicy.validate(componentProps, bindings,
                firstText(props.get("fieldCode"), node.get("fieldCode")), normalize(fieldType));
        validated.forEach((usage, binding) -> validateReference(binding, "extensionId", null, usage, path, owner));
        if ("DICTIONARY".equals(componentProps.get("pickerSource"))) {
            validatePickerDictionary(node, props, componentProps, owner);
        } else if ("QUERY_SCHEMA".equals(DataPickerConfigurationPolicy.schemaMode(componentProps, bindings))) {
            String id = text(validated.get(UiDataSourceUsages.FIELD_PICKER_QUERY).get("extensionId"));
            var query = resolveDefinition(id, null);
            DataPickerConfigurationPolicy.validateQuerySchema(DataPickerConfigurationPolicy.schema(componentProps, bindings),
                    configurationMap(query.getOutputSchemaDocument(), "分页接口输出 Schema"));
        }
    }

    /** 发布和激活前以真实实体字段为准，避免 SELECT 候选与实体保存校验使用不同的表。 */
    private void validatePickerDictionary(Map<?, ?> node, Map<?, ?> props, Map<?, ?> componentProps, Owner owner) {
        String code = DataPickerConfigurationPolicy.dictionaryCode(componentProps);
        String fieldCode = firstText(props.get("fieldCode"), node.get("fieldCode"));
        String bindingRef = firstText(node.get("bindingRef"), fieldCode);
        String label = firstText(props.get("fieldLabel"), fieldCode);
        EntityField field = owner == null ? null : entityFields.findByEntityIdAndFieldCode(owner.entityId(), bindingRef);
        if (field == null || !Objects.equals(fieldCode, field.getFieldCode())
                || !Objects.equals(normalize(firstText(props.get("fieldType"), node.get("fieldType"))), String.valueOf(field.getFieldType()))) {
            throw new IllegalArgumentException("数据选择器「" + label + "」的实体属性不存在或类型已变化");
        }
        if (field.getFieldType() == EntityField.FieldType.SELECT && !Objects.equals(code, field.getDictType())) {
            throw new IllegalArgumentException("数据选择器「" + label + "」必须使用 SELECT 属性绑定的数据字典");
        }
        if (!dictionaries.isActiveDictionary(code)) {
            throw new IllegalArgumentException("数据选择器「" + label + "」的数据字典「" + code + "」不存在或已停用");
        }
    }

    /** 回填目标必须是当前表单实际绑定的属性，并在发布前校验类型；不能把结构节点或外部字段作为目标。 */
    private void validatePickerTargets(Map<String, Object> snapshot) {
        Map<String, Map<String, Object>> fields = new java.util.LinkedHashMap<>();
        for (String collection : List.of("nodes", "legacyFields")) {
            if (!(snapshot.get(collection) instanceof List<?> nodes)) continue;
            for (Object item : nodes) {
                Map<String, Object> node = stringMap(item);
                Map<String, Object> field = configurationMap(node.containsKey("props") ? node.get("props") : node.get("propsDocument"), "表单字段属性");
                if (field.isEmpty()) field = node;
                String code = text(field.get("fieldCode"));
                String bindingType = text(node.get("bindingType"));
                if (StringUtils.hasText(code) && (StringUtils.hasText(text(field.get("fieldId"))) || "ENTITY_FIELD".equals(normalize(bindingType)))) fields.put(code, field);
            }
        }
        for (Map<String, Object> field : fields.values()) {
            if (!"DATA_PICKER".equals(normalize(text(field.get("componentType"))))) continue;
            Map<String, Object> props = configurationMap(field.get("componentProps"), "选择器组件参数");
            Map<String, String> sourceTypes = DataPickerConfigurationPolicy.validateSchema(
                    DataPickerConfigurationPolicy.schema(props, Map.of()));
            if (!(props.get("pickerMappings") instanceof List<?> mappings)) continue;
            for (Object item : mappings) {
                Map<String, Object> mapping = stringMap(item);
                String source = text(mapping.get("sourcePath")).substring("selection.data.".length());
                String target = text(mapping.get("targetPath")).substring("form.".length());
                Map<String, Object> targetField = fields.get(target);
                if (targetField == null || !DataPickerConfigurationPolicy.compatibleTypes(sourceTypes.get(source), normalize(text(targetField.get("fieldType"))))) {
                    throw new IllegalArgumentException("数据选择器回填目标不存在或类型不兼容: " + target);
                }
            }
        }
    }

    private String firstText(Object first, Object second) {
        return StringUtils.hasText(text(first)) ? text(first) : text(second);
    }

    /**
     * 校验引用；不满足约束时阻止后续处理。
     *
     * @param value 待校验引用的原始输入，结果供调用方继续使用
     * @param serviceKey 服务键，后续用于授权校验、关联或幂等去重
     * @param operationKey 操作键，后续用于授权校验、关联或幂等去重
     * @param bindingCode 绑定编码，后续用于校验引用时定位或关联目标
     * @param path 路径，作为 {@code IllegalArgumentException} 的输入影响后续处理
     * @param owner 归属方，作为 {@code IllegalArgumentException} 的输入影响后续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private void validateReference(
            Map<?, ?> value,
            String serviceKey,
            String operationKey,
            String bindingCode,
            String path,
            Owner owner) {
        String serviceId = text(value.get(serviceKey));
        if (!StringUtils.hasText(serviceId)) {
            return;
        }
        String operationCode = operationKey == null
                ? null : text(value.get(operationKey));
        if (operationKey != null && !StringUtils.hasText(operationCode)) {
            throw new IllegalArgumentException(
                    "发布配置接口绑定缺少 "
                            + operationKey
                            + ": "
                            + path);
        }
        UiExtensionDefinition definition = resolveDefinition(
                serviceId, operationCode);
        if (definition == null
                || !"INTERFACE".equals(normalize(
                        definition.getExtensionType()))
                || !Boolean.TRUE.equals(
                        definition.getEnabled())
                || Integer.valueOf(1).equals(
                        definition.getDeleted())) {
            throw new IllegalArgumentException(
                    "发布配置引用的接口扩展不存在或未启用: "
                            + path
                            + "."
                            + serviceKey
                            + "="
                            + serviceId);
        }
        if (owner == null) {
            throw new IllegalArgumentException(
                    "发布配置缺少接口绑定所有者身份: "
                            + path);
        }
        String contextType = normalize(
                definition.getInterfaceContextType());
        if (!owner.type().equals(contextType)) {
            throw new IllegalArgumentException(
                    "接口操作上下文 "
                            + contextType
                            + " 与发布类型 "
                            + owner.type()
                            + " 不一致: "
                            + serviceId);
        }
        validateBindingContract(
                bindingCode,
                definition,
                serviceId);
        if (!definition.matchesScope(owner.entityId(), owner.type(), owner.id())) {
            throw new IllegalArgumentException(
                    "接口扩展作用域与发布对象不一致: "
                            + serviceId);
        }
    }

    /**
     * 按新 extensionId 或历史 serviceId + operationCode 解析迁移后的定义。
     *
     * @param extensionOrServiceId 扩展或服务ID，后续用于解析定义时定位或关联目标
     * @param operationCode 操作编码，后续用于解析定义时定位或关联目标
     * @return 解析后的定义结果，供调用方继续处理
     */
    private UiExtensionDefinition resolveDefinition(
            String extensionOrServiceId,
            String operationCode) {
        UiExtensionDefinition definition =
                dataSourceMapper.selectById(extensionOrServiceId);
        if (definition != null || !StringUtils.hasText(operationCode)) {
            return definition;
        }
        return dataSourceMapper.selectOne(
                new LambdaQueryWrapper<UiExtensionDefinition>()
                        .eq(UiExtensionDefinition::getExtensionType,
                                "INTERFACE")
                        .eq(UiExtensionDefinition::getLegacyServiceId,
                                extensionOrServiceId)
                        .eq(UiExtensionDefinition::getProviderOperationCode,
                                operationCode)
                        .eq(UiExtensionDefinition::getDeleted, 0));
    }

    /**
     * 校验绑定契约；不满足约束时阻止后续处理。
     *
     * @param bindingCode 绑定编码，后续用于校验绑定契约时定位或关联目标
     * @param definition 定义，供本方法校验绑定契约时使用
     * @param extensionId 扩展ID，后续用于校验绑定契约时定位或关联目标
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private void validateBindingContract(
            String bindingCode,
            UiExtensionDefinition definition,
            String extensionId) {
        if (bindingCode != null && UiDataSourceUsages.FIELD_PICKER_USAGES.contains(bindingCode)) {
            Map<String, Object> schema = configurationMap(definition.getOutputSchemaDocument(), "接口输出Schema");
            if (!"READ".equals(normalize(definition.getInterfaceKind())) || !DataPickerConfigurationPolicy.supportsOutputSchema(bindingCode, schema)) {
                throw new IllegalArgumentException("数据选择器必须使用符合固定返回契约的 READ 接口: " + extensionId);
            }
            return;
        }
        if (!UiDataSourceUsages.LIST_QUERY.equals(bindingCode)
                && !UiDataSourceUsages.LIST_COLUMN.equals(bindingCode)
                && !UiDataSourceUsages.FIELD_OPTIONS.equals(bindingCode)) {
            return;
        }
        if (!"READ".equals(normalize(
                definition.getInterfaceKind()))) {
            throw new IllegalArgumentException(
                    "选项、列表查询和列接口必须为 READ: " + extensionId);
        }
        Map<String, Object> outputSchema = StringUtils.hasText(
                definition.getOutputSchemaDocument())
                ? codec.readObject(
                        definition.getOutputSchemaDocument(),
                        "接口输出Schema")
                : Map.of();
        if (UiDataSourceUsages.FIELD_OPTIONS.equals(bindingCode)) {
            if (!"ARRAY".equals(normalize(text(outputSchema.get("type"))))) {
                throw new IllegalArgumentException("级联选项接口输出 Schema 必须为 array: " + extensionId);
            }
            return;
        }
        if (UiDataSourceUsages.LIST_COLUMN.equals(bindingCode)) {
            if (!"OBJECT".equals(normalize(text(
                    outputSchema.get("type"))))) {
                throw new IllegalArgumentException(
                        "列表列接口输出 Schema 必须为 object: "
                                + extensionId);
            }
            return;
        }
        Map<String, Object> properties =
                stringMap(outputSchema.get("properties"));
        Map<String, Object> records =
                stringMap(properties.get("records"));
        if (!"OBJECT".equals(normalize(text(
                outputSchema.get("type"))))
                || !"ARRAY".equals(normalize(text(
                        records.get("type"))))) {
            throw new IllegalArgumentException(
                    "列表查询接口输出 Schema 必须包含 records 数组: "
                            + extensionId);
        }
    }

    /**
     * 处理归属方，并将结果传给后续步骤。
     *
     * @param snapshot 快照，作为 {@code normalize} 的输入影响后续处理
     * @return 处理后的归属方结果，供调用方继续处理
     */
    private Owner owner(Map<String, Object> snapshot) {
        String type = normalize(text(snapshot.get("configType")));
        Map<String, Object> config = stringMap(
                snapshot.get(type.toLowerCase(Locale.ROOT)));
        if (!List.of("FORM", "LIST", "ENTITY").contains(type)
                || config.isEmpty()) {
            return null;
        }
        String id = text(config.get("id"));
        String entityId = "ENTITY".equals(type)
                ? id
                : text(config.get("entityId"));
        return StringUtils.hasText(id)
                && StringUtils.hasText(entityId)
                ? new Owner(type, id, entityId)
                : null;
    }

    /**
     * 将输入映射的键规范为字符串，供后续序列化和字段读取。
     *
     * @param value 待处理字符串映射的原始输入，结果供调用方继续使用
     * @return 字符串映射键值结果，供调用方继续处理
     */
    private Map<String, Object> stringMap(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        java.util.LinkedHashMap<String, Object> result =
                new java.util.LinkedHashMap<>();
        map.forEach((key, child) ->
                result.put(String.valueOf(key), child));
        return result;
    }

    /**
     * 将输入转换为文本，供后续校验、映射或展示使用。
     *
     * @param value 待处理文本的原始输入，结果供调用方继续使用
     * @return 处理后的文本文本，供调用方比较或展示
     */
    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 规范化输入值，确保后续比较和持久化使用一致格式。
     *
     * @param value 待规范化界面配置接口引用的原始输入，结果供调用方继续使用
     * @return 规范化后的界面配置接口引用文本，供调用方比较或展示
     */
    private String normalize(String value) {
        return StringUtils.hasText(value)
                ? value.trim().toUpperCase(Locale.ROOT)
                : "";
    }

    /**
     * 发布快照解析出的可信所有者。
     *
     * @param type 所有者类型：FORM、LIST 或 ENTITY
     * @param id 所有者对象 ID
     * @param entityId 所有者所属实体 ID
     */
    private record Owner(
            String type,
            String id,
            String entityId) {
    }
}
