package com.workflow.entity.form.application;

import com.workflow.admin.security.context.UserContext;
import com.workflow.contracts.entity.form.spi.FormFieldPrecheckProvider;
import com.workflow.core.error.BusinessForbiddenException;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.entity.data.application.EntityDataDynamicService;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.form.application.validation.PublishedFormCrossFieldValidator;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormField;
import com.workflow.entity.permission.application.EntityActionCapabilityService;
import com.workflow.entity.permission.application.EntityPermissionAction;
import com.workflow.entity.ui.application.UiConfigReleaseService;
import com.workflow.port.entity.model.ui.UiRuntimePurpose;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 从可信发布绑定执行填写阶段的预检。请求仅提供字段值和已有运行入口坐标。 */
@Service
@RequiredArgsConstructor
public class PublishedFormFieldPrecheckService {
    private final UiConfigReleaseService releases;
    private final EntityDefinitionMapper definitions;
    private final EntityActionCapabilityService capabilities;
    private final EntityDataDynamicService data;
    private final FormFieldPrecheckRegistry registry;
    private final PublishedFormCrossFieldValidator fieldState;
    private final JsonDocumentCodec codec;

    public record Request(String configHash, Map<String, Object> runtimeContext, String fieldCode,
                          String trigger, Object value, Map<String, Object> formData) { }

    /**
     * 校验入口、当前发布摘要和字段状态，再执行已配置的只读实现。
     * 客户端无法选择另一个 Provider、覆盖参数或让额外字段进入 SPI。
     */
    @Transactional(readOnly = true)
    public FormFieldPrecheckProvider.Result precheck(String formId, Request request) {
        if (request == null || !StringUtils.hasText(request.fieldCode())
                || !StringUtils.hasText(request.configHash())
                || !("BLUR".equals(request.trigger()) || "CHANGE".equals(request.trigger()))) {
            throw new IllegalArgumentException("预检需要表单摘要、字段和填写触发时机");
        }
        Map<String, Object> runtimeContext = request.runtimeContext() == null ? Map.of() : request.runtimeContext();
        var resolved = releases.resolveAuthorizedRuntimeFormRelease(formId, request.configHash(), runtimeContext);
        var entry = releases.authorizeRuntimeContext(formId, runtimeContext);
        if (entry.purpose() == UiRuntimePurpose.HISTORICAL || entry.readonly()) {
            throw new BusinessForbiddenException("FORM_FIELD_PRECHECK_FORBIDDEN", "当前表单入口不允许编辑");
        }
        if (!StringUtils.hasText(resolved.releaseId())) {
            throw new IllegalArgumentException("字段预检需要已发布表单");
        }
        var form = resolved.form();
        var definition = definitions.selectById(form.getEntityId());
        if (definition == null) throw new IllegalArgumentException("表单绑定的实体不存在");
        String entityCode = definition.getEntityCode();
        boolean nested = runtimeContext.get("componentPath") instanceof List<?> path && !path.isEmpty();
        boolean approval = entry.purpose() == UiRuntimePurpose.ACTIVE_TASK;
        Object rawId = runtimeContext.get(nested ? "childRecordId" : "recordId");
        String recordId = !nested && approval ? entry.recordId() : rawId instanceof String id ? id : null;
        String mode;
        if (approval) {
            capabilities.requireStandardPermission(entityCode, EntityPermissionAction.APPROVE);
            mode = "approve";
        } else if (StringUtils.hasText(recordId)) {
            capabilities.requireStandardPermission(entityCode, EntityPermissionAction.UPDATE);
            mode = "edit";
        } else {
            capabilities.requireStandardPermission(entityCode, EntityPermissionAction.CREATE);
            mode = "create";
        }
        if (StringUtils.hasText(recordId)) data.requireAccessibleById(entityCode, recordId, null);

        var fields = FormCrossFieldRulePolicy.boundFields(form);
        EntityFormField field = fields.stream().filter(item -> request.fieldCode().equals(item.getFieldCode()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("当前发布表单没有此字段"));
        var validation = codec.readObject(field.getValidationRules(), "已发布字段校验规则");
        var rule = FormCustomValidatorRulePolicy.binding(validation, FormCustomValidatorRulePolicy.REMOTE_PRECHECK);
        if (!(rule.get("triggers") instanceof List<?> triggers) || !triggers.contains(request.trigger())) {
            throw new IllegalArgumentException("当前字段未配置此预检时机");
        }
        Set<String> fieldCodes = fields.stream().map(EntityFormField::getFieldCode).collect(Collectors.toSet());
        if (!fieldState.editableInMode(form, field, mode)) {
            throw new BusinessForbiddenException("FORM_FIELD_PRECHECK_FORBIDDEN", "当前字段不可编辑");
        }
        var binding = registry.validate(rule, field.getFieldCode(), fieldCodes);
        Map<String, Object> submitted = request.formData() == null ? Map.of() : request.formData();
        Map<String, Object> related = new LinkedHashMap<>();
        for (String code : binding.fieldCodes()) {
            // containsKey 区分未提供与明确清空，避免把空值偷偷换成数据库旧值。
            if (submitted.containsKey(code)) related.put(code, submitted.get(code));
        }
        return Objects.requireNonNull(binding.provider().validate(new FormFieldPrecheckProvider.Input(
                formId, entityCode, field.getFieldCode(), recordId, approval ? entry.taskId() : null,
                UserContext.getUserId(), request.value(), Collections.unmodifiableMap(related), binding.configuration())),
                "字段预检实现未返回结果");
    }
}
