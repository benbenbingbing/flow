package com.workflow.migration.application;

import com.workflow.port.system.SysPositionPort;

import com.workflow.port.system.SysOrganizationPort;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.contracts.process.assignment.model.PersonResolverConfigurationValidationRequest;
import com.workflow.contracts.process.assignment.spi.PersonResolverConfigurationValidationProvider;
import com.workflow.entity.definition.application.EntityUserPathMetadata;
import com.workflow.process.assignment.application.PersonResolverRuntimeService;
import com.workflow.process.assignment.domain.EntityUserReferenceFieldConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

import static com.workflow.migration.application.ConfigMigrationAssignmentSupport.*;
import static com.workflow.port.entity.EntityUserPathPort.USER_ID_FIELD;

/** 导入目标的动态人员依赖校验；只验证目录和静态配置，不运行解析器获取人员。 */
@Component
@RequiredArgsConstructor
class ConfigMigrationAssignmentTargetValidator {
    private final PersonResolverRuntimeService resolverRuntimeService;
    private final SysOrganizationPort organizationDirectory;
    private final SysPositionPort positions;
    private final List<PersonResolverConfigurationValidationProvider> configurationValidators;

    /**
     * 检查岗位、层级、人员字段及解析器。字段查询由调用方提供，允许引用同包即将发布的实体。
     * 配置非法时抛出可展示的原因；目录缺失返回 false。
     *
     * @param dependency 依赖，作为 {@code key.equals} 的输入影响后续处理
     * @param type 类型标识，决定后续已解析采用的处理分支
     * @param key 键，后续用于授权校验、关联或幂等去重
     * @param mapping 映射，供本方法处理已解析时使用
     * @param fieldLookup 字段查找，供本方法处理已解析时使用
     * @return 已解析条件成立时为 true，否则为 false
     */
    boolean resolved(Map<String, Object> dependency, String type, String key,
            BiFunction<String, String, String> mapping,
            Function<String, Map<String, Object>> fieldLookup) {
        if ("POSITION".equals(type)) return positions.requireEnabledPosition(key) != null;
        if ("ORG_BUSINESS_LEVEL".equals(type)) return organizationDirectory.isOrganizationBusinessLevelEnabled(key);
        if ("ENTITY_PATH_FIELD".equals(type) || "ENTITY_PATH_RELATION".equals(type)) {
            String[] parts = key.split("/", 2);
            if (parts.length != 2) return false;
            String coordinate = key.equals(dependency.get("key")) ? mapping.apply("ENTITY", parts[0]) + "/" + parts[1] : key;
            return !fieldLookup.apply(("ENTITY_PATH_RELATION".equals(type) ? "relation:" : "path:") + coordinate).isEmpty();
        }
        if ("ENTITY_USER_FIELD".equals(type)) {
            String[] parts = key.split("/", 2);
            if (parts.length != 2) return false;
            String coordinate = key.equals(dependency.get("key"))
                    ? mapping.apply("ENTITY", parts[0]) + "/" + parts[1] : key;
            return !fieldLookup.apply(coordinate).isEmpty();
        }
        if (!"PERSON_RESOLVER".equals(type)) return false;

        for (Map<String, Object> reference : maps(dependency.get("references"))) {
            PersonResolveUsage usage = PersonResolveUsage.valueOf(text(reference.get("usage")));
            if (!resolverRuntimeService.supportsConfigured(key, usage)) return false;
            // 参数先执行与 BPMN 完全相同的编码映射，再用目标环境的校验器检查。
            Map<String, Object> config = new java.util.LinkedHashMap<>();
            config.put("assigneeType", "interface");
            config.put("resolverCode", dependency.get("key"));
            config.put("assignmentMode", reference.get("assignmentMode"));
            config.put("extraParams", reference.get("extraParams"));
            String mapped = rewriteNodeConfig(write(Map.of("assigneeConfig", config)), reference,
                    (refType, refKey, context) -> mapping.apply(refType, refKey));
            Map<String, Object> params = object(object(read(mapped).get("assigneeConfig")).get("extraParams"));
            String mode = text(reference.get("assignmentMode"));
            boolean multi = Boolean.TRUE.equals(reference.get("multiInstance"));
            if (EntityUserReferenceFieldConfig.RESOLVER_CODE.equals(key)) {
                // 新实体尚未落库，直接验证包内字段；不能提前调用依赖目标库的字段解析器。
                EntityUserReferenceFieldConfig fieldConfig = EntityUserReferenceFieldConfig.parse(params);
                fieldConfig.validateAssignmentMode(mode, multi);
                if (fieldConfig.schemaVersion() == 2) {
                    if (!validatePath(fieldConfig, mode, multi, usage, fieldLookup)) return false;
                    continue;
                }
                Map<String, Object> field = fieldLookup.apply(fieldConfig.entityCode() + "/" + fieldConfig.fieldCode());
                if (field.isEmpty()) return false;
                if (usage == PersonResolveUsage.ASSIGNEE) {
                    fieldConfig.validateFieldCardinality(mode, multi,
                            "MULTI_REFERENCE".equals(text(field.get("fieldType"))));
                }
            } else {
                // 待导入字段可能尚未落库，先按包内元数据核对相对人员的单选约束。
                if ("relativeOrgPosition".equals(key) && "ENTITY_USER_FIELD".equalsIgnoreCase(text(params.get("subject")))) {
                    var field = fieldLookup.apply(text(params.get("entityCode")) + "/" + text(params.get("fieldCode")));
                    if (field.isEmpty() || "MULTI_REFERENCE".equals(text(field.get("fieldType")))) return false;
                }
                boolean validated = false;
                for (PersonResolverConfigurationValidationProvider validator : configurationValidators) {
                    if (key.equals(validator.resolverCode())) {
                        validator.validate(new PersonResolverConfigurationValidationRequest(
                                usage, mode, multi, params));
                        validated = true;
                    }
                }
                if ("relativeOrgPosition".equals(key) && !validated) {
                    throw new IllegalArgumentException("相对组织职务的配置校验器未注册");
                }
            }
        }
        // 新快照必须有用途及配置上下文，防止不完整的解析器依赖静默通过。
        return !maps(dependency.get("references")).isEmpty();
    }
    /** 导入预检可读取同包待发布关系，发布阶段仍由权威编译器复核实际定义与版本。 */
    private boolean validatePath(EntityUserReferenceFieldConfig config, String mode, boolean multi,
            PersonResolveUsage usage, Function<String, Map<String, Object>> lookup) {
        String current = config.entityCode();
        boolean multiple = false;
        for (int i = 0; i < config.path().size(); i++) {
            var step = config.path().get(i);
            if (!current.equals(step.sourceEntityCode())) return false;
            boolean parent = "PARENT_RELATION".equals(step.type());
            boolean reverse = parent || "REVERSE_REFERENCE".equals(step.type());
            boolean relation = parent || "RELATION".equals(step.type());
            Map<String, Object> value = lookup.apply((relation ? "relation:" : "path:")
                    + (reverse ? step.targetEntityCode() : current) + "/" + step.code());
            if (value.isEmpty()) return false;
            // 普通文本没有引用目标，按字段类型和末级位置校验；保留上游关系累计的基数。
            if (USER_ID_FIELD.equals(step.type())) {
                String fieldType = text(value.get("fieldType"));
                boolean auditReference = "REFERENCE".equals(fieldType)
                        && EntityUserPathMetadata.isAuditUserField(step.code(), Boolean.TRUE.equals(value.get("isSystem")));
                if (i != config.path().size() - 1 || !"sys_user".equals(step.targetEntityCode())
                        || (!"STRING".equals(fieldType) && !auditReference)) return false;
                current = step.targetEntityCode();
                continue;
            }
            String target = relation ? text(value.get("childEntityCode")) : text(value.get("refEntityCode"));
            // 旧发布快照仍可能把系统提交人和审计身份记为 STRING，沿用正式路径编译规则。
            if ("REFERENCE_FIELD".equals(step.type())
                    && EntityUserPathMetadata.isDynamicSystemUserField(step.code(), Boolean.TRUE.equals(value.get("isSystem")))) {
                target = "sys_user";
            }
            if (!relation && target.isEmpty()) {
                String kind = text(value.get("refEntityType"));
                if (kind.isEmpty()) kind = text(value.get("fieldType"));
                target = switch (kind) { case "USER" -> "sys_user"; case "DEPT" -> "sys_organization";
                    case "ROLE" -> "sys_role"; case "GROUP" -> "sys_group"; default -> ""; };
            }
            if (!(reverse ? current : step.targetEntityCode()).equals(target)) return false;
            multiple |= !parent && (reverse || (relation ? !"ONE_TO_ONE".equals(value.get("relationType"))
                    : "MULTI_REFERENCE".equals(value.get("fieldType"))));
            current = step.targetEntityCode();
        }
        if (!"sys_user".equals(current)) return false;
        if (usage == PersonResolveUsage.ASSIGNEE) config.validateFieldCardinality(mode, multi, multiple);
        return true;
    }

}
