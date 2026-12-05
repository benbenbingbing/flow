package com.workflow.entity.form.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.port.process.model.ProcessCatalogItem;
import com.workflow.port.entity.context.ui.UiRuntimeResolutionContext;
import com.workflow.port.process.ProcessDefinitionConfigPort;
import com.workflow.port.process.ProcessRecordPermissionPort;
import com.workflow.port.process.ProcessTaskPermissionPort.ActionableTaskContext;
import com.workflow.core.error.BusinessForbiddenException;
import com.workflow.core.error.ForbiddenException;
import com.workflow.core.logging.LogValue;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.entity.data.api.response.EntityDataDTO;
import com.workflow.entity.data.application.EntityDataDynamicService;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityDefinition;
import com.workflow.entity.form.api.request.FormActionResolveRequest;
import com.workflow.entity.form.api.response.FormActionRuntimeDTO;
import com.workflow.entity.form.infrastructure.persistence.mapper.EntityFormMapper;
import com.workflow.entity.form.infrastructure.persistence.mapper.EntityFormNodeMapper;
import com.workflow.entity.form.infrastructure.persistence.record.EntityForm;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormNode;
import com.workflow.entity.permission.api.response.EntityActionCapabilityDTO;
import com.workflow.contracts.entity.permission.model.EntityActionRule;
import com.workflow.entity.permission.application.EntityActionCapabilityService;
import com.workflow.entity.permission.application.EntityActionRuleStructurePolicy;
import com.workflow.entity.permission.application.EntityListActionConfigService;
import com.workflow.entity.permission.application.EntityPermissionAction;
import com.workflow.entity.ui.api.request.UiEventExecuteRequest;
import com.workflow.entity.ui.application.UiConfigReleaseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 表单按钮的约定默认值、发布快照解析与运行时鉴权。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class EntityFormActionService {
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<com.workflow.entity.excel.config.ExcelButtonAvailabilityService> excelAvailability;
    @org.springframework.beans.factory.annotation.Autowired
    private FormContextDefaults formContextParameters;

    private static final TypeReference<List<Map<String, Object>>> MAP_LIST =
            new TypeReference<>() {};
    private static final TypeReference<Map<String, Object>> MAP_OBJECT =
            new TypeReference<>() {};
    private static final Map<String, Set<String>> BUILT_IN_MODES = Map.of(
            "close", Set.of("create", "edit", "approve", "view"),
            "reset", Set.of("create", "edit"),
            "save", Set.of("create", "edit"),
            "saveAndStart", Set.of("create", "edit"),
            "restartProcess", Set.of("edit"),
            "submitApproval", Set.of("approve"));

    private final EntityFormMapper formMapper;
    private final EntityFormNodeMapper formNodeMapper;
    private final EntityDefinitionMapper definitionMapper;
    private final EntityDataDynamicService dataService;
    private final EntityActionCapabilityService capabilityService;
    private final EntityFormActionConfigPolicy configPolicy;
    private final UiConfigReleaseService releaseService;
    private final ProcessDefinitionConfigPort processCatalogPort;
    private final ProcessRecordPermissionPort processRecordReadAccessPort;
    private final EntityListActionConfigService listConfigs;
    private final JsonDocumentCodec codec;
    private final ObjectMapper objectMapper;

    /**
     * 解析当前用户在指定表单上下文中的按钮。
     *
     * @param request 本次请求，后续经校验后用于解析实体表单动作
     * @return 表单动作运行时集合，供调用方遍历或展示
     */
    public List<FormActionRuntimeDTO> resolve(
            FormActionResolveRequest request) {
        return resolve(request, null);
    }

    /** Embed 按钮读取沿用拦截器已确认的表单记录范围，再按当前模式计算各按钮权限。 */
    public List<FormActionRuntimeDTO> resolve(FormActionResolveRequest request,
            com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext.AuthorizedTarget target) {
        long started = System.nanoTime();
        try {
            RuntimeSource source = loadSource(request.getFormId(), request.getConfigHash(), request.getRuntimeContext());
            EntityDefinition definition = requireDefinition(source.form());
            requireEntityCode(request.getEntityCode(), definition);
            String mode = requireMode(request.getMode());
            String listKey = request.getListKey();
            // 独立编辑入口沿用详情读取的默认列表范围，避免详情可见而按钮按实体级范围被拒绝。
            if (target != null && ("view".equals(mode) || "edit".equals(mode))
                    && Objects.equals(target.formId(), source.form().getId())
                    && target.matchesViewRecord(definition.getEntityCode(), request.getRecordId())) {
                listKey = target.listKey();
            } else if ("edit".equals(mode) && !StringUtils.hasText(listKey)) {
                var defaultList = listConfigs.resolveListConfig(definition.getEntityCode(), null);
                listKey = defaultList == null ? null : defaultList.getListKey();
            }
            // 只优化普通编辑；审批和流程查看继续执行原有实例/任务/发布绑定授权链。
            boolean summary = "edit".equals(mode) && StringUtils.hasText(request.getRecordId())
                    && definition.getStorageMode() != EntityDefinition.StorageMode.SYSTEM
                    && !requiresAggregate(source, mode);
            EntityDataDTO row = summary
                    ? dataService.findAccessibleActionSummaryById(definition.getEntityCode(), request.getRecordId(), listKey)
                    : loadRow(definition, request.getRecordId(), listKey, mode, request.getTaskId(),
                            request.getRuntimeContext(), source).row();
            UiRuntimeResolutionContext entry = null;
            if (hasContextActions(source)) {
                entry = "create".equals(mode) ? releaseService.resolveNewRecordContext(definition.getEntityCode(), source.form().getId())
                        : releaseService.authorizeRuntimeContext(source.form().getId(), request.getRuntimeContext());
            }
            return resolveActions(source, definition, mode, row, entry);
        } finally {
            log.debug("表单按钮解析耗时: mode={}, elapsedMs={}", LogValue.safe(request.getMode()),
                    (System.nanoTime() - started) / 1_000_000);
        }
    }

    /**
     * 在内置表单动作产生业务副作用前，使用客户端会话携带的配置摘要和业务来源
     * 重新解析同一快照并校验按钮能力。
     *
     * <p>该入口只接受会触发服务端变更的 save/saveAndStart/restartProcess/submitApproval。
     * 配置摘要必须完整；摘要变化时停止提交，避免按用户未见过的按钮条件执行。</p>
     *
     * @param request 由服务端组装的表单、实体、记录及任务上下文
     * @param actionKey 待执行的内置按钮 key
     * @throws BusinessForbiddenException 发布上下文不完整或按钮不可执行时抛出
     */
    public void requireBuiltInMutationAction(
            FormActionResolveRequest request,
            String actionKey) {
        requireMutationActionReference(request, actionKey);
        FormActionRuntimeDTO action = resolve(request).stream()
                .filter(item -> actionKey.equals(item.getKey()))
                .filter(item -> "built-in".equals(item.getType()))
                .findFirst()
                .orElseThrow(EntityFormActionService::unavailableMutationAction);
        requireMutationActionEnabled(action.isVisible(), action.isEnabled(), action.getReason());
    }

    /**
     * 核对编程提交指定的发布表单和内置动作。行已由调用方授权，仍执行发布规则和流程状态校验。
     */
    public void requireBuiltInMutationForPort(
            FormActionResolveRequest request, String actionKey, EntityDataDTO row) {
        requireMutationActionReference(request, actionKey);
        String mode = requireMode(request.getMode());
        if (!Set.of("create", "edit").contains(mode)) throw unavailableMutationAction();
        requireReleasedMutationForPort(request, actionKey, row, mode);
    }

    /** 流程服务已核验节点的发布表单绑定。按真实流程坐标重读记录，再执行表单按钮状态规则。 */
    public void requireApprovalMutationForPort(FormActionResolveRequest request, String instanceId) {
        requireMutationActionReference(request, "submitApproval");
        if (!StringUtils.hasText(request.getEntityCode()) || !StringUtils.hasText(request.getRecordId())) {
            throw approvalContextMismatch();
        }
        var row = dataService.findById(request.getEntityCode(), request.getRecordId());
        if (row == null || !Objects.equals(instanceId, row.getProcessInstanceId())) throw approvalContextMismatch();
        requireReleasedMutationForPort(request, "submitApproval", row, "approve");
    }

    private BusinessForbiddenException approvalContextMismatch() {
        return new BusinessForbiddenException("UI_EVENT_APPROVAL_TASK_CONTEXT_MISMATCH", "审批表单与当前业务记录不一致");
    }

    private void requireReleasedMutationForPort(
            FormActionResolveRequest request, String actionKey, EntityDataDTO row, String mode) {
        if (!BUILT_IN_MODES.get(actionKey).contains(mode)) {
            throw unavailableMutationAction();
        }
        RuntimeSource source = loadSource(request.getFormId(), request.getConfigHash(), request.getRuntimeContext());
        EntityDefinition definition = requireDefinition(source.form());
        requireEntityCode(request.getEntityCode(), definition);
        var actionBar = configPolicy.actionBar(source.viewConfig());
        var overrides = mapOrEmpty(actionBar.get("builtInOverrides"));
        var button = applyOverride(defaultBuiltIn(actionKey, mode), mapOrEmpty(overrides.get(actionKey)), mode);
        if (definition.getStorageMode() == EntityDefinition.StorageMode.SYSTEM || !enabledForMode(button, mode)) {
            throw unavailableMutationAction();
        }
        var capability = builtInCapability(actionKey, definition, mode, row, button, false);
        requireMutationActionEnabled(capability.isVisible(), capability.isEnabled(), capability.getReason());
    }

    private void requireMutationActionReference(FormActionResolveRequest request, String actionKey) {
        if (request == null
                || !Set.of("save", "saveAndStart", "restartProcess", "submitApproval")
                .contains(actionKey)) {
            throw new IllegalArgumentException("不支持的表单内置变更动作");
        }
        if (!StringUtils.hasText(request.getFormId()) || !StringUtils.hasText(request.getConfigHash())) {
            throw new BusinessForbiddenException("FORM_CONFIGURATION_HASH_REQUIRED", "表单操作缺少配置摘要，请重新加载后核对");
        }
    }

    private static BusinessForbiddenException unavailableMutationAction() {
        return new BusinessForbiddenException("FORM_BUILT_IN_ACTION_NOT_AVAILABLE", "当前发布表单未开放该操作");
    }

    private void requireMutationActionEnabled(boolean visible, boolean enabled, String reason) {
        if (!visible || !enabled) {
            throw new BusinessForbiddenException(
                    "FORM_BUILT_IN_ACTION_DENIED",
                    StringUtils.hasText(reason) ? reason : "当前表单操作不可执行");
        }
    }

    /**
     * 从调用方已经固定并校验过的 Published Form 快照解析标准操作栏。
     *
     * <p>该入口供同一服务进程内的受信任运行时适配器使用，避免再次按 ACTIVE 指针
     * 解析表单而让历史会话漂移。{@code authorizedRow} 必须已经过当前 Flow 用户的
     * 普通模式的对象权限/DataScope、流程查看模式的实例读取权限与发布绑定，
     * 或审批模式的真实待办与配置来源绑定，
     * 以及调用方固定上下文校验；本方法只复用平台统一的按钮
     * 配置、权限和可用性规则求值。</p>
     *
     * @param publishedForm 当前会话固定的已发布表单快照
     * @param definition 表单所属实体定义
     * @param mode 标准表单模式
     * @param authorizedRow 已鉴权记录；CREATE 可为空
     * @return 与普通 Flow 表单相同的运行时按钮描述
     */
    public List<FormActionRuntimeDTO> resolveTrustedPublishedSnapshot(
            EntityForm publishedForm,
            EntityDefinition definition,
            String mode,
            EntityDataDTO authorizedRow) {
        if (publishedForm == null || definition == null
                || !Objects.equals(
                        publishedForm.getEntityId(), definition.getId())) {
            throw new IllegalArgumentException("发布表单与实体上下文不一致");
        }
        String normalizedMode = requireMode(mode);
        RuntimeSource source = new RuntimeSource(
                publishedForm,
                readViewConfig(publishedForm.getViewConfig()),
                publishedForm.getNodes() == null
                        ? List.of() : publishedForm.getNodes(),
                List.of(),
                null,
                null);
        return resolveActions(source, definition, normalizedMode, authorizedRow, null);
    }

    /** 同一次解析复用已固定的发布配置；调用方须完成对应运行模式的记录授权。 */
    private List<FormActionRuntimeDTO> resolveActions(RuntimeSource source, EntityDefinition definition,
            String normalizedMode, EntityDataDTO authorizedRow, UiRuntimeResolutionContext entry) {
        Map<String, Object> actionBar =
                configPolicy.actionBar(source.viewConfig());
        Map<String, Object> overrides =
                mapOrEmpty(actionBar.get("builtInOverrides"));

        List<FormActionRuntimeDTO> result = new ArrayList<>();
        if (definition.getStorageMode()
                == EntityDefinition.StorageMode.SYSTEM) {
            Map<String, Object> close = applyOverride(
                    defaultBuiltIn("close", normalizedMode),
                    mapOrEmpty(overrides.get("close")),
                    normalizedMode);
            if (!enabledForMode(close, normalizedMode)) {
                return result;
            }
            result.add(toRuntime(
                    source.form().getId(),
                    close,
                    evaluateOverrideRule(
                            definition.getEntityCode(),
                            close,
                            authorizedRow),
                    false));
            log.info(
                    "表单操作栏解析完成: formId={}, entityCode={}, mode={}, buttonCount={}, visibleCount={}, enabledCount={}, systemEntity=true",
                    LogValue.safe(source.form().getId()),
                    LogValue.safe(definition.getEntityCode()),
                    LogValue.safe(normalizedMode),
                    result.size(),
                    visibleCount(result),
                    enabledCount(result));
            return result;
        }

        for (String key : List.of(
                "close", "reset", "save",
                "saveAndStart", "restartProcess", "submitApproval")) {
            if (!BUILT_IN_MODES.get(key).contains(normalizedMode)) {
                continue;
            }
            Map<String, Object> button = applyOverride(
                    defaultBuiltIn(key, normalizedMode),
                    mapOrEmpty(overrides.get(key)),
                    normalizedMode);
            if (!enabledForMode(button, normalizedMode)) {
                continue;
            }
            EntityActionCapabilityDTO capability =
                    builtInCapability(
                            key,
                            definition,
                            normalizedMode,
                            authorizedRow,
                            button,
                            true);
            result.add(toRuntime(
                    source.form().getId(),
                    button,
                    capability,
                    false));
        }

        for (Map<String, Object> button :
                mapList(actionBar.get("customButtons"))) {
            if (Boolean.FALSE.equals(button.get("enabled"))
                    || !modes(button).contains(normalizedMode)) {
                continue;
            }
            String permission = text(button.get("perm"));
            EntityActionCapabilityDTO modeCapability =
                    customModeCapability(
                            definition,
                            normalizedMode,
                            authorizedRow);
            EntityActionCapabilityDTO configuredCapability =
                    capabilityService.evaluateConfiguredAction(
                            definition.getEntityCode(),
                            permission,
                            readRule(button),
                            authorizedRow);
            EntityActionCapabilityDTO combined = intersectCapabilities(modeCapability, configuredCapability);
            if (combined.isVisible() && combined.isEnabled() && hasContextConditions(button)) {
                combined = contextButtonCapability(button, normalizedMode, authorizedRow, entry, combined);
            }
            if (excelAvailability != null && combined.isVisible() && combined.isEnabled()) {
                String excelReason = excelAvailability.getObject().formReason(definition.getEntityCode(), source.form(), button,
                        authorizedRow == null ? null : authorizedRow.getId());
                if (StringUtils.hasText(excelReason)) combined = EntityActionCapabilityDTO.disabled(excelReason);
            }
            result.add(toRuntime(
                    source.form().getId(),
                    normalizeCustom(button),
                    combined,
                    true));
        }
        result.sort(Comparator.comparingInt(
                item -> item.getSort() == null
                        ? 0 : item.getSort()));
        log.info(
                "表单操作栏解析完成: formId={}, entityCode={}, mode={}, buttonCount={}, visibleCount={}, enabledCount={}, systemEntity=false",
                LogValue.safe(source.form().getId()),
                LogValue.safe(definition.getEntityCode()),
                LogValue.safe(normalizedMode),
                result.size(),
                visibleCount(result),
                enabledCount(result));
        return result;
    }

    private boolean hasContextActions(RuntimeSource source) {
        return mapList(configPolicy.actionBar(source.viewConfig()).get("customButtons")).stream().anyMatch(this::hasContextConditions);
    }

    private boolean hasContextConditions(Map<String, Object> button) {
        return button.get("contextVisibleWhen") != null || button.get("contextDisabledWhen") != null;
    }

    /** 服务端展示和事件执行共享按钮条件。条件读取已授权记录与入口，避免使用未经核验的按钮输入。 */
    private EntityActionCapabilityDTO contextButtonCapability(Map<String, Object> button, String mode,
            EntityDataDTO row, UiRuntimeResolutionContext entry, EntityActionCapabilityDTO available) {
        Map<String, Object> variables = formContextParameters == null ? Map.of()
                : formContextParameters.valuesForConfiguration(button, entry, mode);
        Map<String, Object> record = row == null ? Map.of()
                : com.workflow.entity.form.application.model.PublishedFormRecordView.flatten(objectMapper.convertValue(row, MAP_OBJECT));
        Map<String, Object> state = FormContextRules.withVariables(record, variables);
        var evaluator = new PublishedFormConditionEvaluator(objectMapper);
        if (button.get("contextVisibleWhen") != null && !evaluator.evaluateStructured(button.get("contextVisibleWhen"), state)) {
            return EntityActionCapabilityDTO.hidden("当前上下文未满足显示条件");
        }
        return evaluator.evaluateStructured(button.get("contextDisabledWhen"), state)
                ? EntityActionCapabilityDTO.disabled("当前上下文满足禁用条件") : available;
    }

    /**
     * FORM_BUTTON_CLICK 服务端执行前的最终鉴权。
     *
     * @param request 本次请求，后续经校验后用于校验并获取自定义按钮
     * @return 校验并获取后的自定义按钮文本，供调用方比较或展示
     */
    public String requireCustomButton(UiEventExecuteRequest request) {
        RuntimeSource source = loadSource(
                request.getConfigId(),
                request.getConfigHash(),
                request.getRuntimeContext());
        return requireCustomButton(request, source);
    }

    /**
     * 基于事件链已经解析并验真的同一份有效快照执行表单按钮最终鉴权。
     *
     * <p>调用方必须传入 {@code resolveRuntimeEventSnapshot} 的原始结果；本方法
     * 不再读取 ACTIVE 或热修复目标，避免权限按钮与随后执行的事件链来自不同制品。
     * 普通模式继续执行对象权限和 DataScope 校验；流程查看复用实例读取权限；审批模式以当前用户的真实
     * 待办和配置摘要和业务来源授权记录访问，自定义按钮权限仍独立校验。</p>
     *
     * @param request 表单按钮执行请求
     * @param verifiedSnapshot 已校验的完整有效发布快照
     * @return 已由记录上下文、标准权限和审批任务共同确认的运行模式
     */
    public String requireCustomButton(
            UiEventExecuteRequest request,
            Map<String, Object> verifiedSnapshot) {
        return requireCustomButton(
                request,
                verifiedSnapshot,
                request == null ? null : request.getReleaseId(),
                request == null ? null : request.getReleaseVersion());
    }

    /**
     * 使用事件链已经固定的基准 Release 身份鉴权按钮；热修复快照仍绑定原流程
     * 基准 Release，不能从客户端请求字段推断。
     *
     * @param request 本次请求，后续经校验后用于校验并获取自定义按钮
     * @param verifiedSnapshot 已验证快照，作为 {@code objectMapper.convertValue} 的输入影响后续处理
     * @param resolvedReleaseId 已解析发布版本ID，后续用于校验并获取自定义按钮时定位或关联目标
     * @param resolvedReleaseVersion 已解析发布版本，供本方法校验并获取自定义按钮时使用
     * @return 校验并获取后的自定义按钮文本，供调用方比较或展示
     */
    public String requireCustomButton(
            UiEventExecuteRequest request,
            Map<String, Object> verifiedSnapshot,
            String resolvedReleaseId,
            Integer resolvedReleaseVersion) {
        if (verifiedSnapshot == null
                || !(verifiedSnapshot.get("form") instanceof Map<?, ?>)) {
            throw new ForbiddenException(
                    "表单按钮缺少可信发布快照");
        }
        EntityForm form = objectMapper.convertValue(
                verifiedSnapshot.get("form"),
                EntityForm.class);
        if (form == null
                || !Objects.equals(request.getConfigId(), form.getId())) {
            throw new ForbiddenException(
                    "表单按钮发布快照与请求不一致");
        }
        return requireCustomButton(
                request,
                new RuntimeSource(
                        form,
                        readViewConfig(form.getViewConfig()),
                        snapshotNodes(verifiedSnapshot),
                        snapshotBindings(verifiedSnapshot),
                        resolvedReleaseId,
                        resolvedReleaseVersion));
    }

    /**
     * 校验并获取自定义按钮；不满足约束时阻止后续处理。
     *
     * @param request 本次请求，后续经校验后用于校验并获取自定义按钮
     * @param source 待校验并获取自定义按钮的原始输入，结果供调用方继续使用
     * @return 校验并获取后的自定义按钮文本，供调用方比较或展示
     * @throws ForbiddenException 当前用户缺少所需访问权限时抛出
     */
    private String requireCustomButton(
            UiEventExecuteRequest request,
            RuntimeSource source) {
        EntityDefinition definition =
                requireDefinition(source.form());
        requireEntityCode(request.getEntityCode(), definition);
        if (definition.getStorageMode()
                == EntityDefinition.StorageMode.SYSTEM) {
            throw new ForbiddenException(
                    "平台系统表表单不能执行自定义按钮");
        }
        String buttonKey = text(request.getTargetKey());
        Map<String, Object> button = mapList(
                configPolicy.actionBar(source.viewConfig())
                        .get("customButtons"))
                .stream()
                .filter(item -> buttonKey.equals(text(item.get("key"))))
                .findFirst()
                .orElseThrow(() -> new ForbiddenException(
                        "表单按钮不存在或未发布"));
        if (Boolean.FALSE.equals(button.get("enabled"))) {
            throw new ForbiddenException("表单按钮未启用");
        }
        if (!"event".equals(firstText(button.get("customMode"), "event"))) {
            throw new ForbiddenException("此按钮已配置其他执行方式，不能执行历史事件链");
        }
        AuthorizedRecord record = loadRow(
                definition,
                request.getRecordId(),
                request.getListKey(), requestedMode(request), request.getTaskId(),
                request.getRuntimeContext(), source);
        String mode = authorizedRequestMode(
                request, definition, record);
        EntityDataDTO row = record.row();
        if (!modes(button).contains(mode)) {
            throw new ForbiddenException(
                    "当前表单模式不能执行该按钮");
        }
        capabilityService.requireCustomAction(
                definition.getEntityCode(),
                buttonKey,
                text(button.get("perm")),
                readRule(button),
                row);
        if (hasContextConditions(button)) {
            UiRuntimeResolutionContext entry = request.getServerFormEntry();
            if ("create".equals(mode)) entry = releaseService.resolveNewRecordContext(definition.getEntityCode(), source.form().getId());
            var available = contextButtonCapability(button, mode, row, entry, EntityActionCapabilityDTO.allowed());
            if (!available.isVisible() || !available.isEnabled()) throw new ForbiddenException(available.getReason());
        }
        // 条件和 inputMapping 不能读取客户端伪造的 input.button；把同一份
        // 已鉴权发布快照按钮复制到 server-only 字段，供事件运行时重建输入。
        request.setServerPublishedButton(objectMapper.convertValue(
                button, MAP_OBJECT));
        log.info(
                "自定义表单按钮鉴权通过: formId={}, entityCode={}, buttonKey={}, mode={}, recordId={}, listKey={}",
                LogValue.safe(source.form().getId()),
                LogValue.safe(definition.getEntityCode()),
                LogValue.safe(buttonKey),
                LogValue.safe(mode),
                LogValue.safe(request.getRecordId()),
                LogValue.safe(request.getListKey()));
        return mode;
    }

    /**
     * 加载来源；查询结果供调用方展示或继续处理。
     *
     * @param formId 表单ID，后续用于加载来源时定位或关联目标
     * @param releaseId 发布版本ID，后续用于加载来源时定位或关联目标
     * @param releaseVersion 发布版本，作为 {@code releaseService.resolveRuntimeEventSnapshot} 的输入影响后续处理
     * @return 符合条件的运行时来源结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private RuntimeSource loadSource(String formId, String configHash, Map<String, Object> runtimeContext) {
        if (!StringUtils.hasText(formId)) throw new IllegalArgumentException("表单ID不能为空");
        var resolved = releaseService.resolveRuntimeEventSnapshot(formId, configHash, runtimeContext);
        Map<String, Object> snapshot = resolved.snapshot();
        EntityForm form = objectMapper.convertValue(snapshot.get("form"), EntityForm.class);
        return new RuntimeSource(form, readViewConfig(form.getViewConfig()), snapshotNodes(snapshot),
                snapshotBindings(snapshot), resolved.releaseId(), resolved.releaseVersion());
    }

    /**
     * 处理可见数量，并将结果传给后续步骤。
     *
     * @param actions 动作集合，供本方法处理可见数量时使用
     * @return 处理后的可见数量结果，供调用方继续处理
     */
    private long visibleCount(List<FormActionRuntimeDTO> actions) {
        return actions.stream()
                .filter(FormActionRuntimeDTO::isVisible)
                .count();
    }

    /**
     * 处理启用数量，并将结果传给后续步骤。
     *
     * @param actions 动作集合，供本方法处理启用数量时使用
     * @return 处理后的启用数量结果，供调用方继续处理
     */
    private long enabledCount(List<FormActionRuntimeDTO> actions) {
        return actions.stream()
                .filter(FormActionRuntimeDTO::isEnabled)
                .count();
    }

    /**
     * 校验并获取定义；不满足约束时阻止后续处理。
     *
     * @param form 表单，作为 {@code definitionMapper.selectById} 的输入影响后续处理
     * @return 校验并获取后的定义结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private EntityDefinition requireDefinition(EntityForm form) {
        EntityDefinition definition =
                definitionMapper.selectById(form.getEntityId());
        if (definition == null) {
            throw new IllegalArgumentException("表单关联实体不存在");
        }
        return definition;
    }

    /**
     * 校验并获取实体编码；不满足约束时阻止后续处理。
     *
     * @param requested 请求，供本方法校验并获取实体编码时使用
     * @param definition 定义，供本方法校验并获取实体编码时使用
     * @throws ForbiddenException 当前用户缺少所需访问权限时抛出
     */
    private void requireEntityCode(
            String requested,
            EntityDefinition definition) {
        if (StringUtils.hasText(requested)
                && !Objects.equals(
                        requested.trim().toLowerCase(Locale.ROOT),
                        definition.getEntityCode()
                                .toLowerCase(Locale.ROOT))) {
            throw new ForbiddenException(
                    "表单与实体上下文不一致");
        }
    }

    /**
     * 按运行模式加载并鉴权记录。审批任务本身授予其业务记录的办理访问权，
     * 不要求办理人另有实体列表权限或命中列表 DataScope。
     *
     * <p>审批分支读取的记录仅用于服务端联合校验；只有当前用户、确切任务、
     * 记录、流程实例和配置来源全部匹配后才返回，不能仅凭 mode/taskId 放行。
     * 流程查看以实例只读权限和实际记录/版本绑定鉴权，其余模式保持原有实体数据权限。</p>
     *
     * @param definition 定义，作为 {@code dataService.findById} 的输入影响后续处理
     * @param recordId 业务记录 ID，用于定位目标数据并关联后续变更或审计
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param mode 已归一化的表单运行模式
     * @param taskId 审批请求声明的确切任务 ID，不能用实体任务摘要替代
     * @param source 待加载行的原始输入，结果供调用方继续使用
     * @return 已鉴权记录及审批任务上下文；新增模式的记录为空
     * @throws BusinessForbiddenException 审批上下文缺失、失效或与记录不匹配
     */
    private AuthorizedRecord loadRow(
            EntityDefinition definition,
            String recordId,
            String listKey,
            String mode,
            String taskId,
            Map<String, Object> runtimeContext,
            RuntimeSource source) {
        if ("approve".equals(mode)) {
            if (!StringUtils.hasText(recordId)
                    || !StringUtils.hasText(taskId)
                    || definition.getStorageMode()
                    == EntityDefinition.StorageMode.SYSTEM) {
                throw new BusinessForbiddenException(
                        "UI_EVENT_APPROVAL_TASK_CONTEXT_MISMATCH",
                        "审批表单按钮缺少有效的记录和任务上下文");
            }
            EntityDataDTO row = dataService.findById(
                    definition.getEntityCode(), recordId);
            EntityActionCapabilityDTO approval =
                    capabilityService.evaluateApprovalAction(
                            definition.getEntityCode(), row,
                            approvalRule(), null);
            ActionableTaskContext task = requireApprovalTaskBinding(
                    taskId, runtimeContext, source, definition, row, approval);
            return new AuthorizedRecord(row, task);
        }
        if (!StringUtils.hasText(recordId)
                || definition.getStorageMode()
                == EntityDefinition.StorageMode.SYSTEM) {
            return new AuthorizedRecord(null, null);
        }
        if ("view".equals(mode)) {
            var processContext = releaseService.findProcessReadContext(
                    runtimeContext, source.form().getId());
            if (processContext.isPresent()) {
                var context = processContext.get();
                EntityDataDTO row = dataService.findById(definition.getEntityCode(), recordId);
                // 流程端口已回查实例实际绑定；记录仍需一致，不能把读取来源跨记录复用。
                if (row == null
                        || StringUtils.hasText(context.processInstanceId())
                        && !Objects.equals(context.processInstanceId(), row.getProcessInstanceId())
                        || StringUtils.hasText(context.entityCode())
                        && !Objects.equals(context.entityCode(), definition.getEntityCode())
                        || StringUtils.hasText(context.recordId())
                        && !Objects.equals(context.recordId(), row.getId())) {
                    throw new BusinessForbiddenException("PROCESS_FORM_READ_CONTEXT_MISMATCH",
                            "查看表单与流程实例的业务记录不一致");
                }
                processRecordReadAccessPort.requireReadAccess(definition.getEntityCode(), row.getId(),
                        row.getProcessInstanceId(), context.processVersionHistoryId());
                return new AuthorizedRecord(row, null);
            }
        }
        return new AuthorizedRecord(dataService.findAccessibleById(
                definition.getEntityCode(),
                recordId,
                listKey), null);
    }

    /**
     * 只对白名单内、明确不依赖聚合的规则使用主记录摘要。业务 FIELD（包括多值、
     * 实体关系字段）及扩展规则一律读取完整聚合，防止字段缺失改变规则真值或扩大操作权限。
     * 检查当前模式所有启用的按钮，包括可能被规则隐藏的按钮；停用或其他模式的
     * 规则仍按原逻辑跳过，避免依赖分析额外触发这些规则的校验。
     */
    private boolean requiresAggregate(RuntimeSource source, String mode) {
        Map<String, Object> actionBar = configPolicy.actionBar(source.viewConfig());
        Map<String, Object> overrides = mapOrEmpty(actionBar.get("builtInOverrides"));
        for (String key : BUILT_IN_MODES.keySet()) {
            if (!BUILT_IN_MODES.get(key).contains(mode)) continue;
            Map<String, Object> button = applyOverride(defaultBuiltIn(key, mode), mapOrEmpty(overrides.get(key)), mode);
            if (enabledForMode(button, mode) && ruleRequiresAggregate(readRule(button))) return true;
        }
        for (Map<String, Object> button : mapList(actionBar.get("customButtons"))) {
            if (Boolean.FALSE.equals(button.get("enabled")) || !modes(button).contains(mode)) continue;
            if (ruleRequiresAggregate(readRule(button)) || hasContextConditions(button)) return true;
        }
        return false;
    }

    private boolean ruleRequiresAggregate(EntityActionRule rule) {
        return rule != null && (nodeRequiresAggregate(rule.getVisibleWhen()) || nodeRequiresAggregate(rule.getEnabledWhen()));
    }

    private boolean nodeRequiresAggregate(EntityActionRule.RuleNode node) {
        if (node == null) return false;
        if (node.getType() == null) return true;
        return switch (node.getType().toUpperCase(Locale.ROOT)) {
            case "GROUP" -> node.getChildren() == null || node.getChildren().stream().anyMatch(this::nodeRequiresAggregate);
            case "RELATION", "PROCESS_STATE", "STATUS_CODE", "STATUS_CATEGORY", "USER_FIELD" -> false;
            // 与 EntityActionRuleEvaluator.readField 的 DTO 直接映射保持一致；新增或不明确的字段默认使用聚合。
            case "FIELD" -> !Set.of("id", "name", "code", "status", "processStatus", "process_status",
                    "processInstanceId", "processStartTime", "processEndTime", "currentTaskId", "currentTaskName",
                    "currentTaskAssignee", "submitterId", "submitterName", "deptId", "create_time", "update_time",
                    "create_by", "update_by", "deleted").contains(node.getField() == null ? "" : node.getField());
            default -> true;
        };
    }

    /**
     * 审批任务上下文仅在记录和配置来源联合校验通过后附加。
     *
     * @param row 行，保存在对象中供后续校验、查询或展示
     * @param task 任务，保存在对象中供后续校验、查询或展示
     */
    private record AuthorizedRecord(EntityDataDTO row, ActionableTaskContext task) {}

    /**
     * 处理{@code built}能力，并将结果传给后续步骤。
     *
     * @param key 键，后续用于授权校验、关联或幂等去重
     * @param definition 定义，作为 {@code evaluateOverrideRule} 的输入影响后续处理
     * @param mode 模式标识，决定后续{@code built}能力采用的处理分支
     * @param row 行，供本方法处理{@code built}能力时使用
     * @param button 按钮，供本方法处理{@code built}能力时使用
     * @return 处理后的{@code built}能力结果，供调用方继续处理
     */
    private EntityActionCapabilityDTO builtInCapability(
            String key,
            EntityDefinition definition,
            String mode,
            EntityDataDTO row,
            Map<String, Object> button,
            boolean checkPermission) {
        if ("close".equals(key) || "reset".equals(key)) {
            return evaluateOverrideRule(
                    definition.getEntityCode(),
                    button,
                    row);
        }
        if ("saveAndStart".equals(key)
                && (!workflowReady(definition)
                || (row != null && StringUtils.hasText(
                        row.getProcessInstanceId())))) {
            return EntityActionCapabilityDTO.hidden(
                    "当前数据不能发起流程");
        }
        if ("restartProcess".equals(key)) {
            if (!workflowReady(definition)) {
                return EntityActionCapabilityDTO.hidden("实体流程尚未就绪");
            }
            EntityActionCapabilityDTO restart = checkPermission
                    ? capabilityService.evaluateRestartAction(definition.getEntityCode(), row)
                    : capabilityService.evaluateRestartAction(definition.getEntityCode(), row, false);
            if (!restart.isVisible() || !restart.isEnabled()) {
                return restart;
            }
        }
        if ("submitApproval".equals(key)) {
            // 打开审批表单不会抢占候选任务；提交按钮需使用可审批身份，并继续叠加发布覆盖条件。
            return checkPermission
                    ? capabilityService.evaluateApprovalAction(definition.getEntityCode(), row, approvalRule(), readRule(button))
                    : capabilityService.evaluateApprovalConditionsForPort(definition.getEntityCode(), row, approvalRule(), readRule(button));
        }
        if (!checkPermission) {
            return capabilityService.evaluateConfiguredConditions(definition.getEntityCode(), readRule(button), row);
        }
        EntityPermissionAction action = switch (key) {
            case "save", "saveAndStart", "restartProcess" ->
                    "create".equals(mode)
                            ? EntityPermissionAction.CREATE
                            : EntityPermissionAction.UPDATE;
            default -> null;
        };
        EntityActionCapabilityDTO standard =
                capabilityService.evaluateConfiguredAction(
                        definition.getEntityCode(),
                        action == null
                                ? null
                                : action.permissionCode(
                                        definition.getEntityCode()),
                        null,
                        row);
        if (!standard.isVisible() || !standard.isEnabled()) {
            return standard;
        }
        return evaluateOverrideRule(
                definition.getEntityCode(),
                button,
                row);
    }

    /**
     * 计算自定义按钮所属表单模式的服务端能力。
     *
     * <p>custom perm/availabilityRule 是附加约束，不能替代 CREATE/UPDATE/VIEW
     * 标准权限或审批待办校验。缺少编辑、查看、审批记录上下文时按禁用处理，避免
     * 解析接口先乐观返回 enabled，随后执行接口才拒绝。</p>
     *
     * @param definition 定义，作为 {@code capabilityService.evaluateApprovalAction} 的输入影响后续处理
     * @param mode 模式标识，决定后续自定义模式能力采用的处理分支
     * @param row 行，供本方法处理自定义模式能力时使用
     * @return 处理后的自定义模式能力结果，供调用方继续处理
     */
    private EntityActionCapabilityDTO customModeCapability(
            EntityDefinition definition,
            String mode,
            EntityDataDTO row) {
        if ("create".equals(mode) && row != null) {
            return EntityActionCapabilityDTO.disabled(
                    "新增模式不能绑定已有记录");
        }
        if (!"create".equals(mode) && row == null) {
            return EntityActionCapabilityDTO.disabled(
                    "缺少可访问的记录上下文");
        }
        if ("approve".equals(mode)) {
            return capabilityService.evaluateApprovalAction(
                    definition.getEntityCode(),
                    row,
                    approvalRule(),
                    null);
        }
        EntityPermissionAction action = switch (mode) {
            case "create" -> EntityPermissionAction.CREATE;
            case "edit" -> EntityPermissionAction.UPDATE;
            case "view" -> EntityPermissionAction.VIEW;
            default -> null;
        };
        if (action == null) {
            return EntityActionCapabilityDTO.disabled(
                    "不支持的表单运行模式");
        }
        return capabilityService.evaluateConfiguredAction(
                definition.getEntityCode(),
                action.permissionCode(definition.getEntityCode()),
                null,
                row);
    }

    /**
     * 取模式能力与按钮自定义能力的最严格交集。
     *
     * @param modeCapability 模式能力，作为 {@code EntityActionCapabilityDTO.disabled} 的输入影响后续处理
     * @param configuredCapability 已配置能力，供本方法处理{@code intersect}能力集合时使用
     * @return 处理后的{@code intersect}能力集合结果，供调用方继续处理
     */
    private EntityActionCapabilityDTO intersectCapabilities(
            EntityActionCapabilityDTO modeCapability,
            EntityActionCapabilityDTO configuredCapability) {
        if (modeCapability == null || configuredCapability == null) {
            return EntityActionCapabilityDTO.disabled(
                    modeCapability == null
                            ? "表单模式能力不可用"
                            : "按钮能力不可用");
        }
        // visible 的安全优先级高于 enabled：任一来源判定隐藏时，不能被
        // 另一来源较早产生的“可见但禁用”结果覆盖。
        if (!modeCapability.isVisible()) {
            return modeCapability;
        }
        if (!configuredCapability.isVisible()) {
            return configuredCapability;
        }
        if (!modeCapability.isEnabled()) {
            return modeCapability;
        }
        return configuredCapability;
    }

    /**
     * 求值覆盖规则，并将结果传给后续步骤。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param button 按钮，作为 {@code readRule} 的输入影响后续处理
     * @param row 行，作为 {@code capabilityService.evaluateConfiguredAction} 的输入影响后续处理
     * @return 求值后的覆盖规则结果，供调用方继续处理
     */
    private EntityActionCapabilityDTO evaluateOverrideRule(
            String entityCode,
            Map<String, Object> button,
            EntityDataDTO row) {
        EntityActionRule rule = readRule(button);
        if (rule == null) {
            return EntityActionCapabilityDTO.allowed();
        }
        return capabilityService.evaluateConfiguredAction(
                entityCode,
                null,
                rule,
                row);
    }

    /**
     * 判断工作流就绪条件是否成立，供调用方选择后续分支。
     *
     * @param definition 定义，作为 {@code processCatalogPort.findItemsByIds} 的输入影响后续处理
     * @return 工作流就绪条件成立时为 true，否则为 false
     */
    private boolean workflowReady(EntityDefinition definition) {
        if (definition.getLifecycleMode()
                != EntityDefinition.LifecycleMode.WORKFLOW
                || !StringUtils.hasText(
                        definition.getProcessDefinitionId())) {
            return false;
        }
        ProcessCatalogItem process =
                processCatalogPort.findItemsByIds(
                                List.of(
                                        definition.getProcessDefinitionId()))
                        .get(definition.getProcessDefinitionId());
        return process != null
                && "PUBLISHED".equalsIgnoreCase(process.status());
    }

    /**
     * 处理审批规则，并将结果传给后续步骤。
     *
     * @return 处理后的审批规则结果，供调用方继续处理
     */
    private EntityActionRule approvalRule() {
        EntityActionRule rule = new EntityActionRule();
        EntityActionRule.RuleNode relation =
                new EntityActionRule.RuleNode();
        relation.setType("RELATION");
        relation.setRelation("CURRENT_USER_IS_ASSIGNEE");
        EntityActionRule.RuleNode process =
                new EntityActionRule.RuleNode();
        process.setType("PROCESS_STATE");
        process.setOperator("EQ");
        process.setValue("RUNNING");
        EntityActionRule.RuleNode root =
                new EntityActionRule.RuleNode();
        root.setType("GROUP");
        root.setLogic("AND");
        root.setChildren(List.of(relation, process));
        rule.setVisibleWhen(root);
        return rule;
    }

    /**
     * 整理默认{@code built}数据，供调用方遍历或继续处理。
     *
     * @param key 键，后续用于授权校验、关联或幂等去重
     * @param mode 模式标识，决定后续默认{@code built}采用的处理分支
     * @return 默认{@code built}键值结果，供调用方继续处理
     */
    private Map<String, Object> defaultBuiltIn(
            String key,
            String mode) {
        Map<String, Object> button = new LinkedHashMap<>();
        button.put("key", key);
        button.put("type", "built-in");
        button.put("label", switch (key) {
            case "close" ->
                    Set.of("create", "edit").contains(mode)
                            ? "取消" : "关闭";
            case "reset" -> "重置";
            case "save" ->
                    "create".equals(mode)
                            ? "保存" : "保存修改";
            case "saveAndStart" -> "保存并发起流程";
            case "restartProcess" -> "保存并重新发起";
            case "submitApproval" -> "提交审批";
            default -> key;
        });
        button.put("icon", switch (key) {
            case "reset" -> "RefreshLeft";
            case "save", "saveAndStart", "restartProcess" -> "Check";
            case "submitApproval" -> "Select";
            default -> "";
        });
        button.put("buttonType",
                Set.of("save", "saveAndStart", "restartProcess", "submitApproval")
                        .contains(key)
                        ? "primary" : "default");
        button.put("sort", switch (key) {
            case "close" -> 10;
            case "reset" -> 20;
            case "save" -> 30;
            default -> 40;
        });
        button.put("enabled", !"restartProcess".equals(key));
        button.put("enabledModes",
                new ArrayList<>(BUILT_IN_MODES.get(key)));
        button.put("placement", "FOOTER");
        button.put("validateBeforeExecute",
                Set.of("save", "saveAndStart", "restartProcess", "submitApproval")
                        .contains(key));
        return button;
    }

    /**
     * 应用覆盖，并将结果传给后续步骤。
     *
     * @param base 基础，供本方法应用覆盖时使用
     * @param override 覆盖，作为 {@code result.put} 的输入影响后续处理
     * @param mode 模式标识，决定后续覆盖采用的处理分支
     * @return 覆盖键值结果，供调用方继续处理
     */
    private Map<String, Object> applyOverride(
            Map<String, Object> base,
            Map<String, Object> override,
            String mode) {
        Map<String, Object> result = new LinkedHashMap<>(base);
        for (String key : List.of(
                "enabled", "icon", "buttonType", "sort",
                "enabledModes", "availabilityRule")) {
            if (override.containsKey(key)) {
                result.put(key, override.get(key));
            }
        }
        Map<String, Object> labels =
                mapOrEmpty(override.get("labelByMode"));
        if (labels.containsKey(mode)
                && StringUtils.hasText(text(labels.get(mode)))) {
            result.put("label", text(labels.get(mode)));
        }
        return result;
    }

    /**
     * 判断启用模式条件是否成立，供调用方选择后续分支。
     *
     * @param button 按钮，作为 {@code Boolean.FALSE.equals} 的输入影响后续处理
     * @param mode 模式标识，决定后续启用模式采用的处理分支
     * @return 启用模式条件成立时为 true，否则为 false
     */
    private boolean enabledForMode(
            Map<String, Object> button,
            String mode) {
        return ("restartProcess".equals(button.get("key"))
                ? Boolean.TRUE.equals(button.get("enabled"))
                : !Boolean.FALSE.equals(button.get("enabled")))
                && modes(button).contains(mode);
    }

    /**
     * 规范化自定义；输出作为后续校验或处理的输入。
     *
     * @param source 待规范化自定义的原始输入，结果供调用方继续使用
     * @return 自定义键值结果，供调用方继续处理
     */
    private Map<String, Object> normalizeCustom(
            Map<String, Object> source) {
        Map<String, Object> result = new LinkedHashMap<>(source);
        result.put("type", "custom");
        result.putIfAbsent("buttonType", "default");
        result.putIfAbsent("buttonAppearance", "DEFAULT");
        result.putIfAbsent("sort", 50);
        result.putIfAbsent("placement", "FOOTER");
        result.putIfAbsent("validateBeforeExecute", false);
        return result;
    }

    /**
     * 转换为运行时；输出作为后续校验或处理的输入。
     *
     * @param formId 表单ID，后续用于转换为运行时时定位或关联目标
     * @param button 按钮，作为 {@code text} 的输入影响后续处理
     * @param capability 能力，作为 {@code dto.setVisible} 的输入影响后续处理
     * @param custom 自定义，作为 {@code dto.setRuntimeKey} 的输入影响后续处理
     * @return 转换为后的运行时结果，供调用方继续处理
     */
    private FormActionRuntimeDTO toRuntime(
            String formId,
            Map<String, Object> button,
            EntityActionCapabilityDTO capability,
            boolean custom) {
        FormActionRuntimeDTO dto = new FormActionRuntimeDTO();
        String key = text(button.get("key"));
        dto.setOwnerFormId(formId);
        dto.setRuntimeKey(custom ? formId + ":" + key : key);
        dto.setKey(key);
        dto.setType(custom ? "custom" : "built-in");
        if (custom) {
            dto.setCustomMode(firstText(button.get("customMode"), "event"));
            dto.setExecution(mapOrNull(button.get("execution")));
        }
        dto.setLabel(text(button.get("label")));
        dto.setIcon(text(button.get("icon")));
        dto.setButtonType(firstText(
                button.get("buttonType"), "default"));
        dto.setButtonAppearance(runtimeButtonAppearance(button, custom));
        dto.setSort(number(button.get("sort"), 0));
        dto.setPlacement(firstText(
                button.get("placement"), "FOOTER")
                .toUpperCase(Locale.ROOT));
        dto.setSlotKey(text(button.get("slotKey")));
        dto.setVisible(capability.isVisible());
        dto.setEnabled(capability.isEnabled());
        dto.setReason(capability.getReason());
        dto.setConfirm(mapOrNull(button.get("confirm")));
        dto.setValidateBeforeExecute(
                Boolean.TRUE.equals(
                        button.get("validateBeforeExecute")));
        return dto;
    }

    /**
     * 只向自定义按钮暴露外观配置，并为旧发布快照或异常值提供安全默认值。
     *
     * @param button 按钮，作为 {@code firstText} 的输入影响后续处理
     * @param custom 自定义，供本方法处理运行时按钮{@code appearance}时使用
     * @return 处理后的运行时按钮{@code appearance}文本，供调用方比较或展示
     */
    private String runtimeButtonAppearance(
            Map<String, Object> button,
            boolean custom) {
        if (!custom) {
            return "DEFAULT";
        }
        String normalized = firstText(
                button.get("buttonAppearance"), "DEFAULT")
                .toUpperCase(Locale.ROOT);
        if (!Set.of("DEFAULT", "PLAIN", "ROUND", "CIRCLE")
                .contains(normalized)) {
            return "DEFAULT";
        }
        // 历史快照可能在该字段受校验前写入过不完整配置，
        // 运行态不能输出不可渲染的圆按钮。
        return "CIRCLE".equals(normalized)
                && !EntityFormActionConfigPolicy.isSupportedButtonIcon(
                        button.get("icon"))
                ? "DEFAULT"
                : normalized;
    }

    /**
     * 将客户端模式声明约束到服务端可验证的记录和标准动作权限。
     *
     * <p>新增态严格由 recordId 缺失推导；编辑/查看必须具备对应标准权限；审批
     * 还必须命中当前用户真实可办理任务。这样 modes 只负责展示适用性，不能单独
     * 成为提权依据。</p>
     *
     * @param request 本次请求，后续经校验后用于处理已授权请求模式
     * @param definition 定义，作为 {@code capabilityService.requireStandardPermission} 的输入影响后续处理
     * @param record 记录，供本方法处理已授权请求模式时使用
     * @return 处理后的已授权请求模式文本，供调用方比较或展示
     */
    private String authorizedRequestMode(
            UiEventExecuteRequest request,
            EntityDefinition definition,
            AuthorizedRecord record) {
        String mode = requestedMode(request);
        boolean create = !StringUtils.hasText(request.getRecordId());
        if (create != "create".equals(mode)) {
            throw new ForbiddenException(
                    "表单运行模式与记录上下文不一致");
        }
        switch (mode) {
            case "create" -> capabilityService.requireStandardPermission(
                    definition.getEntityCode(),
                    EntityPermissionAction.CREATE);
            case "edit" -> capabilityService.requireStandardPermission(
                    definition.getEntityCode(),
                    EntityPermissionAction.UPDATE);
            case "view" -> capabilityService.requireStandardPermission(
                    definition.getEntityCode(),
                    EntityPermissionAction.VIEW);
            case "approve" -> {
                ActionableTaskContext task = record.task();
                // 只有服务端已联合校验的任务/实例身份可以继续传入事件链。
                request.setServerTaskId(task.taskId());
                request.setServerProcessInstanceId(
                        task.processInstanceId());
            }
            default -> throw new ForbiddenException(
                    "不支持的表单运行模式");
        }
        return mode;
    }

    /**
     * 将审批模式绑定到当前用户真实待办、业务记录和流程发布版。
     *
     * <p>taskId 是公开请求坐标，只有通过能力判断并经流程端口精确联合回查后
     * 才可信；会签时不能要求它等于能力摘要中的另一待办。运行来源必须由服务端重新核实任务、记录及节点表单绑定。</p>
     *
     * @param requestedTaskId 请求任务ID，后续用于校验并获取审批任务绑定时定位或关联目标
     * @param source 待校验并获取审批任务绑定的原始输入，结果供调用方继续使用
     * @param definition 定义，供本方法校验并获取审批任务绑定时使用
     * @param row 行，作为 {@code findActionableApprovalTaskContext} 的输入影响后续处理
     * @param approval 审批，供本方法校验并获取审批任务绑定时使用
     * @return 校验并获取后的审批任务绑定结果，供调用方继续处理
     */
    private ActionableTaskContext requireApprovalTaskBinding(
            String requestedTaskId,
            Map<String, Object> runtimeContext,
            RuntimeSource source,
            EntityDefinition definition,
            EntityDataDTO row,
            EntityActionCapabilityDTO approval) {
        if (row == null
                || !StringUtils.hasText(requestedTaskId)
                || approval == null
                || !approval.isVisible()
                || !approval.isEnabled()) {
            throw new BusinessForbiddenException(
                    "UI_EVENT_APPROVAL_TASK_CONTEXT_MISMATCH",
                    "审批表单按钮与当前可办理任务不一致");
        }
        ActionableTaskContext task = capabilityService
                .findActionableApprovalTaskContext(
                        row, requestedTaskId)
                .orElseThrow(() -> new BusinessForbiddenException(
                        "UI_EVENT_APPROVAL_TASK_CONTEXT_MISMATCH",
                        "审批表单按钮与当前可办理任务不一致"));
        if (!Objects.equals(requestedTaskId, task.taskId())
                || !Objects.equals(row.getId(), task.entityDataId())
                || !Objects.equals(
                        row.getProcessInstanceId(),
                        task.processInstanceId())
                || !Objects.equals(
                        definition.getEntityCode(),
                        task.entityCode())) {
            throw new BusinessForbiddenException(
                    "UI_EVENT_APPROVAL_TASK_CONTEXT_MISMATCH",
                    "审批表单按钮与当前业务记录不一致");
        }
        // 真实待办已完成用户/记录联合校验；再核实该表单确为当前节点允许的表单。
        Map<String, Object> context = new LinkedHashMap<>(runtimeContext == null ? Map.of() : runtimeContext);
        context.put("taskId", task.taskId());
        context.put("processInstanceId", task.processInstanceId());
        releaseService.authorizeRuntimeContext(source.form().getId(), context);
        return task;
    }

    /**
     * 统一解析模式声明，防止记录鉴权与按钮执行使用相互冲突的模式。
     *
     * @param request 本次请求，后续经校验后用于处理请求模式
     * @return 处理后的请求模式文本，供调用方比较或展示
     */
    private String requestedMode(UiEventExecuteRequest request) {
        Object contextMode = request.getContext() == null
                ? null : request.getContext().get("mode");
        Object inputMode = request.getInput() == null
                ? null : request.getInput().get("mode");
        if (contextMode != null && inputMode != null
                && !Objects.equals(
                        normalizeMode(text(contextMode)),
                        normalizeMode(text(inputMode)))) {
            throw new ForbiddenException("表单运行模式声明不一致");
        }
        return requireMode(text(
                contextMode != null ? contextMode : inputMode));
    }

    /**
     * 规范化模式；输出作为后续校验或处理的输入。
     *
     * @param mode 模式标识，决定后续模式采用的处理分支
     * @return 规范化后的模式文本，供调用方比较或展示
     */
    private String normalizeMode(String mode) {
        return StringUtils.hasText(mode)
                ? mode.trim().toLowerCase(Locale.ROOT) : "";
    }

    /**
     * 校验并获取模式；不满足约束时阻止后续处理。
     *
     * @param mode 模式标识，决定后续模式采用的处理分支
     * @return 校验并获取后的模式文本，供调用方比较或展示
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private String requireMode(String mode) {
        String normalized = text(mode)
                .toLowerCase(Locale.ROOT);
        if (!EntityFormActionConfigPolicy.MODES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "不支持的表单运行模式: " + mode);
        }
        return normalized;
    }

    /**
     * 读取规则；查询结果供调用方展示或继续处理。
     *
     * @param button 按钮，供本方法读取规则时使用
     * @return 读取后的规则结果，供调用方继续处理
     */
    private EntityActionRule readRule(
            Map<String, Object> button) {
        Object raw = button.get("availabilityRule");
        if (raw == null) {
            return null;
        }
        // 运行时仍对发布制品做失败关闭校验，避免绕过写入入口的旧版或畸形规则。
        configPolicy.validateAvailabilityRule(raw);
        return objectMapper.convertValue(
                EntityActionRuleStructurePolicy.normalizeAndValidate(raw),
                EntityActionRule.class);
    }

    /**
     * 整理模式集合数据，供调用方遍历或继续处理。
     *
     * @param button 按钮，作为 {@code text} 的输入影响后续处理
     * @return 实体表单动作集合，供调用方遍历或展示
     */
    private Set<String> modes(Map<String, Object> button) {
        Object raw = button.containsKey("modes")
                ? button.get("modes")
                : button.get("enabledModes");
        if (!(raw instanceof List<?> values)) {
            String key = text(button.get("key"));
            Set<String> builtInModes = BUILT_IN_MODES.get(key);
            if (builtInModes != null) {
                return builtInModes;
            }
            // 历史自定义按钮可能早于 modes 字段；与前端兼容规则一致，
            // 缺失时仅开放 edit，不能扩大到 create/view/approve。
            return Set.of("edit");
        }
        Set<String> result = new LinkedHashSet<>();
        values.forEach(value -> result.add(
                text(value).toLowerCase(Locale.ROOT)));
        return result;
    }

    /**
     * 读取视图配置；查询结果供调用方展示或继续处理。
     *
     * @param document 文档，供本方法读取视图配置时使用
     * @return 视图配置键值结果，供调用方继续处理
     */
    private Map<String, Object> readViewConfig(String document) {
        return StringUtils.hasText(document)
                ? codec.readObject(document, "表单视图配置")
                : Map.of();
    }

    /**
     * 整理快照节点集合数据，供调用方遍历或继续处理。
     *
     * @param snapshot 快照，作为 {@code objectMapper.convertValue} 的输入影响后续处理
     * @return 实体表单节点集合，供调用方遍历或展示
     */
    private List<EntityFormNode> snapshotNodes(
            Map<String, Object> snapshot) {
        return objectMapper.convertValue(
                snapshot.getOrDefault("nodes", List.of()),
                new TypeReference<List<EntityFormNode>>() {});
    }

    /**
     * 整理快照绑定集合数据，供调用方遍历或继续处理。
     *
     * @param snapshot 快照，作为 {@code objectMapper.convertValue} 的输入影响后续处理
     * @return 实体表单动作集合，供调用方遍历或展示
     */
    private List<Map<String, Object>> snapshotBindings(
            Map<String, Object> snapshot) {
        return objectMapper.convertValue(
                snapshot.getOrDefault("eventBindings", List.of()),
                MAP_LIST);
    }

    /**
     * 整理映射或空数据，供调用方遍历或继续处理。
     *
     * @param value 待处理映射或空的原始输入，结果供调用方继续使用
     * @return 映射或空键值结果，供调用方继续处理
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> mapOrEmpty(Object value) {
        if (!(value instanceof Map<?, ?> source)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, item) ->
                result.put(String.valueOf(key), item));
        return result;
    }

    /**
     * 整理映射或空值数据，供调用方遍历或继续处理。
     *
     * @param value 待处理映射或空值的原始输入，结果供调用方继续使用
     * @return 映射或空值键值结果，供调用方继续处理
     */
    private Map<String, Object> mapOrNull(Object value) {
        Map<String, Object> result = mapOrEmpty(value);
        return result.isEmpty() ? null : result;
    }

    /**
     * 整理映射列表数据，供调用方遍历或继续处理。
     *
     * @param value 待处理映射列表的原始输入，结果供调用方继续使用
     * @return 实体表单动作集合，供调用方遍历或展示
     */
    private List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof List<?> source)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : source) {
            result.add(mapOrEmpty(item));
        }
        return result;
    }

    /**
     * 处理数值，并将结果传给后续步骤。
     *
     * @param value 待处理数值的原始输入，结果供调用方继续使用
     * @param fallback 兜底，主值不可用时供后续处理兜底
     * @return 处理后的数值结果，供调用方继续处理
     */
    private int number(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null
                    ? fallback
                    : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    /**
     * 按候选顺序取首个非空文本，供后续匹配或展示使用。
     *
     * @param value 待处理首个文本的原始输入，结果供调用方继续使用
     * @param fallback 兜底，主值不可用时供后续处理兜底
     * @return 处理后的首个文本文本，供调用方比较或展示
     */
    private String firstText(Object value, String fallback) {
        String result = text(value);
        return StringUtils.hasText(result) ? result : fallback;
    }

    /**
     * 将输入转换为文本，供后续校验、映射或展示使用。
     *
     * @param value 待处理文本的原始输入，结果供调用方继续使用
     * @return 处理后的文本文本，供调用方比较或展示
     */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /**
     * 封装运行时来源的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param form 表单，保存在对象中供后续校验、查询或展示
     * @param viewConfig 视图配置内容，决定后续运行时来源的处理规则
     * @param nodes 节点集合，保存在对象中供后续校验、查询或展示
     * @param bindings 绑定集合，保存在对象中供后续校验、查询或展示
     * @param releaseId 发布版本 ID，后续用于解析固定配置
     * @param releaseVersion 发布版本号，后续用于校验快照一致性
     */
    private record RuntimeSource(
            EntityForm form,
            Map<String, Object> viewConfig,
            List<EntityFormNode> nodes,
            List<Map<String, Object>> bindings,
            String releaseId,
            Integer releaseVersion) {
    }
}
