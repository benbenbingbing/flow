package com.workflow.entity.data.application;

import com.workflow.entity.form.application.context.FormSubmissionExecutionContext;
import com.workflow.entity.form.application.context.EntityFormRuntimeContext;
import com.workflow.entity.form.application.EntityFormActionService;
import com.workflow.entity.form.application.FormSubmissionTraceService;
import com.workflow.entity.form.application.PublishedFormSubmissionService;
import com.workflow.entity.form.api.request.FormActionResolveRequest;
import com.workflow.entity.ui.api.request.UiEventExecuteRequest;
import com.workflow.entity.ui.api.response.UiEventExecutionResult;
import com.workflow.entity.ui.application.UiEventRuntimeService;
import com.workflow.entity.ui.application.UiViewCompositionActionService;
import com.workflow.entity.excel.runtime.ExcelAtomicExecutionContext;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.entity.data.application.mapping.EntityRecordRevision;
import com.workflow.port.entity.EntityRecordPort.RecordCapability;
import com.workflow.port.entity.model.EntityRecordData;
import com.workflow.admin.authorization.application.PermissionUtil;
import com.workflow.core.error.ForbiddenException;
import com.workflow.core.error.BusinessConflictException;
import com.workflow.admin.security.context.UserContext;
import com.workflow.port.platform.model.audit.AuditAction;
import com.workflow.port.platform.model.audit.AuditModule;
import com.workflow.port.platform.model.audit.AuditRiskLevel;
import com.workflow.port.platform.audit.annotation.SystemAudit;
import com.workflow.port.entity.model.mutation.EntityMutationBatchCommand;
import com.workflow.port.entity.model.mutation.EntityMutationCommand;
import com.workflow.port.entity.model.mutation.EntityMutationContext;
import com.workflow.port.entity.model.mutation.EntityMutationOperationType;
import com.workflow.port.entity.TrustedEntityRecordMutationPort;
import com.workflow.port.entity.model.mutation.EntityMutationResult;
import com.workflow.port.entity.model.mutation.EntityMutationSourceType;
import com.workflow.contracts.entity.ui.model.UiDataSourceUsages;
import com.workflow.entity.data.api.response.EntityDataDTO;
import com.workflow.entity.data.application.mapping.EntityRecordProjection;
import com.workflow.entity.list.application.EntityListPublishedRuntimeService;
import com.workflow.entity.list.application.EntityListRuntimeContext;
import com.workflow.entity.list.infrastructure.persistence.record.EntityListConfig;
import com.workflow.entity.form.infrastructure.persistence.record.EntityForm;
import com.workflow.entity.form.uniqueness.application.FormUniqueMutationContext;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityDefinition;
import com.workflow.entity.permission.application.EntityActionCapabilityService;
import com.workflow.entity.permission.application.EntityListActionConfigService;
import com.workflow.entity.permission.application.EntityListScopeAuditService;
import com.workflow.entity.permission.application.EntityPermissionAction;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.form.infrastructure.persistence.mapper.EntityFormMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 实体数据功能权限、数据范围与按钮规则统一执行入口。
 */
@Service
@RequiredArgsConstructor
public class EntityDataActionService {
    @org.springframework.beans.factory.annotation.Autowired
    private com.workflow.entity.history.EntityHistoryWriteGuard historyWriteGuard;
    private final com.workflow.entity.ui.application.UiConfigReleaseService formPublishService;

    private static final Set<String> UPDATE_CONTEXT_FIELDS = Set.of(
            "entityCode",
            "entityName",
            "listKey",
            "formId",
            "id",
            "startProcess",
            "restartProcess",
            "previousProcessInstanceId",
            "processVariables",
            "extData",
            "actionCapabilities",
            "listConfigHash",
            "formConfigHash",
            "runtimeContext",
            "compositionContext");
    private static final Set<String> LIST_RUNTIME_CONTEXT_FIELDS = Set.of(
            "listConfigHash",
            "formConfigHash",
            "runtimeContext");

    private final EntityDataDynamicService dynamicService;
    private final TrustedEntityRecordMutationPort mutationPort;
    private final EntityListActionConfigService actionConfigService;
    private final EntityListPublishedRuntimeService publishedListRuntimeService;
    private final EntityActionCapabilityService capabilityService;
    private final EntityListScopeAuditService scopeAuditService;
    private final EntityFormActionService formActionService;
    private final PublishedFormSubmissionService formSubmissionService;
    private final FormSubmissionTraceService formSubmissionTraceService;
    private final UiEventRuntimeService eventRuntimeService;
    private final SystemEntityReadService systemEntityReadService;
    private final EntityDefinitionMapper definitionMapper;
    private final EntityFormMapper formMapper;
    private final ObjectMapper objectMapper;
    private final UiViewCompositionActionService viewCompositionActionService;

    /**
     * 查询实体数据详情，前置校验列表查看按钮权限。
     *
     * @param entityCode 实体编码
     * @param id         数据ID
     * @param listKey    列表编码
     * @return 可访问的实体数据 DTO
     * @throws ForbiddenException 数据不可访问或缺少查看权限时抛出
     */
    @Transactional(readOnly = true)
    public EntityDataDTO getDetail(String entityCode, String id, String listKey) {
        return getDetail(entityCode, id, listKey, null, null);
    }

    /**
     * 只读取实体详情，不执行可能调用外部接口的 UI 事件链。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityDataDTO getDetailReadOnly(
            String entityCode,
            String id,
            String listKey) {
        return getDetailReadOnly(entityCode, id, listKey, null);
    }

    /**
     * 读取详情读取仅；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param runtimeContext 执行上下文，向后续详情读取仅步骤传递身份、配置或状态
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityDataDTO getDetailReadOnly(
            String entityCode,
            String id,
            String listKey,
            EntityListRuntimeContext runtimeContext) {
        return getDetailReadOnlyWithList(entityCode, id, listKey, runtimeContext).record();
    }

    /** 返回已授权的详情及实际使用的列表键，供 Embed 后续请求复用同一数据权限范围。 */
    @Transactional(readOnly = true)
    public ReadOnlyDetail getDetailReadOnlyWithList(
            String entityCode, String id, String listKey, EntityListRuntimeContext runtimeContext) {
        EntityListConfig config = resolveListConfig(
                entityCode,
                listKey,
                runtimeContext);
        capabilityService.requireStandardPermission(
                entityCode,
                EntityPermissionAction.VIEW);
        return new ReadOnlyDetail(findAuthorizedDetail(entityCode, id, config),
                config == null ? null : config.getListKey());
    }

    /**
     * 探测当前用户能否读取记录。未命中和权限拒绝使用空结果，调用方可继续检查其他入口。
     * 仍按原生列表范围、查看权限和行操作规则校验，数据库故障交给外层事务处理。
     */
    @Transactional(readOnly = true)
    public Optional<ReadOnlyDetail> findDetailReadOnly(
            String entityCode, String id, String listKey, EntityListRuntimeContext runtimeContext) {
        EntityListConfig config = resolveListConfig(entityCode, listKey, runtimeContext);
        String resolvedListKey = config == null ? null : config.getListKey();
        try {
            capabilityService.requireStandardPermission(entityCode, EntityPermissionAction.VIEW);
            EntityDataDTO row = dynamicService.findDetailCandidate(entityCode, id, resolvedListKey);
            if (row == null) {
                auditDetailDenied(entityCode, id, resolvedListKey, "数据不存在或无权访问");
                return Optional.empty();
            }
            capabilityService.requireRowActionForConfig(entityCode, config, "view", row);
            return Optional.of(new ReadOnlyDetail(row, resolvedListKey));
        } catch (ForbiddenException denied) {
            return Optional.empty();
        }
    }

    public record ReadOnlyDetail(EntityDataDTO record, String listKey) {}

    /** 从列表详情派生的只读请求沿用发布配置和行操作授权，不重复触发 DETAIL_LOAD。 */
    @Transactional(readOnly = true)
    public EntityDataDTO getDetailReadOnlyFromList(String entityCode, String id, String listKey,
            EntityListRuntimeContext runtimeContext) {
        EntityListConfig config = resolveListConfig(entityCode, listKey, runtimeContext);
        if (config == null || !StringUtils.hasText(listKey)) {
            throw new ForbiddenException("列表详情缺少有效的来源列表");
        }
        if (StringUtils.hasText(config.getAccessPermissionCode())) {
            requireConfiguredListPermission(config);
        } else {
            capabilityService.requireStandardPermission(entityCode, EntityPermissionAction.LIST);
        }
        capabilityService.requireStandardPermission(entityCode, EntityPermissionAction.VIEW);
        return findAuthorizedDetail(entityCode, id, config);
    }

    /**
     * 查询详情并允许指定表单覆盖 DETAIL_LOAD 事件。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param formId 表单ID，后续用于读取详情时定位或关联目标
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityDataDTO getDetail(
            String entityCode,
            String id,
            String listKey,
            String formId) {
        return getDetail(
                entityCode,
                id,
                listKey,
                formId,
                null);
    }

    /**
     * 读取详情；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param formId 表单ID，后续用于读取详情时定位或关联目标
     * @param runtimeContext 执行上下文，向后续详情步骤传递身份、配置或状态
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityDataDTO getDetail(
            String entityCode,
            String id,
            String listKey,
            String formId,
            EntityListRuntimeContext runtimeContext) {
        return getDetail(
                entityCode,
                id,
                listKey,
                formId,
                runtimeContext,
                null);
    }

    /**
     * 读取详情；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param formId 表单ID，后续用于读取详情时定位或关联目标
     * @param runtimeContext 执行上下文，向后续详情步骤传递身份、配置或状态
     * @param formReleaseContext 执行上下文，向后续详情步骤传递身份、配置或状态
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityDataDTO getDetail(
            String entityCode,
            String id,
            String listKey,
            String formId,
            EntityListRuntimeContext runtimeContext,
            EntityFormRuntimeContext formReleaseContext) {
        EntityDefinition definition = requireEntity(entityCode);
        EntityListConfig config = resolveListConfig(
                entityCode,
                listKey,
                runtimeContext);
        if (definition.getStorageMode()
                == EntityDefinition.StorageMode.SYSTEM) {
            systemEntityReadService.requirePermissions(entityCode);
            requireConfiguredListPermission(config);
            return systemEntityReadService.findById(
                    entityCode, id);
        }
        capabilityService.requireStandardPermission(
                entityCode,
                EntityPermissionAction.VIEW);
        EventOrigin origin = eventOrigin(
                entityCode,
                config,
                formId,
                formReleaseContext);
        if (origin == null) {
            return findAuthorizedDetail(entityCode, id, config);
        }
        UiEventExecuteRequest event = event(
                UiDataSourceUsages.DETAIL_LOAD,
                origin,
                entityCode,
                listKey,
                id,
                Map.of("recordId", id));
        Object value = eventRuntimeService.execute(
                event,
                ignored -> {
                    EntityDataDTO row =
                            findAccessible(entityCode, id, config);
                    capabilityService.requireRowActionForConfig(
                            entityCode, config, "view", row);
                    return row;
                }).getData();
        return entityData(value, entityCode, id);
    }

    /**
     * 查询已授权详情；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param config 配置内容，决定后续已授权详情的处理规则
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    private EntityDataDTO findAuthorizedDetail(
            String entityCode,
            String id,
            EntityListConfig config) {
        EntityDataDTO row = findAccessible(entityCode, id, config);
        capabilityService.requireRowActionForConfig(
                entityCode, config, "view", row);
        return row;
    }

    /**
     * 按流程实例ID查询可访问的实体数据详情。
     *
     * @param entityCode         实体编码
     * @param processInstanceId 流程实例ID
     * @param listKey           列表编码
     * @return 实体数据 DTO
     */
    @Transactional(readOnly = true)
    public EntityDataDTO getDetailByProcessInstance(
            String entityCode,
            String processInstanceId,
            String listKey) {
        return getDetailByProcessInstance(
                entityCode,
                processInstanceId,
                listKey,
                null);
    }

    /**
     * 按流程实例查询实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param processInstanceId 流程实例 ID，用于定位流程及其关联任务或业务记录
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param runtimeContext 执行上下文，向后续详情流程实例步骤传递身份、配置或状态
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityDataDTO getDetailByProcessInstance(
            String entityCode,
            String processInstanceId,
            String listKey,
            EntityListRuntimeContext runtimeContext) {
        requireDynamicRuntime(entityCode);
        EntityListConfig config = resolveListConfig(
                entityCode,
                listKey,
                runtimeContext);
        return dynamicService.findAccessibleByProcessInstanceId(
                entityCode,
                processInstanceId,
                config == null ? null : config.getListKey());
    }

    /**
     * 新增实体数据，前置校验新增按钮权限并应用表单默认值。
     *
     * @param dto 实体数据 DTO，须携带实体编码
     * @return 保存后的实体数据 DTO
     * @throws IllegalArgumentException 实体编码为空时抛出
     * @throws ForbiddenException        缺少新增权限时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.ENTITY,
            action = AuditAction.CREATE,
            operation = "新增实体数据",
            risk = AuditRiskLevel.MEDIUM,
            targetType = "ENTITY_RECORD",
            captureResult = true)
    public EntityDataDTO create(EntityDataDTO dto) {
        return create(dto, null);
    }

    /**
     * 创建实体数据动作；结果供后续流程传递或持久化。
     *
     * @param dto DTO，作为 {@code requireDynamicRuntime} 的输入影响后续处理
     * @param runtimeContext 执行上下文，向后续实体数据动作步骤传递身份、配置或状态
     * @return 创建后的实体数据动作结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.ENTITY,
            action = AuditAction.CREATE,
            operation = "新增实体数据",
            risk = AuditRiskLevel.MEDIUM,
            targetType = "ENTITY_RECORD",
            captureResult = true)
    public EntityDataDTO create(
            EntityDataDTO dto,
            EntityListRuntimeContext runtimeContext) {
        return createInternal(dto, runtimeContext, null, null);
    }

    /** Java 入口已登记本次请求的回执；以服务端追踪键运行同一已发布表单和列表规则。 */
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public EntityDataDTO createFromPort(EntityDataDTO dto, String traceKey) {
        return createInternal(dto, null, null, traceKey);
    }

    /**
     * Excel 导入的一行新增。调用方须先验明真实导入入口并持有原子或分批导入的当前批次事务；
     * 这里复用标准提交、事件、唯一性与变更管道，仅将普通列表新增按钮替换为导入权限。
     * rowTraceKey 由任务 ID 和文件坐标派生，不能复用 HTTP 请求追踪键。
     */
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public EntityDataDTO createExcelRow(EntityDataDTO dto, String rowTraceKey) {
        if (dto == null || !StringUtils.hasText(dto.getEntityCode())
                || !StringUtils.hasText(rowTraceKey) || !rowTraceKey.startsWith("excel_")) {
            throw new IllegalArgumentException("Excel新增缺少实体或行级上下文");
        }
        // 导入方案固定写入表单，不能回退到实体默认表单，也不能被改为更新或发起流程。
        if (!StringUtils.hasText(dto.getFormId()) || !StringUtils.hasText(dto.getFormConfigHash())
                ) {
            throw new IllegalArgumentException("Excel新增缺少已发布写入表单上下文");
        }
        if (StringUtils.hasText(dto.getId()) || Boolean.TRUE.equals(dto.getStartProcess())) {
            throw new IllegalArgumentException("Excel导入仅允许新增且不能发起流程");
        }
        requireExcelDataIdentity(dto.getData(), dto.getEntityCode());
        capabilityService.requireStandardPermission(dto.getEntityCode(), EntityPermissionAction.IMPORT);
        capabilityService.requireStandardPermission(dto.getEntityCode(), EntityPermissionAction.CREATE);
        dto.setStartProcess(false);
        dto.setListKey(null);
        dto.setCompositionContext(null);
        try (var ignored = ExcelAtomicExecutionContext.open()) {
            return createInternal(dto, null, new FormSubmissionExecutionContext(rowTraceKey,
                    "EXCEL_CREATE", Map.of("entityCode", dto.getEntityCode(), "mode", "create")), null);
        }
    }

    private EntityDataDTO createInternal(EntityDataDTO dto, EntityListRuntimeContext runtimeContext,
            FormSubmissionExecutionContext excelContext, String portTraceKey) {
        if (dto == null || !StringUtils.hasText(dto.getEntityCode())) {
            throw new IllegalArgumentException("实体编码不能为空");
        }
        requireDynamicRuntime(dto.getEntityCode());
        boolean compositionSubmission = (dto.getCompositionContext() != null);
        EntityListConfig config = (compositionSubmission || excelContext != null)
                ? null
                : resolveListConfig(
                        dto.getEntityCode(),
                        dto.getListKey(),
                        runtimeContext);
        if (compositionSubmission) {
            // 关联上下文只授权本次目标表单提交；参数预填和用户填写的字段值
            // 由后续标准表单规则统一校验，不能在这里按来源记录重新覆盖。
            viewCompositionActionService.authorizeFormSubmission(
                    dto.getCompositionContext(),
                    "CREATE",
                    dto.getEntityCode(),
                    null,
                    dto.getFormId(),
                    dto.getFormConfigHash());
            dto.setListKey(null);
        }
        boolean portCall = portTraceKey != null;
        if (portCall) {
            requireMutationForPort(dto.getEntityCode(), config, "create", null);
        } else if (excelContext == null) {
            capabilityService.requireToolbarActionForConfig(dto.getEntityCode(), config, "create");
        }
        FormSubmissionExecutionContext executionContext =
                excelContext != null ? excelContext : submissionContext(
                        "ENTITY_CREATE",
                        portTraceKey,
                        Map.of(
                                "entityCode",
                                dto.getEntityCode(),
                                "mode",
                                "create"));
        EventOrigin origin = eventOrigin(
                dto.getEntityCode(),
                config,
                dto.getFormId(),
                new EntityFormRuntimeContext(
                        dto.getFormConfigHash(),
                        dto.getRuntimeContext()));
        requireFormMutationAction(
                origin,
                dto.getEntityCode(),
                dto.getListKey(),
                null,
                "create",
                actionKey(dto.getStartProcess()), portCall, null);
        if (origin == null) {
            AppliedSubmissionForm applied = applySubmissionForm(
                    null,
                    dto.getEntityCode(),
                    null,
                    "create",
                    dto.getData(),
                    executionContext);
            dto.setData(applied.data());
            return mutateCreate(
                    dto,
                    applied.origin(),
                    executionContext.businessTraceKey());
        }
        UiEventExecuteRequest event = event(
                UiDataSourceUsages.DATA_CREATE,
                origin,
                dto.getEntityCode(),
                dto.getListKey(),
                null,
                createInput(dto));
        event.setServerIdempotencyKey(
                executionContext.businessTraceKey());
        // 以平台新增结果作为唯一权威结果；AFTER 不能用另一条记录冒充本行已保存。
        java.util.concurrent.atomic.AtomicReference<EntityDataDTO> defaultSaved = new java.util.concurrent.atomic.AtomicReference<>();
        var eventResult = executeMutationEvent(
                event, portCall,
                input -> {
                    if (excelContext != null) {
                        if (defaultSaved.get() != null) throw new IllegalArgumentException("Excel行新增不能重复执行");
                        requireExcelDataIdentity(input, dto.getEntityCode());
                        if (input.containsKey("startProcess") && input.get("startProcess") != null
                                && !"false".equalsIgnoreCase(String.valueOf(input.get("startProcess")))) {
                            throw new IllegalArgumentException("Excel导入不允许事件改变流程启动意图");
                        }
                        requireExcelDataIdentity(map(input.get("data")), dto.getEntityCode());
                    }
                    if (portTraceKey != null && input.containsKey("startProcess")
                            && Boolean.TRUE.equals(dto.getStartProcess()) != portStartRequested(input)) {
                        throw new com.workflow.core.error.BusinessConflictException(
                                "ENTITY_SUBMISSION_INTENT_CHANGED", "发布事件不能改变 Java 新增的流程启动意图");
                    }
                    AppliedSubmissionForm applied = applySubmissionForm(
                            origin,
                            dto.getEntityCode(),
                            null,
                            "create",
                            map(input.get("data")),
                            executionContext);
                    dto.setData(applied.data());
                    if (excelContext != null) {
                        requireExcelDataIdentity(dto.getData(), dto.getEntityCode());
                        // name 是 DTO 系统字段，单放在 data 中会被存储映射忽略，必须采用表单处理后的值。
                        dto.setName(text(dto.getData().get("name")));
                    }
                    if (input.containsKey("startProcess")) {
                        if (excelContext != null && Boolean.parseBoolean(String.valueOf(input.get("startProcess")))) {
                            throw new IllegalArgumentException("Excel导入第一版不允许事件发起流程");
                        }
                        dto.setStartProcess(
                                Boolean.valueOf(String.valueOf(
                                        input.get("startProcess"))));
                    }
                    // 发布事件可调整 startProcess；真正写入前必须按最终动作再次鉴权。
                    requireFormMutationAction(
                            origin,
                            dto.getEntityCode(),
                            dto.getListKey(),
                            null,
                            "create",
                            actionKey(dto.getStartProcess()), portCall, null);
                    EntityDataDTO saved = mutateCreate(
                            dto,
                            applied.origin(),
                            executionContext.businessTraceKey());
                    if (excelContext != null || portTraceKey != null) defaultSaved.set(saved);
                    return saved;
                });
        if (excelContext != null) {
            if (!eventResult.isDefaultExecuted() || eventResult.isReplaced() || defaultSaved.get() == null) {
                throw new IllegalArgumentException("Excel导入必须保留标准新增及其真实保存结果");
            }
            EntityDataDTO saved = defaultSaved.get();
            if (!Objects.equals(dto.getEntityCode(), saved.getEntityCode()) || !StringUtils.hasText(saved.getId())) {
                throw new IllegalArgumentException("Excel新增返回的实体或主键无效");
            }
            return saved;
        }
        if (portTraceKey != null) return requireJavaSubmissionResult(eventResult.isDefaultExecuted(), defaultSaved.get());
        return entityData(eventResult.getData(), dto.getEntityCode(), null);
    }

    /** 主键与实体身份只能由服务端新增管道确定；事件与表单处理仅能调整业务字段。 */
    private void requireExcelDataIdentity(Map<String, Object> values, String entityCode) {
        if (values == null) return;
        if (StringUtils.hasText(text(values.get("id"))) || StringUtils.hasText(text(values.get("recordId")))
                || (values.get("entityCode") != null && !Objects.equals(entityCode, values.get("entityCode")))) {
            throw new IllegalArgumentException("Excel导入不允许指定主键或改变目标实体");
        }
    }

    /**
     * 修改实体数据，前置校验编辑按钮权限并应用表单默认值。
     *
     * @param entityCode 实体编码
     * @param id         数据ID
     * @param listKey    列表编码
     * @param formData   表单数据
     * @return 更新后的实体数据 DTO
     * @throws ForbiddenException 数据不可访问或缺少编辑权限时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.ENTITY,
            action = AuditAction.UPDATE,
            operation = "更新实体数据",
            risk = AuditRiskLevel.MEDIUM,
            targetType = "ENTITY_RECORD",
            targetIdArg = 1)
    public EntityDataDTO update(
            String entityCode,
            String id,
            String listKey,
            Map<String, Object> formData) {
        return update(
                entityCode,
                id,
                listKey,
                formData,
                null);
    }

    /**
     * 更新实体数据动作；后续读取或执行将使用更新后的状态。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param formData 表单数据，作为 {@code text} 的输入影响后续处理
     * @param runtimeContext 执行上下文，向后续实体数据动作步骤传递身份、配置或状态
     * @return 更新后的实体数据动作结果，供调用方继续处理
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.ENTITY,
            action = AuditAction.UPDATE,
            operation = "更新实体数据",
            risk = AuditRiskLevel.MEDIUM,
            targetType = "ENTITY_RECORD",
            targetIdArg = 1)
    public EntityDataDTO update(
            String entityCode,
            String id,
            String listKey,
            Map<String, Object> formData,
            EntityListRuntimeContext runtimeContext) {
        return updateInternal(entityCode, id, listKey, formData, runtimeContext, null, null);
    }

    /** Java 编辑仍经过行级权限、提交按钮校验和重新发起版本校验。 */
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public EntityDataDTO updateFromPort(String entityCode, String id, String listKey,
            Map<String, Object> formData, String traceKey, String expectedRevision) {
        return updateInternal(entityCode, id, listKey, formData, null, traceKey, expectedRevision);
    }

    private EntityDataDTO updateInternal(String entityCode, String id, String listKey,
            Map<String, Object> formData, EntityListRuntimeContext runtimeContext, String portTraceKey,
            String expectedRevision) {
        requireDynamicRuntime(entityCode);
        var compositionContext = com.workflow.entity.ui.application.RuntimeRequestContext.composition(formData == null
                ? null : formData.get(
                        "compositionContext"));
        boolean compositionSubmission = compositionContext != null;
        if (historyWriteGuard != null) historyWriteGuard.requireWritable(entityCode, id);
        String effectiveListKey = compositionSubmission ? null : listKey;
        EntityListConfig config = compositionSubmission
                ? null
                : resolveListConfig(
                        entityCode,
                        effectiveListKey,
                        runtimeContext);
        if (compositionSubmission) {
            viewCompositionActionService.authorizeFormSubmission(
                    compositionContext,
                    "EDIT",
                    entityCode,
                    id,
                    text(formData.get("formId")),
                    text(formData.get("formConfigHash")));
        }
        boolean portCall = portTraceKey != null;
        if (!portCall) {
            capabilityService.requireStandardPermission(entityCode, EntityPermissionAction.UPDATE);
        }
        FormSubmissionExecutionContext executionContext =
                submissionContext(
                        "ENTITY_UPDATE",
                        portTraceKey,
                        Map.of(
                                "entityCode",
                                entityCode,
                                "recordId",
                                id,
                                "mode",
                                "edit"));
        EventOrigin origin = eventOrigin(
                entityCode,
                config,
                text(formData == null ? null : formData.get("formId")),
                formReleaseContext(formData));
        requireFormMutationAction(
                origin,
                entityCode,
                effectiveListKey,
                id,
                "edit",
                updateActionKey(formData), portCall,
                portCall && origin != null && "FORM".equals(origin.configType())
                        ? dynamicService.findById(entityCode, id) : null);
        if (origin == null) {
            if (isRestart(formData)) {
                throw new com.workflow.core.error.BusinessForbiddenException(
                        "FORM_ACTION_RELEASE_CONTEXT_REQUIRED", "重新发起必须通过已发布表单提交");
            }
            return updateDefault(
                    entityCode,
                    id,
                    config,
                    formData,
                    executionContext,
                    portTraceKey != null,
                    expectedRevision);
        }
        UiEventExecuteRequest event = event(
                UiDataSourceUsages.DATA_UPDATE,
                origin,
                entityCode,
                effectiveListKey,
                id,
                updateInput(formData));
        event.setServerIdempotencyKey(
                executionContext.businessTraceKey());
        var defaultSaved = new java.util.concurrent.atomic.AtomicReference<EntityDataDTO>();
        var result = executeMutationEvent(
                event, portCall,
                input -> {
                    EntityDataDTO row = mutationTarget(entityCode, id, config, portCall);
                    requireEditAction(entityCode, config, row, portCall);
                    AppliedSubmissionForm applied =
                            applySubmissionForm(
                                    origin,
                                    entityCode,
                                    id,
                                    "edit",
                                    map(input.get("data")),
                                    executionContext);
                    Map<String, Object> updateRequest =
                            new LinkedHashMap<>();
                    updateRequest.put("data", applied.data());
                    if (input.containsKey("startProcess")) {
                        updateRequest.put(
                                "startProcess",
                                input.get("startProcess"));
                    }
                    copyRestartIntent(input, updateRequest);
                    if (portTraceKey != null && (portStartRequested(formData) != portStartRequested(updateRequest)
                            || isRestart(formData) != isRestart(updateRequest)
                            || !Objects.equals(text(formData == null ? null : formData.get("previousProcessInstanceId")),
                                    text(updateRequest.get("previousProcessInstanceId"))))) {
                        throw new com.workflow.core.error.BusinessConflictException(
                                "ENTITY_SUBMISSION_INTENT_CHANGED", "发布事件不能改变 Java 更新的流程启动意图");
                    }
                    enforceFirstStart(updateRequest, portTraceKey != null);
                    requireRestartAction(entityCode, config, row, updateRequest, portCall);
                    // 发布事件可调整最终动作，不能沿用事件执行前的按钮判断。
                    requireFormMutationAction(
                            origin,
                            entityCode,
                            effectiveListKey,
                            id,
                            "edit",
                            updateActionKey(updateRequest), portCall, row);
                    var saved = mutateUpdate(
                            entityCode,
                            id,
                            updateRequest,
                            applied.origin(),
                            executionContext.businessTraceKey(),
                            expectedRevision,
                            portCall);
                    if (portTraceKey != null) defaultSaved.set(saved);
                    return saved;
                });
        if (portTraceKey != null) return requireJavaSubmissionResult(result.isDefaultExecuted(), defaultSaved.get());
        return entityData(result.getData(), entityCode, id);
    }

    private boolean portStartRequested(Map<String, Object> values) {
        return values != null && Boolean.parseBoolean(String.valueOf(values.get("startProcess")));
    }

    private void enforceFirstStart(Map<String, Object> updateRequest, boolean javaSubmission) {
        if (javaSubmission && portStartRequested(updateRequest)) {
            updateRequest.put(EntityMutationSystemFields.REQUIRE_UNSTARTED, true);
        }
    }

    /** Java 调用的幂等回执只能记录默认写入步骤真正保存的结果。 */
    private EntityDataDTO requireJavaSubmissionResult(boolean executed, EntityDataDTO saved) {
        if (!executed || saved == null) {
            throw new com.workflow.core.error.BusinessConflictException(
                    "ENTITY_SUBMISSION_DEFAULT_WRITE_REQUIRED", "Java 实体提交必须执行标准写入步骤");
        }
        return saved;
    }

    /** Java 幂等键来自命令与当前操作人，浏览器追踪头不能覆盖。 */
    private FormSubmissionExecutionContext submissionContext(String operation, String traceKey,
            Map<String, Object> attributes) {
        return traceKey == null ? formSubmissionTraceService.current(operation, null, attributes)
                : new FormSubmissionExecutionContext(traceKey, operation, attributes);
    }

    /**
     * 更新实体数据动作默认；后续读取或执行将使用更新后的状态。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param config 配置内容，决定后续实体数据动作默认的处理规则
     * @param formData 表单数据，作为 {@code updateRequest.put} 的输入影响后续处理
     * @param executionContext 执行上下文，向后续实体数据动作默认步骤传递身份、配置或状态
     * @param javaSubmission 是否由 Java Port 提交，用于执行首轮启动校验
     * @param expectedRevision 可选的已读记录修订号，供写锁下的并发校验使用
     * @return 更新后的实体数据动作默认结果，供调用方继续处理
     */
    private EntityDataDTO updateDefault(
            String entityCode,
            String id,
            EntityListConfig config,
            Map<String, Object> formData,
            FormSubmissionExecutionContext executionContext,
            boolean javaSubmission,
            String expectedRevision) {
        EntityDataDTO row = mutationTarget(entityCode, id, config, javaSubmission);
        requireEditAction(entityCode, config, row, javaSubmission);
        AppliedSubmissionForm applied =
                applySubmissionForm(
                        null,
                        entityCode,
                        id,
                        "edit",
                        extractSubmittedData(formData),
                        executionContext);
        Map<String, Object> updateRequest = new LinkedHashMap<>();
        updateRequest.put("data", applied.data());
        if (formData != null && formData.containsKey("startProcess")) {
            updateRequest.put(
                    "startProcess",
                    formData.get("startProcess"));
        }
        copyRestartIntent(formData, updateRequest);
        enforceFirstStart(updateRequest, javaSubmission);
        requireRestartAction(entityCode, config, row, updateRequest, javaSubmission);
        return mutateUpdate(
                entityCode,
                id,
                updateRequest,
                applied.origin() == null
                        ? listEventOrigin(config)
                        : applied.origin(),
                executionContext.businessTraceKey(),
                expectedRevision,
                javaSubmission);
    }

    /**
     * 按本次请求实际选择的表单执行发布版提交处理。
     *
     * <p>表单来源在 {@link #eventOrigin(String, String, String)} 中完成实体归属校验；
     * 没有表单来源时才回退实体默认表单，兼容未显式选择表单的调用方。</p>
     *
     * @param origin 来源，作为 {@code formSubmissionService.applyAuthorizedFormWithRelease} 的输入影响后续处理
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param recordId 业务记录 ID，用于定位目标数据并关联后续变更或审计
     * @param mode 模式标识，决定后续提交表单采用的处理分支
     * @param submittedData 已提交数据，作为 {@code formSubmissionService.applyDefaultFormWithRelease} 的输入影响后续处理
     * @param executionContext 执行上下文，向后续提交表单步骤传递身份、配置或状态
     * @return 应用后的提交表单结果，供调用方继续处理
     */
    private AppliedSubmissionForm applySubmissionForm(
            EventOrigin origin,
            String entityCode,
            String recordId,
            String mode,
            Map<String, Object> submittedData,
            FormSubmissionExecutionContext executionContext) {
        if (origin != null
                && "FORM".equals(origin.configType())) {
            PublishedFormSubmissionService.AuthorizedFormApplication applied =
                    formSubmissionService.applyAuthorizedFormWithRelease(
                    origin.configId(),
                    origin.configHash(),
                    origin.runtimeContext(),
                    entityCode,
                    recordId,
                    mode,
                    submittedData,
                    executionContext);
            // 审计记录本次实际使用的配置身份；业务来源仍在后续事件调用前重新校验。
            return new AppliedSubmissionForm(
                    applied.data(),
                    new EventOrigin("FORM", origin.configId(), applied.releaseId(), applied.releaseVersion(), applied.effectiveReleaseId(), applied.effectiveContentHash(), applied.hotfixTargetId(), origin.configHash(), origin.runtimeContext()));
        }
        PublishedFormSubmissionService.DefaultFormApplication applied =
                formSubmissionService.applyDefaultFormWithRelease(
                        entityCode,
                        recordId,
                        mode,
                        submittedData,
                        executionContext);
        EventOrigin appliedOrigin = StringUtils.hasText(
                applied.formId())
                ? new EventOrigin("FORM", applied.formId(), applied.releaseId(), applied.releaseVersion(), applied.effectiveReleaseId(), applied.effectiveContentHash(), applied.hotfixTargetId(), null, null)
                : origin;
        return new AppliedSubmissionForm(
                applied.data(),
                appliedOrigin);
    }

    /**
     * 删除单条实体数据，前置校验删除按钮权限。
     *
     * @param entityCode 实体编码
     * @param id         数据ID
     * @param listKey    列表编码
     * @throws ForbiddenException 数据不可访问或缺少删除权限时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.ENTITY,
            action = AuditAction.DELETE,
            operation = "删除实体数据",
            risk = AuditRiskLevel.HIGH,
            targetType = "ENTITY_RECORD",
            targetIdArg = 1)
    public void delete(String entityCode, String id, String listKey) {
        delete(entityCode, id, listKey, null);
    }

    /**
     * 删除实体数据动作；后续读取或执行将使用更新后的状态。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param runtimeContext 执行上下文，向后续实体数据动作步骤传递身份、配置或状态
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.ENTITY,
            action = AuditAction.DELETE,
            operation = "删除实体数据",
            risk = AuditRiskLevel.HIGH,
            targetType = "ENTITY_RECORD",
            targetIdArg = 1)
    public void delete(
            String entityCode,
            String id,
            String listKey,
            EntityListRuntimeContext runtimeContext) {
        deleteInternal(entityCode, id, listKey, runtimeContext, false);
    }

    /** Port 按当前发布列表执行显式软删除，发布事件须执行标准删除步骤。 */
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    @SystemAudit(module = AuditModule.ENTITY, action = AuditAction.DELETE, operation = "删除实体数据",
            risk = AuditRiskLevel.HIGH, targetType = "ENTITY_RECORD", targetIdArg = 1)
    public void deleteFromPort(String entityCode, String id, String listKey) {
        deleteInternal(entityCode, id, listKey, EntityListRuntimeContext.current(), true);
    }

    private void deleteInternal(String entityCode, String id, String listKey,
            EntityListRuntimeContext runtimeContext, boolean portCall) {
        requireDynamicRuntime(entityCode);
        if (historyWriteGuard != null) historyWriteGuard.requireWritable(entityCode, id);
        EntityListConfig config = resolveListConfig(
                entityCode,
                listKey,
                runtimeContext);
        EntityDataDTO row = mutationTarget(entityCode, id, config, portCall);
        if (portCall) {
            requireMutationForPort(entityCode, config, "delete", row);
        } else {
            capabilityService.requireRowActionForConfig(entityCode, config, "delete", row);
        }
        String expectedRevision = portCall ? revision(row) : null;
        EventOrigin origin = listEventOrigin(config);
        if (origin == null) {
            mutateDelete(entityCode, id, origin, expectedRevision);
            return;
        }
        UiEventExecuteRequest event = event(
                UiDataSourceUsages.DATA_DELETE,
                origin,
                entityCode,
                listKey,
                id,
                Map.of(
                        "recordId",
                        id,
                        "record",
                        objectMapper.convertValue(row, Map.class)));
        var result = executeMutationEvent(event, portCall, ignored -> {
            mutateDelete(entityCode, id, origin, expectedRevision);
            return Map.of("record", row);
        });
        if (portCall) requirePortDeletion(result.isDefaultExecuted());
    }

    /**
     * 批量删除实体数据，逐条校验批量删除按钮权限，任一不可用则整体拒绝。
     *
     * @param entityCode 实体编码
     * @param ids        待删除数据ID列表
     * @param listKey    列表编码
     * @throws IllegalArgumentException 未选择数据时抛出
     * @throws ForbiddenException       存在不可删除数据时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.ENTITY,
            action = AuditAction.BATCH_DELETE,
            operation = "批量删除实体数据",
            risk = AuditRiskLevel.HIGH,
            targetType = "ENTITY_RECORD_BATCH")
    public void batchDelete(String entityCode, List<String> ids, String listKey) {
        batchDelete(entityCode, ids, listKey, null);
    }

    /**
     * 处理批次删除，并将结果传给后续步骤。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param ids ID 集合，供本方法处理批次删除时使用
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param runtimeContext 执行上下文，向后续批次删除步骤传递身份、配置或状态
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     * @throws ForbiddenException 当前用户缺少所需访问权限时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.ENTITY,
            action = AuditAction.BATCH_DELETE,
            operation = "批量删除实体数据",
            risk = AuditRiskLevel.HIGH,
            targetType = "ENTITY_RECORD_BATCH")
    public void batchDelete(
            String entityCode,
            List<String> ids,
            String listKey,
            EntityListRuntimeContext runtimeContext) {
        batchDeleteInternal(entityCode, ids, listKey, runtimeContext, false);
    }

    /** 在同一个事务中校验并软删除整批记录，任一失败即回滚。 */
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    @SystemAudit(module = AuditModule.ENTITY, action = AuditAction.BATCH_DELETE, operation = "批量删除实体数据",
            risk = AuditRiskLevel.HIGH, targetType = "ENTITY_RECORD_BATCH")
    public void batchDeleteFromPort(String entityCode, List<String> ids, String listKey) {
        batchDeleteInternal(entityCode, ids, listKey, EntityListRuntimeContext.current(), true);
    }

    private void batchDeleteInternal(String entityCode, List<String> ids, String listKey,
            EntityListRuntimeContext runtimeContext, boolean portCall) {
        requireDynamicRuntime(entityCode);
        EntityListConfig config = resolveListConfig(
                entityCode,
                listKey,
                runtimeContext);
        if (ids == null || ids.isEmpty() || (portCall && ids.stream().noneMatch(StringUtils::hasText))) {
            throw new IllegalArgumentException("请选择需要删除的数据");
        }
        List<EntityDataDTO> rows = new ArrayList<>();
        List<String> denied = new ArrayList<>();
        for (String id : ids.stream().filter(StringUtils::hasText).distinct().toList()) {
            if (historyWriteGuard != null) historyWriteGuard.requireWritable(entityCode, id);
            EntityDataDTO row = mutationTarget(entityCode, id, config, portCall);
            rows.add(row);
            var capability = portCall
                    ? capabilityService.evaluateMutationForPort(entityCode, config, "batchDelete", row)
                    : capabilityService.evaluateRowActionForConfig(entityCode, config, "batchDelete", row);
            if (!capability.isVisible() || !capability.isEnabled()) {
                denied.add((StringUtils.hasText(row.getCode()) ? row.getCode() : row.getId())
                        + "：" + capability.getReason());
            }
        }
        if (!denied.isEmpty()) {
            throw new ForbiddenException("批量删除被阻止：" + String.join("；", denied));
        }
        EventOrigin origin = listEventOrigin(config);
        if (origin == null) {
            mutateBatchDelete(entityCode, rows, origin, portCall);
            return;
        }
        UiEventExecuteRequest event = event(
                UiDataSourceUsages.DATA_BATCH_DELETE,
                origin,
                entityCode,
                listKey,
                null,
                Map.of(
                        "selectedIds",
                        rows.stream().map(EntityDataDTO::getId).toList(),
                        "records",
                        rows.stream()
                                .map(row -> objectMapper.convertValue(
                                        row,
                                        Map.class))
                                .toList()));
        event.setSelectedIds(
                rows.stream().map(EntityDataDTO::getId).toList());
        var result = executeMutationEvent(
                event, portCall,
                ignored -> {
                    mutateBatchDelete(entityCode, rows, origin, portCall);
                    return Map.of(
                            "changedRecords",
                            rows.stream()
                                    .map(row -> Map.of(
                                            "entityCode",
                                            entityCode,
                                            "recordId",
                                            row.getId()))
                                    .toList());
                });
        if (portCall) requirePortDeletion(result.isDefaultExecuted());
    }

    /** 用户入口读取授权行，Port 入口用主键读取调用方已授权的目标。 */
    private EntityDataDTO mutationTarget(String entityCode, String id, EntityListConfig config, boolean portCall) {
        return portCall ? dynamicService.findById(entityCode, id) : findAccessible(entityCode, id, config);
    }

    private void requireEditAction(String entityCode, EntityListConfig config, EntityDataDTO row, boolean portCall) {
        if (portCall) requireMutationForPort(entityCode, config, "edit", row);
        else capabilityService.requireRowActionForConfig(entityCode, config, "edit", row);
    }

    private void requireMutationForPort(String entityCode, EntityListConfig config, String action, EntityDataDTO row) {
        var capability = capabilityService.evaluateMutationForPort(entityCode, config, action, row);
        if (!capability.isVisible() || !capability.isEnabled()) {
            throw new ForbiddenException(capability.getReason());
        }
    }

    private UiEventExecutionResult executeMutationEvent(
            UiEventExecuteRequest event, boolean portCall, Function<Map<String, Object>, Object> handler) {
        return portCall ? eventRuntimeService.executeAuthorizedMutation(event, handler)
                : eventRuntimeService.execute(event, handler);
    }

    private void requirePortDeletion(boolean executed) {
        if (!executed) {
            throw new BusinessConflictException("ENTITY_DELETION_DEFAULT_WRITE_REQUIRED",
                    "Java 实体删除必须执行标准软删除步骤");
        }
    }

    /** 根据发布配置、记录状态和历史写入规则计算能力，调用方负责目标记录的授权。 */
    @Transactional(readOnly = true)
    public Map<String, RecordCapability> getRecordCapabilities(String entityCode, String id, String listKey) {
        requireDynamicRuntime(entityCode);
        EntityListConfig config = resolveListConfig(entityCode, listKey, EntityListRuntimeContext.current());
        EntityDataDTO row = dynamicService.findById(entityCode, id);
        var result = new LinkedHashMap<String, RecordCapability>();
        if (historyWriteGuard != null) {
            try {
                historyWriteGuard.requireWritable(entityCode, id);
            } catch (BusinessConflictException denied) {
                if (!"HISTORICAL_RECORD_READONLY".equals(denied.getErrorCode())) throw denied;
                for (String key : List.of("edit", "delete", "batchDelete", "restartProcess")) {
                    result.put(key, new RecordCapability(false, false, denied.getMessage()));
                }
                return Map.copyOf(result);
            }
        }
        for (String key : List.of("edit", "delete", "batchDelete", "restartProcess")) {
            var capability = capabilityService.evaluateMutationForPort(entityCode, config, key, row);
            result.put(key, new RecordCapability(capability.isVisible(), capability.isEnabled(), capability.getReason()));
        }
        return Map.copyOf(result);
    }

    private String revision(EntityDataDTO row) {
        return EntityRecordRevision.calculate(objectMapper, objectMapper.convertValue(row, new TypeReference<>() { }));
    }

    /**
     * 处理{@code mutate}创建，并将结果传给后续步骤。
     *
     * @param dto DTO，作为 {@code mutationContext} 的输入影响后续处理
     * @param origin 来源，作为 {@code mutationContext} 的输入影响后续处理
     * @param traceKey 追踪键，后续用于授权校验、关联或幂等去重
     * @return 处理后的{@code mutate}创建结果，供调用方继续处理
     */
    private EntityDataDTO mutateCreate(
            EntityDataDTO dto,
            EventOrigin origin,
            String traceKey) {
        EntityMutationContext context = mutationContext(
                origin,
                "CREATE_RECORD",
                "新增实体数据",
                traceKey,
                dto.getEntityCode(),
                null);
        Map<String, Object> createRequest = objectMapper.convertValue(
                dto,
                Map.class);
        // PublishedSubFormSubmissionProcessor 在子行上附加的可信引用
        // 是 JVM 内存类型。Jackson 转换外层 DTO 时会把它降级为摘要
        // 占位字符串，因此必须用处理后的原始 data Map 覆盖回去。
        // 该 Map 稍后仍会在关系 SQL 生成前移除内部字段。
        if (dto.getData() != null) {
            createRequest.put("data", dto.getData());
        }
        LIST_RUNTIME_CONTEXT_FIELDS.forEach(createRequest::remove);
        EntityMutationResult result = mutationPort.execute(
                EntityMutationCommand.create(
                        dto.getEntityCode(),
                        createRequest,
                        context));
        return entityData(
                result.record(),
                dto.getEntityCode(),
                result.recordId());
    }

    /**
     * 处理{@code mutate}更新，并将结果传给后续步骤。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param updateRequest 更新请求，作为 {@code mutationPort.execute} 的输入影响后续处理
     * @param origin 来源，作为 {@code mutationContext} 的输入影响后续处理
     * @param traceKey 追踪键，后续用于授权校验、关联或幂等去重
     * @param expectedRevision 已读记录修订号，供写锁下做并发校验
     * @param callerAuthorized Java Port 调用方是否负责重新发起授权
     * @return 处理后的{@code mutate}更新结果，供调用方继续处理
     */
    private EntityDataDTO mutateUpdate(
            String entityCode,
            String id,
            Map<String, Object> updateRequest,
            EventOrigin origin,
            String traceKey,
            String expectedRevision,
            boolean callerAuthorized) {
        // 修订来自 Java 命令，绕开发布事件可转换的输入，由变更执行器在持锁时校验。
        java.util.function.Supplier<EntityMutationResult> write = () -> mutationPort.execute(
                new EntityMutationCommand(
                        null,
                        entityCode,
                        id,
                        EntityMutationOperationType.UPDATE,
                        updateRequest,
                        mutationContext(
                                origin,
                                "EDIT_RECORD",
                                "编辑实体数据",
                                traceKey,
                                entityCode,
                                id),
                        expectedRevision));
        EntityMutationResult result = isRestart(updateRequest)
                ? EntityProcessRestartContext.execute(entityCode, id,
                        text(updateRequest.get("previousProcessInstanceId")), callerAuthorized, write)
                : write.get();
        return entityData(
                result.record(),
                entityCode,
                id);
    }

    /**
     * 处理{@code mutate}删除，并将结果传给后续步骤。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param origin 来源，供本方法处理{@code mutate}删除时使用
     */
    private void mutateDelete(
            String entityCode,
            String id,
            EventOrigin origin,
            String expectedRevision) {
        // 比较评估删除规则时读到的记录版本，防止并发修改后按过期状态继续删除。
        mutationPort.execute(new EntityMutationCommand(null, entityCode, id, EntityMutationOperationType.DELETE,
                Map.of(), mutationContext(origin, "DELETE_RECORD", "删除实体数据", null, entityCode, id),
                expectedRevision));
    }

    /**
     * 处理{@code mutate}批次删除，并将结果传给后续步骤。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param rows 行，供本方法处理{@code mutate}批次删除时使用
     * @param origin 来源，供本方法处理{@code mutate}批次删除时使用
     */
    private void mutateBatchDelete(
            String entityCode,
            List<EntityDataDTO> rows,
            EventOrigin origin,
            boolean checkRevision) {
        String operationId =
                java.util.UUID.randomUUID().toString();
        List<EntityMutationCommand> commands =
                rows.stream()
                        .map(row -> new EntityMutationCommand(
                                operationId + ":"
                                        + row.getId(),
                                entityCode,
                                row.getId(),
                                EntityMutationOperationType.DELETE,
                                Map.of(),
                                mutationContext(
                                        origin,
                                        "BATCH_DELETE_RECORD",
                                        "批量删除实体数据",
                                        operationId,
                                        entityCode,
                                        row.getId()),
                                checkRevision ? revision(row) : null))
                        .toList();
        mutationPort.executeBatch(
                new EntityMutationBatchCommand(
                        operationId,
                        commands,
                        true));
    }

    /**
     * 处理变更上下文，并将结果传给后续步骤。
     *
     * @param origin 来源，作为 {@code equals} 的输入影响后续处理
     * @param intentCode {@code intent}编码，后续用于处理变更上下文时定位或关联目标
     * @param intentName {@code intent}名称，后续用于处理变更上下文时匹配或展示
     * @param traceKey 追踪键，后续用于授权校验、关联或幂等去重
     * @param sourceEntityCode 来源实体编码，后续用于处理变更上下文时定位或关联目标
     * @param sourceRecordId 来源记录ID，后续用于处理变更上下文时定位或关联目标
     * @return 处理后的变更上下文结果，供调用方继续处理
     */
    private EntityMutationContext mutationContext(
            EventOrigin origin,
            String intentCode,
            String intentName,
            String traceKey,
            String sourceEntityCode,
            String sourceRecordId) {
        EntityMutationSourceType sourceType =
                origin != null
                        && "LIST".equals(origin.configType())
                        ? EntityMutationSourceType.LIST
                        : EntityMutationSourceType.FORM;
        EntityMutationContext.Builder builder =
                EntityMutationContext.builder(
                                sourceType,
                                intentCode,
                                intentName)
                        .sourceId(origin == null
                                ? null : origin.configId())
                        .sourceRecord(
                                sourceEntityCode,
                                sourceRecordId)
                        .operator(
                                UserContext.getUserId(),
                                UserContext.getUsername());
        if (StringUtils.hasText(traceKey)) {
            builder.trace(traceKey, traceKey);
        }
        if (sourceType == EntityMutationSourceType.FORM
                && origin != null) {
            Map<String, Object> releaseIdentity =
                    new LinkedHashMap<>();
            releaseIdentity.put(
                    FormUniqueMutationContext.FORM_ID,
                    origin.configId());
            if (StringUtils.hasText(origin.releaseId())) {
                releaseIdentity.put(
                        FormUniqueMutationContext.FORM_RELEASE_ID,
                        origin.releaseId());
            }
            if (origin.releaseVersion() != null) {
                releaseIdentity.put(
                        FormUniqueMutationContext.FORM_RELEASE_VERSION,
                        origin.releaseVersion());
            }
            if (StringUtils.hasText(
                    origin.effectiveReleaseId())) {
                releaseIdentity.put(
                        FormUniqueMutationContext
                                .FORM_EFFECTIVE_RELEASE_ID,
                        origin.effectiveReleaseId());
            }
            if (StringUtils.hasText(
                    origin.effectiveContentHash())) {
                releaseIdentity.put(
                        FormUniqueMutationContext
                                .FORM_EFFECTIVE_CONTENT_HASH,
                        origin.effectiveContentHash());
            }
            if (StringUtils.hasText(origin.hotfixTargetId())) {
                releaseIdentity.put(
                        FormUniqueMutationContext
                                .FORM_HOTFIX_TARGET_ID,
                        origin.hotfixTargetId());
            }
            builder.extraParams(releaseIdentity);
        }
        return builder.build();
    }

    /**
     * 查询可访问；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param config 配置内容，决定后续可访问的处理规则
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    private EntityDataDTO findAccessible(
            String entityCode,
            String id,
            EntityListConfig config) {
        try {
            return dynamicService.findAccessibleById(
                    entityCode,
                    id,
                    config == null ? null : config.getListKey());
        } catch (ForbiddenException exception) {
            auditDetailDenied(entityCode, id, config == null ? null : config.getListKey(), exception.getMessage());
            throw exception;
        }
    }

    private void auditDetailDenied(String entityCode, String id, String listKey, String reason) {
        scopeAuditService.record(entityCode, listKey, UserContext.getUserId(), "DENY", "DENIED",
                Map.of("dataId", id, "reason", reason));
    }

    /**
     * 解析列表配置；输出作为后续校验或处理的输入。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param runtimeContext 执行上下文，向后续列表配置步骤传递身份、配置或状态
     * @return 解析后的列表配置结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private EntityListConfig resolveListConfig(
            String entityCode,
            String listKey,
            EntityListRuntimeContext runtimeContext) {
        EntityListRuntimeContext effectiveContext =
                runtimeContext == null
                        ? EntityListRuntimeContext.current()
                        : runtimeContext;
        EntityListConfig draft = actionConfigService.resolveListConfig(
                entityCode,
                listKey);
        if (draft == null) {
            if (StringUtils.hasText(listKey)
                    || StringUtils.hasText(
                            effectiveContext.configHash())
                    || (effectiveContext.runtimeContext() != null && !effectiveContext.runtimeContext().isEmpty())) {
                throw new IllegalArgumentException(
                        "列表不存在或尚未发布: " + listKey);
            }
            return null;
        }
        return publishedListRuntimeService.resolveConfig(
                draft,
                effectiveContext.configHash(),
                effectiveContext.runtimeContext());
    }

    /**
     * 校验并获取实体；不满足约束时阻止后续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @return 校验并获取后的实体结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private EntityDefinition requireEntity(String entityCode) {
        if (!StringUtils.hasText(entityCode)) {
            throw new IllegalArgumentException("实体编码不能为空");
        }
        return definitionMapper.findByEntityCode(entityCode)
                .orElseThrow(() -> new IllegalArgumentException(
                        "实体不存在: " + entityCode));
    }

    /**
     * 校验并获取动态运行时；不满足约束时阻止后续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @throws BusinessConflictException 目标状态已被其他操作改变时抛出
     */
    private void requireDynamicRuntime(String entityCode) {
        EntityDefinition definition = requireEntity(entityCode);
        if (definition.getStorageMode()
                == EntityDefinition.StorageMode.SYSTEM) {
            throw new BusinessConflictException(
                    "ENTITY_SYSTEM_RUNTIME_NOT_SUPPORTED",
                    "平台系统实体只支持通用只读列表和详情: "
                            + entityCode);
        }
    }

    /**
     * 校验并获取已配置列表权限；不满足约束时阻止后续处理。
     *
     * @param config 配置内容，决定后续已配置列表权限的处理规则
     * @throws ForbiddenException 当前用户缺少所需访问权限时抛出
     */
    private void requireConfiguredListPermission(
            EntityListConfig config) {
        if (config == null
                || !StringUtils.hasText(
                        config.getAccessPermissionCode())) {
            return;
        }
        Set<String> permissions =
                PermissionUtil.getCurrentUserPermissions();
        if (!permissions.contains("*")
                && !permissions.contains(
                        config.getAccessPermissionCode())) {
            throw new ForbiddenException(
                    "没有权限访问列表："
                            + config.getListName());
        }
    }

    /** 流程动作查询非绑定记录时，使用当前用户的实体查看权限及行范围。 */
    public EntityRecordData findVisibleBusinessRecord(String entityCode, String recordId) {
        capabilityService.requireStandardPermission(entityCode, EntityPermissionAction.VIEW);
        var row = dynamicService.findVisibleById(entityCode, recordId);
        if (row == null) return null;
        var record = EntityRecordProjection.project(row);
        record.setRevision(revision(row));
        return record;
    }

    /** 验证调用方指定的列表仍对应发布配置，列表访问和数据范围由调用方授权。 */
    public void requirePublishedListForPort(String entityCode, String listKey) {
        if (StringUtils.hasText(listKey)) {
            resolveListConfig(entityCode, listKey, EntityListRuntimeContext.current());
        }
    }

    /**
     * 提取已提交数据；输出作为后续校验或处理的输入。
     *
     * @param formData 表单数据，供本方法提取已提交数据时使用
     * @return 已提交数据键值结果，供调用方继续处理
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> extractSubmittedData(Map<String, Object> formData) {
        if (formData == null || formData.isEmpty()) {
            return new LinkedHashMap<>();
        }
        Object nested = formData.get("data");
        if (nested instanceof Map<?, ?> nestedData) {
            return new LinkedHashMap<>((Map<String, Object>) nestedData);
        }
        Map<String, Object> submittedData = new LinkedHashMap<>(formData);
        UPDATE_CONTEXT_FIELDS.forEach(submittedData::remove);
        return submittedData;
    }

    /**
     * 处理事件来源，并将结果传给后续步骤。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param list 列表，作为 {@code listEventOrigin} 的输入影响后续处理
     * @param requestedFormId 请求表单ID，后续用于处理事件来源时定位或关联目标
     * @param runtimeContext 执行上下文，向后续事件来源步骤传递身份、配置或状态
     * @return 处理后的事件来源结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private EventOrigin eventOrigin(
            String entityCode,
            EntityListConfig list,
            String requestedFormId,
            EntityFormRuntimeContext runtimeContext) {
        if (StringUtils.hasText(requestedFormId)) {
            EntityForm form = formMapper.selectById(requestedFormId);
            if (form == null) {
                throw new IllegalArgumentException(
                        "表单不存在: " + requestedFormId);
            }
            EntityDefinition entity =
                    definitionMapper.selectById(form.getEntityId());
            if (entity == null
                    || !Objects.equals(
                            entityCode,
                            entity.getEntityCode())) {
                throw new IllegalArgumentException(
                        "表单与实体不匹配");
            }
            return new EventOrigin("FORM", form.getId(), null, null, null, null, null, runtimeContext == null ? null : runtimeContext.configHash(), runtimeContext == null
                            ? null
                            : runtimeContext.runtimeContext());
        }
        EntityDefinition entity = definitionMapper
                .findByEntityCode(entityCode)
                .orElse(null);
        if (entity != null) {
            EntityForm form =
                    formPublishService.currentDefaultForm(entity.getId());
            if (form != null) {
                return new EventOrigin("FORM", form.getId(), null, null, null, null, null, runtimeContext == null ? null : runtimeContext.configHash(), runtimeContext == null
                                ? null
                                : runtimeContext.runtimeContext());
            }
        }
        return listEventOrigin(list);
    }

    /**
     * 表单保存类动作必须与后续提交处理使用同一固定发布坐标，并在写入前
     * 重新执行对应内置按钮的显示、启用和权限判断。
     *
     * @param origin 来源，作为 {@code request.setFormId} 的输入影响后续处理
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param recordId 业务记录 ID，用于定位目标数据并关联后续变更或审计
     * @param mode 模式标识，决定后续表单变更动作采用的处理分支
     * @param actionKey 动作键，后续用于授权校验、关联或幂等去重
     */
    private void requireFormMutationAction(
            EventOrigin origin,
            String entityCode,
            String listKey,
            String recordId,
            String mode,
            String actionKey,
            boolean portCall,
            EntityDataDTO row) {
        if (origin == null || !"FORM".equals(origin.configType())) {
            if ("restartProcess".equals(actionKey)) {
                throw new com.workflow.core.error.BusinessForbiddenException(
                        "FORM_ACTION_RELEASE_CONTEXT_REQUIRED", "重新发起必须通过已启用按钮的发布表单提交");
            }
            return;
        }
        FormActionResolveRequest request = new FormActionResolveRequest();
        request.setFormId(origin.configId());
        request.setConfigHash(origin.configHash());
        request.setRuntimeContext(origin.runtimeContext());
        request.setEntityCode(entityCode);
        request.setListKey(listKey);
        request.setMode(mode);
        request.setRecordId(recordId);
        if (portCall) formActionService.requireBuiltInMutationForPort(request, actionKey, row);
        else formActionService.requireBuiltInMutationAction(request, actionKey);
    }

    /** 区分首次发起和重新发起，不能用旧的保存并发起权限代替新按钮开关。 */
    private String updateActionKey(Map<String, Object> request) {
        return isRestart(request) ? "restartProcess"
                : actionKey(request == null ? null : request.get("startProcess"));
    }

    private boolean isRestart(Map<String, Object> request) {
        return request != null && Boolean.parseBoolean(String.valueOf(request.get("restartProcess")));
    }

    private void copyRestartIntent(Map<String, Object> source, Map<String, Object> target) {
        if (source == null) return;
        for (String key : List.of("restartProcess", "previousProcessInstanceId")) {
            if (source.containsKey(key)) target.put(key, source.get(key));
        }
    }

    /** 表单及事件校验之后再检查已发布列表开关，缺省配置不得隐式开放重新发起。 */
    private void requireRestartAction(String entityCode, EntityListConfig config,
            EntityDataDTO row, Map<String, Object> request, boolean portCall) {
        if (!isRestart(request)) return;
        if (portCall) requireMutationForPort(entityCode, config, "restartProcess", row);
        else capabilityService.requireRowActionForConfig(entityCode, config, "restartProcess", row);
        if (!StringUtils.hasText(text(request.get("previousProcessInstanceId")))
                || !java.util.Objects.equals(row.getProcessInstanceId(),
                        text(request.get("previousProcessInstanceId")))) {
            throw new com.workflow.core.error.BusinessConflictException(
                    "ENTITY_PROCESS_RESTART_STALE", "流程已发生变化，请刷新后重新操作");
        }
    }

    /**
     * 生成动作键文本，供后续匹配或展示。
     *
     * @param startProcess 启动流程，作为 {@code Boolean.parseBoolean} 的输入影响后续处理
     * @return 处理后的动作键文本，供调用方比较或展示
     */
    private String actionKey(Object startProcess) {
        return Boolean.parseBoolean(String.valueOf(startProcess))
                ? "saveAndStart" : "save";
    }

    /**
     * 列出事件来源；查询结果供调用方展示或继续处理。
     *
     * @param list 列表，作为 {@code EventOrigin} 的输入影响后续处理
     * @return 符合条件的事件来源结果，供调用方继续处理
     */
    private EventOrigin listEventOrigin(EntityListConfig list) {
        return list == null
                ? null : new EventOrigin("LIST", list.getId(), list.getActiveReleaseId(), list.getPublishedVersion(), null, null, null, list.getConfigHash(), list.getRuntimeContext());
    }

    /**
     * 处理事件，并将结果传给后续步骤。
     *
     * @param eventCode 事件编码，后续用于处理事件时定位或关联目标
     * @param origin 来源，作为 {@code event.setConfigType} 的输入影响后续处理
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param recordId 业务记录 ID，用于定位目标数据并关联后续变更或审计
     * @param input 待处理事件的原始输入，结果供调用方继续使用
     * @return 处理后的事件结果，供调用方继续处理
     */
    private UiEventExecuteRequest event(
            String eventCode,
            EventOrigin origin,
            String entityCode,
            String listKey,
            String recordId,
            Map<String, Object> input) {
        UiEventExecuteRequest event =
                new UiEventExecuteRequest();
        event.setEventCode(eventCode);
        event.setConfigType(origin.configType());
        event.setConfigId(origin.configId());
        event.setReleaseId(origin.releaseId());
        event.setReleaseVersion(origin.releaseVersion());
        event.setConfigHash(origin.configHash());
        event.setRuntimeContext(origin.runtimeContext());
        event.setEntityCode(entityCode);
        event.setListKey(listKey);
        event.setRecordId(recordId);
        event.setInput(input);
        event.setContext(Map.of(
                "formId",
                "FORM".equals(origin.configType())
                        ? origin.configId() : "",
                "listId",
                "LIST".equals(origin.configType())
                        ? origin.configId() : ""));
        return event;
    }

    /**
     * 创建输入；结果供后续流程传递或持久化。
     *
     * @param dto DTO，作为 {@code input.put} 的输入影响后续处理
     * @return 输入键值结果，供调用方继续处理
     */
    private Map<String, Object> createInput(EntityDataDTO dto) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("data", dto.getData() == null
                ? Map.of() : dto.getData());
        input.put("name", dto.getName());
        input.put("startProcess", Boolean.TRUE.equals(
                dto.getStartProcess()));
        input.put("processVariables", dto.getProcessVariables() == null
                ? Map.of() : dto.getProcessVariables());
        return input;
    }

    /**
     * 更新输入；后续读取或执行将使用更新后的状态。
     *
     * @param formData 表单数据，作为 {@code input.put} 的输入影响后续处理
     * @return 输入键值结果，供调用方继续处理
     */
    private Map<String, Object> updateInput(
            Map<String, Object> formData) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put(
                "data",
                extractSubmittedData(formData));
        if (formData != null && formData.containsKey("startProcess")) {
            input.put("startProcess", formData.get("startProcess"));
        }
        copyRestartIntent(formData, input);
        return input;
    }

    /**
     * 处理实体数据，并将结果传给后续步骤。
     *
     * @param value 待处理实体数据的原始输入，结果供调用方继续使用
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param recordId 业务记录 ID，用于定位目标数据并关联后续变更或审计
     * @return 处理后的实体数据结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private EntityDataDTO entityData(
            Object value,
            String entityCode,
            String recordId) {
        if (value instanceof EntityDataDTO dto) {
            return dto;
        }
        Object record = value instanceof Map<?, ?> map
                && map.containsKey("record")
                ? map.get("record") : value;
        if (!(record instanceof Map<?, ?>)) {
            throw new IllegalArgumentException(
                    "自定义数据操作必须返回标准 record 对象");
        }
        EntityDataDTO dto =
                objectMapper.convertValue(record, EntityDataDTO.class);
        if (!StringUtils.hasText(dto.getEntityCode())) {
            dto.setEntityCode(entityCode);
        }
        if (!StringUtils.hasText(dto.getId())) {
            dto.setId(recordId);
        }
        return dto;
    }

    /**
     * 整理映射数据，供调用方遍历或继续处理。
     *
     * @param value 待处理映射的原始输入，结果供调用方继续使用
     * @return 映射键值结果，供调用方继续处理
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, child) ->
                    result.put(String.valueOf(key), child));
            return result;
        }
        return new LinkedHashMap<>();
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
     * 处理表单发布版本上下文，并将结果传给后续步骤。
     *
     * @param formData 表单数据，作为 {@code EntityFormRuntimeContext} 的输入影响后续处理
     * @return 处理后的表单发布版本上下文结果，供调用方继续处理
     */
    private EntityFormRuntimeContext formReleaseContext(
            Map<String, Object> formData) {
        return new EntityFormRuntimeContext(text(formData == null ? null : formData.get("formConfigHash")),
                runtimeContext(formData == null ? null : formData.get("runtimeContext")));
    }

    /**
     * 处理可空整数，并将结果传给后续步骤。
     *
     * @param value 待处理可空整数的原始输入，结果供调用方继续使用
     * @return 处理后的可空整数结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private Integer nullableInteger(Object value) {
        if (value == null || !StringUtils.hasText(String.valueOf(value))) {
            return null;
        }
        try {
            return Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("表单发布版本必须是整数");
        }
    }

    /**
     * 封装事件来源的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param configType 配置类型标识，决定后续事件来源采用的处理分支
     * @param configId 配置ID，后续用于处理事件来源时定位或关联目标
     * @param releaseId 发布版本 ID，后续用于解析固定配置
     * @param releaseVersion 发布版本号，后续用于校验快照一致性
     * @param effectiveReleaseId 有效发布版本ID，后续用于处理事件来源时定位或关联目标
     * @param effectiveContentHash 有效内容哈希，保存在对象中供后续校验、查询或展示
     * @param hotfixTargetId 热修复目标ID，后续用于处理事件来源时定位或关联目标
     * @param configHash 页面配置摘要，用于副作用前发现配置变更
     * @param runtimeContext 业务来源，每次请求重新鉴权
     */
    private record EventOrigin(
            String configType,
            String configId,
            String releaseId,
            Integer releaseVersion,
            String effectiveReleaseId,
            String effectiveContentHash,
            String hotfixTargetId,
            String configHash,
            Map<String, Object> runtimeContext) {
    }

    /**
     * 应用表单后的安全数据及本次服务端实际采用的发布身份。
     *
     * @param data 数据，后续用于处理{@code applied}提交表单并传递处理结果
     * @param origin 来源，保存在对象中供后续校验、查询或展示
     */
    private record AppliedSubmissionForm(
            Map<String, Object> data,
            EventOrigin origin) {
    }
    private Map<String, Object> runtimeContext(Object value) {
        return com.workflow.entity.ui.application.RuntimeRequestContext.map(value);
    }
}
