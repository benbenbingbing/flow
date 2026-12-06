package com.workflow.entity.list.application;

import com.workflow.entity.data.api.response.EntityDataDTO;
import com.workflow.entity.data.application.EntityDataDynamicService;
import com.workflow.entity.data.application.SystemEntityReadService;
import com.workflow.entity.definition.application.SystemEntityFieldPolicy;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityDefinition;
import com.workflow.entity.list.api.request.EntityListQueryRequest;
import com.workflow.entity.list.api.response.EntityListRuntimeContextDTO;
import com.workflow.entity.list.api.response.EntityListSchemaDTO;
import com.workflow.entity.list.infrastructure.persistence.record.EntityListConfig;
import com.workflow.entity.list.infrastructure.persistence.record.EntityListField;
import com.workflow.entity.permission.api.request.EntityListScopeSimulationRequest;
import com.workflow.entity.permission.application.model.DataPermissionResult;
import com.workflow.entity.permission.api.response.EntityListScopeSimulationDTO;
import com.workflow.entity.permission.api.response.PermissionPreviewDTO;
import com.workflow.entity.permission.api.response.EntityActionCapabilityDTO;
import com.workflow.entity.ui.api.request.UiEventExecuteRequest;
import com.workflow.entity.ui.application.UiEventRuntimeService;
import com.workflow.entity.ui.application.UiViewCompositionActionService;
import com.workflow.entity.ui.api.request.UiViewCompositionResolveRequest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.error.ForbiddenException;
import com.workflow.core.result.PageResult;
import com.workflow.admin.authorization.application.PermissionUtil;
import com.workflow.admin.authorization.application.CurrentUserRoleService;
import com.workflow.admin.security.context.UserContext;
import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.contracts.entity.list.model.DataScopePlan;
import com.workflow.contracts.entity.list.model.EntityListQueryFields;
import com.workflow.contracts.entity.list.model.EntityListRuntimeContext;
import com.workflow.contracts.entity.list.spi.EntityListContextResolverProvider;
import com.workflow.contracts.entity.list.spi.EntityListDataProvider;
import com.workflow.contracts.entity.list.spi.EntityListSchemaProvider;
import com.workflow.contracts.entity.ui.model.UiDataSourceUsages;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityFieldMapper;
import com.workflow.entity.list.infrastructure.persistence.mapper.EntityListFieldMapper;
import com.workflow.entity.list.infrastructure.persistence.mapper.EntityListConfigMapper;
import com.workflow.entity.permission.application.DataPermissionEngine;
import com.workflow.entity.permission.application.EntityListEntryScopeAccess;
import com.workflow.entity.permission.application.EntityListEntryScopeService;
import com.workflow.entity.permission.application.EntityListScopeOverride;
import com.workflow.entity.permission.application.EntityActionCapabilityService;
import com.workflow.entity.permission.application.EntityListScopeAuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext;
import java.util.*;

/**
 * entityCode + listKey 驱动的统一实体列表运行时。
 */
@Service
@RequiredArgsConstructor
public class EntityListRuntimeService {

    private final EntityDataListConfigService dataListService;
    private final EntityDataDynamicService dynamicService;
    private final SystemEntityReadService systemEntityReadService;
    private final EntityListConfigService listConfigService;
    private final EntityDefinitionMapper definitionMapper;
    private final EntityFieldMapper entityFieldMapper;
    private final SystemEntityFieldPolicy systemEntityFieldPolicy;
    private final EntityListFieldMapper fieldMapper;
    private final EntityListConfigMapper listConfigMapper;
    private final SysUserService sysUserService;
    private final DataPermissionEngine dataPermissionEngine;
    private final EntityListScopeAuditService auditService;
    private final EntityActionCapabilityService actionCapabilityService;
    private final ObjectMapper objectMapper;
    private final JsonDocumentCodec jsonDocumentCodec;
    private final com.workflow.entity.permission.application.EntityListActionConfigService actionConfigService;
    private final EntityListPublishedRuntimeService publishedRuntimeService;
    private final EntityListPageResultNormalizer pageResultNormalizer;
    private final UiEventRuntimeService uiEventRuntimeService;
    private final CurrentUserRoleService currentUserRoleService;
    private final UiViewCompositionActionService viewCompositionActionService;
    private final List<EntityListContextResolverProvider> contextResolvers;
    private final List<EntityListDataProvider> dataProviders;
    private final List<EntityListSchemaProvider> schemaProviders;

    @org.springframework.beans.factory.annotation.Autowired
    private EntityListEntryScopeAccess entryScopeAccess;
    @org.springframework.beans.factory.annotation.Autowired
    private EntityListEntryScopeService entryScopeService;

    /** 加载普通列表或关联列表；来源仅用于定位，固定范围由服务端重新计算。 */
    @Transactional(readOnly = true)
    public EntityListSchemaDTO schema(String entityCode, String listKey, String requestedScene) {
        return schema(entityCode, listKey, requestedScene, null, Map.of(), null);
    }

    @Transactional(readOnly = true)
    public EntityListSchemaDTO schema(String entityCode, String listKey, String requestedScene,
            String configHash, Map<String, Object> runtimeContext,
            UiViewCompositionResolveRequest compositionContext) {
        var resolved = compositionContext == null ? null
                : viewCompositionActionService.resolveListContext(compositionContext);
        EntityListConfig config = requireList(entityCode, listKey, configHash, runtimeContext, resolved);
        return schemaResolved(entityCode, listKey, requestedScene, config);
    }

    /**
     * 按服务端已经认证并固定的发布坐标解析列表 Schema。
     *
     * <p>该入口仅供 Embed 等可信适配器使用，不能映射为允许浏览器提交 releaseId 的接口。
     * 固定坐标仅可从已认证服务端会话恢复，不绕过列表访问权限、发布快照
     * 完整性或系统实体权限。</p>
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param releaseId 发布版本ID，后续用于处理结构固定时定位或关联目标
     * @param releaseVersion 发布版本，供本方法处理结构固定时使用
     * @return 处理后的结构固定结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityListSchemaDTO schemaPinned(
            String entityCode,
            String listKey,
            String releaseId,
            int releaseVersion) {
        return schemaResolved(
                entityCode,
                listKey,
                "EMBEDDED",
                requirePinnedList(entityCode, listKey, releaseId, releaseVersion));
    }

    /** 返回通过原生列表权限校验的发布配置，用于签发入口前校验页面输入。 */
    @Transactional(readOnly = true)
    public Map<String, Object> publishedPageParameterConfig(
            String entityCode, String listKey, String releaseId, int releaseVersion) {
        EntityListConfig config = requirePinnedList(entityCode, listKey, releaseId, releaseVersion);
        requireSchemaAccess(entityCode, config);
        return readObject(config.getViewConfig(), "列表视图配置");
    }

    private EntityDefinition requireSchemaAccess(String entityCode, EntityListConfig config) {
        requireListAccess(config);
        EntityDefinition definition = definitionMapper.findByEntityCode(entityCode)
                .orElseThrow(() -> new IllegalArgumentException("实体不存在: " + entityCode));
        if (definition.getStorageMode() == EntityDefinition.StorageMode.SYSTEM) {
            systemEntityReadService.requirePermissions(entityCode);
        }
        return definition;
    }

    /**
     * 处理结构已解析，并将结果传给后续步骤。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param requestedScene 请求{@code scene}，作为 {@code normalized} 的输入影响后续处理
     * @param config 配置内容，决定后续结构已解析的处理规则
     * @return 处理后的结构已解析结果，供调用方继续处理
     */
    private EntityListSchemaDTO schemaResolved(
            String entityCode,
            String listKey,
            String requestedScene,
            EntityListConfig config) {
        // 场景仅作为事件和查询扩展的上下文，不再作为列表访问限制。
        String scene = normalized(requestedScene, "PAGE");
        EntityDefinition definition = requireSchemaAccess(entityCode, config);
        boolean systemEntity = definition.getStorageMode() == EntityDefinition.StorageMode.SYSTEM;

        EntityListSchemaDTO schema = new EntityListSchemaDTO();
        schema.setId(config.getId());
        schema.setEntityCode(entityCode);
        schema.setEntityName(definition.getEntityName());
        schema.setListKey(config.getListKey());
        schema.setListName(config.getListName());
        schema.setScene(scene);
        schema.setAccessPermissionCode(resolveAccessPermission(config));
        schema.setDataScopeMode(normalized(config.getDataScopeMode(), "INHERIT"));
        schema.setConfigHash(config.getConfigHash());
        schema.setRuntimeContext(config.getRuntimeContext());
        schema.setSelectionConfig(readObject(
                config.getSelectionConfig(), "选择模式配置"));
        schema.setViewConfig(readObject(config.getViewConfig(), "列表视图配置"));
        schema.setToolbarConfig(systemEntity
                ? List.of()
                : publishedRuntimeService.resolveToolbar(
                        config,
                        actionConfigService.resolveToolbarButtons(
                                config, entityCode)));
        schema.setRowActionConfig(systemEntity
                ? List.of(readOnlyViewAction())
                : publishedRuntimeService.resolveRowActions(
                        config,
                        actionConfigService.resolveRowButtons(
                                config, entityCode)));
        schema.setCustomComponent(systemEntity
                ? null : config.getCustomComponent());
        schema.setFixedFilterConfig(readObject(
                config.getFixedFilterConfig(), "列表固定条件"));
        schema.setQueryProviderCode(systemEntity
                ? null : config.getQueryProviderCode());
        schema.setToolbarCapabilities(systemEntity
                ? Map.of()
                : actionCapabilityService.evaluateToolbarActions(
                        entityCode, config));
        List<EntityListField> resolvedFields =
                publishedRuntimeService.resolveFields(
                        config,
                        fieldMapper.findByListConfigId(config.getId()));
        if (systemEntity) {
            Set<String> readableCodes =
                    entityFieldMapper.findByEntityId(definition.getId())
                            .stream()
                            .filter(field ->
                                    systemEntityFieldPolicy
                                            .isRuntimeReadable(
                                                    definition,
                                                    field))
                            .map(field -> field.getFieldCode())
                            .collect(java.util.stream.Collectors.toSet());
            resolvedFields = resolvedFields.stream()
                    .filter(field ->
                            readableCodes.contains(
                                    field.getFieldCode()))
                    .toList();
        }
        schema.setFields(resolvedFields);
        // 该字段由 PublishedRuntimeService 从已校验快照填充，设计态草稿不会泄漏到运行时。
        schema.setViewCompositions(
                config.getViewCompositions() == null
                        ? List.of()
                        : config.getViewCompositions());

        if (StringUtils.hasText(config.getCustomComponent())) {
            for (EntityListSchemaProvider provider : schemaProviders) {
                if (provider.getCode().equalsIgnoreCase(config.getCustomComponent())) {
                    Map<String, Object> base = objectMapper.convertValue(
                            schema, new TypeReference<>() {
                            });
                    Map<String, Object> enhanced = provider.enhance(
                            runtimeContext(entityCode, listKey, scene, null),
                            base);
                    return objectMapper.convertValue(enhanced, EntityListSchemaDTO.class);
                }
            }
        }
        return schema;
    }

    /**
     * 查询实体列表运行时；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param request 本次请求，后续经校验后用于查询实体列表运行时
     * @return 查询后的实体列表运行时结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public Object query(
            String entityCode,
            String listKey,
            EntityListQueryRequest request) {
        EntityListQueryRequest safeRequest = request == null
                ? new EntityListQueryRequest() : request;
        var compositionContext = safeRequest.getCompositionContext() == null ? null
                : viewCompositionActionService.resolveListContext(safeRequest.getCompositionContext());
        EntityListConfig config = requireList(
                entityCode,
                listKey,
                safeRequest.getConfigHash(),
                safeRequest.getRuntimeContext(),
                compositionContext);
        // 按键解析是列表的附加交集。仅允许定位单条记录，且复用列表的数据范围和参数规则。
        String selectionId = safeRequest.getSelectionRecordId();
        if (selectionId != null) {
            if (!"FORM_PICKER".equals(normalized(safeRequest.getScene(), "PAGE"))
                    || selectionId.isBlank() || selectionId.length() > 1000) {
                throw new IllegalArgumentException("选择器记录 ID 无效");
            }
            safeRequest.setPageNum(1);
            safeRequest.setPageSize(1);
        }
        return queryResolved(
                entityCode,
                listKey,
                safeRequest,
                compositionContext,
                config,
                Map.of(),
                false);
    }

    /**
     * 查询服务端固定的列表发布版本，并合并服务端解析出的 Embed Context 固定条件。
     *
     * <p>客户端条件先按发布列表校验；列表固定条件、Embed Context 条件和 Flow 数据范围均由
     * 服务端追加，客户端不能覆盖。默认排序仍由已发布列表决定。</p>
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param releaseId 发布版本ID，后续用于查询固定时定位或关联目标
     * @param releaseVersion 发布版本，供本方法查询固定时使用
     * @param pageNum 分页数量参数，用于限制后续查询范围和返回数量
     * @param pageSize 分页大小参数，用于限制后续查询范围和返回数量
     * @param clientFilters 客户端过滤条件，作为 {@code request.setFilters} 的输入影响后续处理
     * @param trustedContextFilters 可信上下文过滤条件，供本方法查询固定时使用
     * @return 查询后的固定结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public Object queryPinned(
            String entityCode,
            String listKey,
            String releaseId,
            int releaseVersion,
            long pageNum,
            long pageSize,
            Map<String, Object> clientFilters,
            Map<String, Object> trustedContextFilters) {
        EntityListQueryRequest request = new EntityListQueryRequest();
        request.setPageNum(pageNum);
        request.setPageSize(pageSize);
        request.setScene("EMBEDDED");
        request.setFilters(clientFilters == null ? Map.of() : clientFilters);
        return queryResolved(
                entityCode,
                listKey,
                request,
                null,
                requirePinnedList(entityCode, listKey, releaseId, releaseVersion),
                trustedContextFilters == null ? Map.of() : trustedContextFilters,
                true);
    }

    /**
     * 查询已解析；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param safeRequest 安全请求，作为 {@code normalized} 的输入影响后续处理
     * @param compositionContext 执行上下文，向后续已解析步骤传递身份、配置或状态
     * @param config 配置内容，决定后续已解析的处理规则
     * @param trustedContextFilters 可信上下文过滤条件，供本方法查询已解析时使用
     * @param serverPinnedEntry {@code server}固定入口，供本方法查询已解析时使用
     * @return 查询后的已解析结果，供调用方继续处理
     */
    private Object queryResolved(
            String entityCode,
            String listKey,
            EntityListQueryRequest safeRequest,
            UiViewCompositionActionService.ResolvedListContext compositionContext,
            EntityListConfig config,
            Map<String, Object> trustedContextFilters,
            boolean serverPinnedEntry) {
        requireListAccess(config);
        EntityListScopeOverride override = null;
        if (compositionContext != null && entryScopeService != null) {
            // 关联路径与目标列表在 requireList 中核验过，直接使用服务端坐标。
            override = entryScopeService.resolveAuthorized(new EntityListEntryScopeService.Entry(
                    EntityListEntryScopeService.Type.COMPOSITION, compositionContext.ownerId(),
                    compositionContext.compositionKey()), entityCode, listKey);
        } else if (entryScopeAccess != null) {
            override = entryScopeAccess.resolve(entityCode, listKey, UserContext.getUserId());
        }
        if (override == null) {
            return queryAuthorized(entityCode, listKey, safeRequest, compositionContext, config, trustedContextFilters,
                    serverPinnedEntry, false);
        }
        try (var ignored = override.open()) {
            return queryAuthorized(entityCode, listKey, safeRequest, compositionContext, config, trustedContextFilters,
                    serverPinnedEntry, true);
        }
    }

    private Object queryAuthorized(String entityCode, String listKey, EntityListQueryRequest safeRequest,
            UiViewCompositionActionService.ResolvedListContext compositionContext, EntityListConfig config,
            Map<String, Object> trustedContextFilters, boolean serverPinnedEntry, boolean entryOverride) {
        String scene = normalized(safeRequest.getScene(), "PAGE");
        validateRequestedSort(config, safeRequest.getSortField(), safeRequest.getSortDirection());
        Map<String, Object> parameterConfig = readObject(config.getViewConfig(), "列表视图配置");
        Map<String, Object> suppliedParameters = safeRequest.getContext() == null
                ? Map.of() : safeRequest.getContext().getParameters();
        Map<String, Object> trustedParameters = EmbedDelegatedRequestContext.rootListEntry()
                .filter(entry -> compositionContext == null
                        && entityCode.equals(entry.entityCode()) && listKey.equals(entry.listKey()))
                .map(EmbedDelegatedRequestContext.RootListEntry::parameters).orElse(suppliedParameters);
        // 根列表重查、分页和筛选复用签发值，固定条件始终与原生数据范围求交。
        Map<String, Object> parameters = com.workflow.entity.ui.application.PageParameterPolicy.resolve(
                parameterConfig, trustedParameters);
        if (safeRequest.getContext() == null) safeRequest.setContext(new EntityListRuntimeContextDTO());
        safeRequest.getContext().setParameters(parameters);

        // 筛选字段和操作符来自已校验的发布用途，调用方仅提供参数值；隐藏条件不要求勾选查询。
        // 普通 filters 仍按查询区白名单校验，参数条件在下方与固定范围、关系和用户筛选求交。
        Map<String, Object> parameterFilters =
                com.workflow.entity.ui.application.PageParameterPolicy.filters(parameterConfig, parameters);

        Map<String, Object> filters = validateUserFilters(
                config,
                safeRequest.getFilters());
        Map<String, Object> publishedFixedFilters = EntityListFixedFilters.normalize(readObject(
                config.getFixedFilterConfig(), "列表固定条件"));
        Map<String, Object> requiredFilters = new LinkedHashMap<>(publishedFixedFilters);
        // 所有可信来源都必须同时满足，冲突时返回空页，不能用后来的上下文覆盖固定范围。
        for (Map<String, Object> contextFilters : List.of(
                resolveContextFilters(entityCode, listKey, scene, safeRequest.getContext()),
                trustedContextFilters,
                compositionContext == null ? Map.<String, Object>of() : compositionContext.fixedFilters())) {
            if (hasTrustedFilterConflict(requiredFilters, contextFilters)) return emptyPage(safeRequest);
            requiredFilters.putAll(contextFilters);
        }
        if (EntityListFixedFilters.conflictsWithFixedEquality(filters, requiredFilters)) {
            return emptyPage(safeRequest);
        }
        if (serverPinnedEntry && (hasTrustedFilterConflict(filters, publishedFixedFilters)
                || hasTrustedFilterConflict(filters, trustedContextFilters))) return emptyPage(safeRequest);
        if (compositionContext != null && compositionContext.matchNone()) return emptyPage(safeRequest);
        // 页面参数条件也参与求交；不可覆盖可信关系边界或用户的冲突筛选。
        if (hasTrustedFilterConflict(EntityListFixedFilters.normalize(requiredFilters), parameterFilters)
                || hasTrustedFilterConflict(EntityListFixedFilters.normalize(filters), parameterFilters)) return emptyPage(safeRequest);
        requiredFilters.putAll(parameterFilters);
        String selectionId = safeRequest.getSelectionRecordId();
        if (selectionId != null) {
            // ID 本身也可以是列表固定条件。先判断候选是否落在已有 ID 条件内，
            // 再改为精确查找，兼容固定 IN 和页面参数，同时禁止覆盖原范围。
            if (!matchesIdFilter(requiredFilters, selectionId) || !matchesIdFilter(filters, selectionId)) {
                return emptyPage(safeRequest);
            }
            removeIdFilters(requiredFilters);
            removeIdFilters(filters);
            requiredFilters.put("id", selectionId);
            requiredFilters.put("id_op", "EQ");
        }
        filters = EntityListFixedFilters.apply(filters, requiredFilters);
        validateDatabaseQuery(config, filters);

        UiEventExecuteRequest event = new UiEventExecuteRequest();
        event.setEventCode(UiDataSourceUsages.LIST_LOAD);
        event.setConfigType("LIST");
        event.setConfigId(config.getId());
        event.setReleaseId(config.getActiveReleaseId());
        event.setReleaseVersion(config.getPublishedVersion());
        event.setConfigHash(config.getConfigHash());
        event.setRuntimeContext(config.getRuntimeContext());
        event.setEntityCode(entityCode);
        event.setListKey(listKey);
        event.setContext(safeRequest.getContext() == null
                ? Map.of()
                : objectMapper.convertValue(
                        safeRequest.getContext(),
                        new TypeReference<Map<String, Object>>() {}));
        // 与表单数据源保持一致：事件/接口可通过 params 取值，旧 parameters 上下文继续可用。
        event.getContext().put("params", parameters);
        Map<String, Object> eventInput = new LinkedHashMap<>();
        eventInput.put("params", parameters);
        eventInput.put("filters", filters);
        eventInput.put("pageNum", Math.max(1, safeRequest.getPageNum()));
        eventInput.put(
                "pageSize",
                Math.max(1, Math.min(200, safeRequest.getPageSize())));
        eventInput.put("scene", scene);
        // LIST_LOAD 和自定义查询也接收已校验的表头排序，保证其可在分页前应用同一顺序。
        if (StringUtils.hasText(safeRequest.getSortField())) {
            eventInput.put(EntityListQueryFields.SORT_FIELD, safeRequest.getSortField());
            eventInput.put(EntityListQueryFields.SORT_DIRECTION, safeRequest.getSortDirection());
        }
        event.setInput(eventInput);
        // 配置已由入口验证；关联内容和 Embed 也执行该精确发布版本的 LIST_LOAD，绝不追随 ACTIVE。
        event.setServerPinnedRelease(Boolean.TRUE.equals(config.getPinnedRelease()) || serverPinnedEntry);
        event.setServerListFilters(Collections.unmodifiableMap(new LinkedHashMap<>(requiredFilters)));
        if (event.isServerPinnedRelease()) {
            event.setServerIdempotencyKey("list-load:" + config.getActiveReleaseId()
                    + ":" + UserContext.getUserId() + ":" + UUID.randomUUID());
        }
        com.workflow.entity.ui.api.response.UiEventExecutionResult eventResult = uiEventRuntimeService.execute(
                event, input -> queryDefault(config, entityCode, listKey, scene, safeRequest,
                        withRequiredFilters(input, requiredFilters)));
        Object result = eventResult.getData();
        boolean replacedByPublishedEvent = eventResult.isReplaced();
        PageResult<?> normalizedResult = pageResultNormalizer.normalize(
                result,
                Math.max(1, safeRequest.getPageNum()),
                Math.max(1, Math.min(200, safeRequest.getPageSize())));
        boolean systemEntity = systemEntityReadService.isSystemEntity(
                entityCode);
        if (systemEntity) {
            if (replacedByPublishedEvent) {
                throw new IllegalStateException("平台系统表列表不能覆盖可信只读查询");
            }
            normalizedResult = addSystemReadOnlyCapabilities(
                    normalizedResult);
            return normalizedResult;
        }
        boolean customQuery = replacedByPublishedEvent || usesCustomRecordQuery(config);
        if (customQuery && (entryOverride || compositionContext != null || !requiredFilters.isEmpty())) {
            // 自定义接口只能返回候选 ID。再次通过固定条件、关联条件和 DataScope 查询验证，
            // 防止接口忽略 filters，或 AFTER 步骤替换结果后绕过访问范围。
            return secureCompositionCustomQueryPage(config, entityCode, listKey, filters, normalizedResult,
                    Math.max(1, safeRequest.getPageNum()), Math.max(1, Math.min(200, safeRequest.getPageSize())),
                    selectionId != null);
        }
        return customQuery
                ? secureListEventReplacement(config, entityCode, listKey, normalizedResult)
                : normalizedResult;
    }

    /**
     * 默认查询前再次应用可信条件，不能依赖事件前置步骤自觉保留 filters。
     *
     * @param input 待处理必填过滤条件的原始输入，结果供调用方继续使用
     * @param requiredFilters 必填过滤条件，作为 {@code result.put} 的输入影响后续处理
     * @return 必填过滤条件键值结果，供调用方继续处理
     */
    private Map<String, Object> withRequiredFilters(
            Map<String, Object> input, Map<String, Object> requiredFilters) {
        Map<String, Object> result = new LinkedHashMap<>(input);
        Map<String, Object> filters = input.get("filters") instanceof Map<?, ?> map
                ? objectMapper.convertValue(map, new TypeReference<Map<String, Object>>() {}) : Map.of();
        result.put("filters", EntityListFixedFilters.apply(filters, requiredFilters));
        return result;
    }

    /**
     * 系统实体列表只公开 view 能力，避免缺省能力被前端解释为可执行其它动作。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @return 添加后的系统读取仅能力集合结果，供调用方继续处理
     */
    private PageResult<?> addSystemReadOnlyCapabilities(
            PageResult<?> page) {
        List<?> records = page.getRecords() == null
                ? List.of() : page.getRecords();
        List<Map<String, Object>> secured = records.stream()
                .map(record -> {
                    Map<String, Object> row;
                    if (record instanceof Map<?, ?> map) {
                        row = objectMapper.convertValue(
                                map,
                                new TypeReference<Map<String, Object>>() {});
                    } else if (record instanceof EntityDataDTO data) {
                        row = objectMapper.convertValue(
                                data,
                                new TypeReference<Map<String, Object>>() {});
                    } else {
                        throw new IllegalStateException(
                                "系统实体列表返回了非法记录");
                    }
                    row.put("actionCapabilities", Map.of(
                            "view", EntityActionCapabilityDTO.allowed()));
                    return row;
                })
                .toList();
        return new PageResult<>(
                secured,
                page.getTotal(),
                page.getPageNum(),
                page.getPageSize());
    }

    /**
     * 对 LIST_LOAD 的 REPLACE 结果重新加载权威实体行并计算按钮能力。
     *
     * <p>Provider 只能决定本页候选数据及展示字段，不能声明
     * actionCapabilities。每个候选 ID 都必须重新通过当前列表数据范围，随后
     * 用已发布列表规则计算能力，再覆盖 Provider 的同名字段。</p>
     *
     * @param config 配置内容，决定后续{@code secure}列表事件{@code replacement}的处理规则
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param candidatePage 候选人分页，供本方法处理{@code secure}列表事件{@code replacement}时使用
     * @return 处理后的{@code secure}列表事件{@code replacement}结果，供调用方继续处理
     */
    private PageResult<?> secureListEventReplacement(
            EntityListConfig config,
            String entityCode,
            String listKey,
            PageResult<?> candidatePage) {
        List<?> candidates = candidatePage.getRecords() == null
                ? List.of() : candidatePage.getRecords();
        if (candidates.isEmpty()) {
            return candidatePage;
        }
        List<String> ids = candidates.stream()
                .map(this::requireCandidateRecordId)
                .toList();
        Map<String, EntityDataDTO> authoritative = new LinkedHashMap<>();
        for (String id : new LinkedHashSet<>(ids)) {
            authoritative.put(id, dynamicService.findAccessibleById(
                    entityCode, id, listKey));
        }
        actionCapabilityService.enrichRows(
                entityCode, config,
                new ArrayList<>(authoritative.values()));

        List<Map<String, Object>> secured = new ArrayList<>();
        for (int index = 0; index < candidates.size(); index++) {
            Object candidate = candidates.get(index);
            Map<String, Object> row;
            if (candidate instanceof Map<?, ?> map) {
                row = objectMapper.convertValue(
                        map,
                        new TypeReference<Map<String, Object>>() {});
            } else if (candidate instanceof EntityDataDTO data) {
                row = objectMapper.convertValue(
                        data,
                        new TypeReference<Map<String, Object>>() {});
            } else {
                throw new IllegalStateException(
                        "LIST_LOAD 替换结果必须返回包含实体记录 ID 的对象");
            }
            row.remove("actionCapabilities");
            row.put("actionCapabilities",
                    authoritative.get(ids.get(index))
                            .getActionCapabilities());
            secured.add(row);
        }
        return new PageResult<>(
                secured,
                candidatePage.getTotal(),
                candidatePage.getPageNum(),
                candidatePage.getPageSize());
    }

    /**
     * 对自定义查询结果执行固定条件、关联条件和数据权限的二次校验。
     *
     * <p>Provider 或接口连接器只负责给出候选记录 ID 与顺序，不能成为
     * 目标实体数据范围的权威来源。平台会把本页 ID 与服务端解析的关联条件合并，
     * 再走标准实体列表查询链；任一候选记录不存在、越权或不满足关联条件时，
     * 整页拒绝，避免静默过滤造成跨页补位和数量侧信道。返回行也只投影目标
     * 列表已经发布的展示字段，连接器附带的其它字段不会透传。</p>
     *
     * <p>外部数据源声明的 total 无法证明已经应用平台数据范围，因此不会
     * 透传。这里使用“请求窗口 + 下一页哨兵”的导航总数：短页表示当前窗口
     * 已结束，满页只额外暴露一个可继续翻页的位置；它不是统计总数，也不会
     * 泄露未校验记录数量。</p>
     *
     * @param config 配置内容，决定后续{@code secure}组合自定义查询分页的处理规则
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param trustedFilters 可信过滤条件，供本方法处理{@code secure}组合自定义查询分页时使用
     * @param candidatePage 候选人分页，供本方法处理{@code secure}组合自定义查询分页时使用
     * @param requestedPageNum 请求页码，后续归一化并换算为数据库查询偏移
     * @param requestedPageSize 请求页大小，后续限制单次查询和返回数量
     * @param includeSelectionName 按 ID 回显时补充权威记录名称，即使弹窗没有启用名称列
     * @return 处理后的{@code secure}组合自定义查询分页结果，供调用方继续处理
     */
    private PageResult<?> secureCompositionCustomQueryPage(
            EntityListConfig config,
            String entityCode,
            String listKey,
            Map<String, Object> trustedFilters,
            PageResult<?> candidatePage,
            long requestedPageNum,
            long requestedPageSize,
            boolean includeSelectionName) {
        List<?> candidates = candidatePage.getRecords() == null
                ? List.of() : candidatePage.getRecords();
        int pageSize = (int) Math.max(
                1, Math.min(200, requestedPageSize));
        if (candidates.size() > pageSize) {
            throw new IllegalStateException(
                    "自定义列表返回记录数超过请求页大小，已停止加载");
        }

        long pageNum = Math.max(1, requestedPageNum);
        if (candidates.isEmpty()) {
            return new PageResult<>(
                    List.of(),
                    verifiedWindowTotal(
                            pageNum, pageSize, 0),
                    pageNum,
                    pageSize);
        }

        List<String> orderedIds = candidates.stream()
                .map(this::requireCandidateRecordId)
                .toList();
        LinkedHashSet<String> uniqueIds =
                new LinkedHashSet<>(orderedIds);
        Map<String, Object> authoritativeFilters =
                new LinkedHashMap<>(trustedFilters == null
                        ? Map.of() : trustedFilters);
        requireCandidateIdsMatchIdFilter(
                authoritativeFilters, uniqueIds);
        removeIdFilters(authoritativeFilters);
        authoritativeFilters.put("id", List.copyOf(uniqueIds));
        authoritativeFilters.put("id_op", "IN");

        // 标准列表链负责在服务端应用目标 listKey 的 DataScope，并补充平台
        // 管理的列值和行操作能力；不能复用 Provider 返回的整行。
        PageResult<EntityDataDTO> authoritativePage =
                dataListService.findPageWithResolvedConfig(
                        entityCode,
                        listKey,
                        config,
                        authoritativeFilters,
                        1,
                        uniqueIds.size());
        Map<String, EntityDataDTO> authoritativeById =
                indexAuthoritativeRecords(authoritativePage);
        if (!authoritativeById.keySet().equals(uniqueIds)) {
            throw new ForbiddenException(
                    "列表数据源返回了不存在、无权访问或不满足固定/关联条件的目标记录，已停止加载");
        }

        Set<String> visibleFieldCodes =
                new LinkedHashSet<>(publishedVisibleFieldCodes(config));
        if (includeSelectionName) visibleFieldCodes.add("name");
        List<Map<String, Object>> records = orderedIds.stream()
                .map(authoritativeById::get)
                .map(record -> projectPublishedListFields(
                        record, visibleFieldCodes))
                .toList();
        return new PageResult<>(
                records,
                verifiedWindowTotal(
                        pageNum, pageSize, records.size()),
                pageNum,
                pageSize);
    }

    /**
     * 判断使用自定义记录查询条件是否成立，供调用方选择后续分支。
     *
     * @param config 配置内容，决定后续使用自定义记录查询的处理规则
     * @return 使用自定义记录查询条件成立时为 true，否则为 false
     */
    private boolean usesCustomRecordQuery(
            EntityListConfig config) {
        return StringUtils.hasText(config.getQueryInterfaceExtensionId())
                || StringUtils.hasText(
                config.getQueryProviderCode());
    }

    /**
     * 校验并获取候选人记录ID；不满足约束时阻止后续处理。
     *
     * @param candidate 候选人，后续用于判断有效期或展示该事件的发生时间
     * @return 校验并获取后的候选人记录ID文本，供调用方比较或展示
     * @throws IllegalStateException 当前业务状态不允许继续处理时抛出
     */
    private String requireCandidateRecordId(Object candidate) {
        Object value;
        if (candidate instanceof EntityDataDTO record) {
            value = record.getId();
        } else if (candidate instanceof Map<?, ?> map) {
            value = map.get("id");
            if (value == null) {
                value = map.get("recordId");
            }
        } else {
            throw new IllegalStateException(
                    "关联内容自定义列表必须返回包含目标实体记录 ID 的对象，已停止加载");
        }
        String id = value == null
                ? null : String.valueOf(value).trim();
        if (!StringUtils.hasText(id)) {
            throw new IllegalStateException(
                    "关联内容自定义列表缺少目标实体记录 ID，已停止加载");
        }
        return id;
    }

    /**
     * 整理索引{@code authoritative}记录集合数据，供调用方遍历或继续处理。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @return 索引{@code authoritative}记录集合键值结果，供调用方继续处理
     * @throws IllegalStateException 当前业务状态不允许继续处理时抛出
     */
    private Map<String, EntityDataDTO> indexAuthoritativeRecords(
            PageResult<EntityDataDTO> page) {
        if (page == null || page.getRecords() == null) {
            throw new IllegalStateException(
                    "平台无法复核关联内容目标记录，已停止加载");
        }
        Map<String, EntityDataDTO> result =
                new LinkedHashMap<>();
        for (EntityDataDTO record : page.getRecords()) {
            if (record == null
                    || !StringUtils.hasText(record.getId())
                    || result.put(record.getId(), record) != null) {
                throw new IllegalStateException(
                        "平台复核关联内容目标记录时返回了无效结果，已停止加载");
            }
        }
        return result;
    }

    /**
     * 整理已发布可见字段编码集合数据，供调用方遍历或继续处理。
     *
     * @param config 配置内容，决定后续已发布可见字段编码集合的处理规则
     * @return 实体列表集合，供调用方遍历或展示
     */
    private Set<String> publishedVisibleFieldCodes(
            EntityListConfig config) {
        List<EntityListField> fallback =
                fieldMapper.findByListConfigId(config.getId());
        List<EntityListField> fields =
                publishedRuntimeService.resolveFields(
                        config,
                        fallback == null ? List.of() : fallback);
        if (fields == null) {
            return Set.of();
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (EntityListField field : fields) {
            if (field != null
                    && Boolean.TRUE.equals(
                    field.getShowInList())
                    && StringUtils.hasText(
                    field.getFieldCode())) {
                result.add(field.getFieldCode());
            }
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * 整理项目已发布列表字段数据，供调用方遍历或继续处理。
     *
     * @param record 记录，作为 {@code objectMapper.convertValue} 的输入影响后续处理
     * @param visibleFieldCodes 可见字段编码集合，供本方法处理项目已发布列表字段时使用
     * @return 项目已发布列表字段键值结果，供调用方继续处理
     */
    private Map<String, Object> projectPublishedListFields(
            EntityDataDTO record,
            Set<String> visibleFieldCodes) {
        Map<String, Object> source = objectMapper.convertValue(
                record,
                new TypeReference<Map<String, Object>>() {});
        Map<String, Object> sourceData = source.get("data")
                        instanceof Map<?, ?> data
                ? objectMapper.convertValue(
                        data,
                        new TypeReference<Map<String, Object>>() {})
                : Map.of();
        Map<String, Object> sourceExtData = source.get("extData")
                        instanceof Map<?, ?> extData
                ? objectMapper.convertValue(
                        extData,
                        new TypeReference<Map<String, Object>>() {})
                : Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", record.getId());
        Map<String, Object> data = new LinkedHashMap<>();
        Map<String, Object> extData = new LinkedHashMap<>();
        for (String fieldCode : visibleFieldCodes) {
            if ("id".equals(fieldCode)) {
                continue;
            }
            if (source.containsKey(fieldCode)) {
                result.put(fieldCode, source.get(fieldCode));
            } else if (sourceData.containsKey(fieldCode)) {
                data.put(fieldCode, sourceData.get(fieldCode));
            } else if (sourceExtData.containsKey(fieldCode)) {
                extData.put(fieldCode, sourceExtData.get(fieldCode));
            }
        }
        if (!data.isEmpty()) {
            result.put("data", data);
        }
        if (!extData.isEmpty()) {
            result.put("extData", extData);
        }
        if (record.getActionCapabilities() != null
                && !record.getActionCapabilities().isEmpty()) {
            result.put(
                    "actionCapabilities",
                    record.getActionCapabilities());
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * ID 条件由平台在候选 ID 集合上先行验证，再替换为内部 IN 条件，避免
     * 自定义数据源忽略 SAME_RECORD/引用字段产生的 ID 约束。
     *
     * @param filters 过滤条件，供本方法校验并获取候选人ID 集合匹配ID过滤时使用
     * @param candidateIds 候选人ID 集合，供本方法校验并获取候选人ID 集合匹配ID过滤时使用
     */
    private void requireCandidateIdsMatchIdFilter(
            Map<String, Object> filters,
            Collection<String> candidateIds) {
        boolean hasIdCondition = filters.keySet().stream()
                .anyMatch(key -> "id".equals(
                        stripSuffix(key)));
        if (!hasIdCondition) {
            return;
        }
        for (String id : candidateIds) {
            if (!matchesIdFilter(filters, id)) {
                throw new ForbiddenException(
                        "关联内容数据源返回了不满足关联条件的目标记录，已停止加载");
            }
        }
    }

    /**
     * 判断是否匹配ID过滤；判断结果决定调用方的后续分支。
     *
     * @param filters 过滤条件，作为 {@code normalized} 的输入影响后续处理
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return ID过滤条件成立时为 true，否则为 false
     */
    private boolean matchesIdFilter(
            Map<String, Object> filters,
            String id) {
        Object lower = filters.get("id_start");
        Object upper = filters.get("id_end");
        if (lower != null
                && id.compareTo(String.valueOf(lower)) < 0) {
            return false;
        }
        if (upper != null
                && id.compareTo(String.valueOf(upper)) > 0) {
            return false;
        }
        if (!filters.containsKey("id")) {
            return true;
        }
        Object expected = filters.get("id");
        if (expected == null
                || (expected instanceof String text
                && !StringUtils.hasText(text))) {
            return true;
        }
        String operator = normalized(
                text(filters.get("id_op")),
                expected instanceof String ? "LIKE" : "EQ");
        return switch (operator) {
            case "EQ" -> Objects.equals(
                    id, String.valueOf(expected));
            case "NE" -> !Objects.equals(
                    id, String.valueOf(expected));
            case "LIKE" -> id.contains(
                    String.valueOf(expected));
            case "GT" -> id.compareTo(
                    String.valueOf(expected)) > 0;
            case "LT" -> id.compareTo(
                    String.valueOf(expected)) < 0;
            case "IN" -> normalizeIdValues(expected)
                    .contains(id);
            case "NOT_IN" -> !normalizeIdValues(expected)
                    .contains(id);
            default -> Objects.equals(
                    id, String.valueOf(expected));
        };
    }

    /**
     * 规范化ID值集合；输出作为后续校验或处理的输入。
     *
     * @param value 待规范化ID值集合的原始输入，结果供调用方继续使用
     * @return 实体列表集合，供调用方遍历或展示
     */
    private Set<String> normalizeIdValues(Object value) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (value instanceof Collection<?> collection) {
            collection.forEach(item -> addIdValue(result, item));
        } else if (value != null
                && value.getClass().isArray()) {
            int length = java.lang.reflect.Array.getLength(value);
            for (int index = 0; index < length; index++) {
                addIdValue(
                        result,
                        java.lang.reflect.Array.get(value, index));
            }
        } else if (value instanceof String text) {
            Arrays.stream(text.split(","))
                    .forEach(item -> addIdValue(result, item));
        } else {
            addIdValue(result, value);
        }
        return result;
    }

    /**
     * 添加ID值；结果供后续流程传递或持久化。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param value 待添加ID值的原始输入，结果供调用方继续使用
     */
    private void addIdValue(
            Set<String> values,
            Object value) {
        if (value != null
                && StringUtils.hasText(
                String.valueOf(value))) {
            values.add(String.valueOf(value).trim());
        }
    }

    /**
     * 移除ID过滤条件；后续读取或执行将使用更新后的状态。
     *
     * @param filters 过滤条件，供本方法移除ID过滤条件时使用
     */
    private void removeIdFilters(
            Map<String, Object> filters) {
        filters.keySet().removeIf(key -> "id".equals(
                stripSuffix(key)));
    }

    /**
     * 处理已验证{@code window}总数，并将结果传给后续步骤。
     *
     * @param pageNum 分页数量参数，用于限制后续查询范围和返回数量
     * @param pageSize 分页大小参数，用于限制后续查询范围和返回数量
     * @param verifiedRows 已验证行，作为 {@code Math.addExact} 的输入影响后续处理
     * @return 处理后的已验证{@code window}总数结果，供调用方继续处理
     */
    private long verifiedWindowTotal(
            long pageNum,
            long pageSize,
            int verifiedRows) {
        long offset;
        try {
            offset = Math.multiplyExact(
                    Math.max(0, pageNum - 1),
                    pageSize);
        } catch (ArithmeticException ignored) {
            offset = Long.MAX_VALUE - pageSize;
        }
        long total;
        try {
            total = Math.addExact(offset, verifiedRows);
        } catch (ArithmeticException ignored) {
            total = Long.MAX_VALUE;
        }
        if (verifiedRows >= pageSize
                && total < Long.MAX_VALUE) {
            total++;
        }
        return total;
    }

    /**
     * 查询实体列表运行时默认；查询结果供调用方展示或继续处理。
     *
     * @param config 配置内容，决定后续实体列表运行时默认的处理规则
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param scene {@code scene}，作为 {@code provider.query} 的输入影响后续处理
     * @param safeRequest 安全请求，作为 {@code Math.max} 的输入影响后续处理
     * @param eventInput 事件输入，作为 {@code positiveInt} 的输入影响后续处理
     * @return 查询后的实体列表运行时默认结果，供调用方继续处理
     * @throws IllegalStateException 当前业务状态不允许继续处理时抛出
     */
    private Object queryDefault(
            EntityListConfig config,
            String entityCode,
            String listKey,
            String scene,
            EntityListQueryRequest safeRequest,
            Map<String, Object> eventInput) {
        Map<String, Object> filters =
                eventInput.get("filters") instanceof Map<?, ?> map
                        ? objectMapper.convertValue(
                                map,
                                new TypeReference<Map<String, Object>>() {})
                        : Map.of();
        // 事件前置步骤可能改写 filters；进入默认查询前再次校验，不能绕过列表列约束。
        validateDatabaseQuery(config, filters);
        String sortField = text(eventInput.get(EntityListQueryFields.SORT_FIELD));
        String sortDirection = text(eventInput.get(EntityListQueryFields.SORT_DIRECTION));
        validateRequestedSort(config, sortField, sortDirection);
        int pageNum = positiveInt(
                eventInput.get("pageNum"),
                (int) Math.max(1, safeRequest.getPageNum()));
        int pageSize = Math.max(
                1,
                Math.min(
                        200,
                        positiveInt(
                                eventInput.get("pageSize"),
                                (int) Math.max(
                                        1,
                                        safeRequest.getPageSize()))));
        EntityDefinition definition =
                definitionMapper.findByEntityCode(entityCode)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "实体不存在: " + entityCode));
        if (definition.getStorageMode()
                == EntityDefinition.StorageMode.SYSTEM) {
            if (StringUtils.hasText(
                    config.getQueryProviderCode())
                    || StringUtils.hasText(
                            config.getQueryInterfaceExtensionId())) {
                throw new IllegalStateException(
                        "平台系统表列表不能覆盖可信只读查询");
            }
            Map<String, Object> viewConfig = readObject(
                    config.getViewConfig(), "列表视图配置");
            Map<String, Object> tableConfig =
                    viewConfig.get("table")
                                    instanceof Map<?, ?> table
                            ? objectMapper.convertValue(
                                    table,
                                    new TypeReference<Map<String, Object>>() {})
                            : Map.of();
            return systemEntityReadService.findPage(
                    entityCode,
                    filters,
                    pageNum,
                    pageSize,
                    StringUtils.hasText(sortField) ? sortField : text(tableConfig.get("defaultSortField")),
                    StringUtils.hasText(sortField) ? sortDirection : text(tableConfig.get("defaultSortDirection")));
        }
        if (StringUtils.hasText(config.getQueryProviderCode())) {
            EntityListDataProvider provider = dataProviders.stream()
                    .filter(item -> item.getCode().equalsIgnoreCase(config.getQueryProviderCode()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "自定义列表数据源未注册: " + config.getQueryProviderCode()));
            SysUser user = currentUser();
            DataPermissionResult permission =
                    dataPermissionEngine.calculatePermission(entityCode, listKey, user);
            DataScopePlan plan = new DataScopePlan(
                    permission.isHasPermission(),
                    permission.isNeedFilter() ? permission.getSqlCondition() : "1=1",
                    permission.getSqlParameters(),
                    List.of(),
                    permission.getMatchedRuleNames() == null
                            ? List.of() : permission.getMatchedRuleNames(),
                    permission.getExplanation(),
                    permission.getReleaseVersion());
            Map<String, Object> query = new LinkedHashMap<>();
            query.put(
                    EntityListQueryFields.PAGE_NUM,
                    pageNum);
            query.put(
                    EntityListQueryFields.PAGE_SIZE,
                    pageSize);
            query.put(
                    EntityListQueryFields.FILTERS,
                    filters);
            if (StringUtils.hasText(sortField)) {
                query.put(EntityListQueryFields.SORT_FIELD, sortField);
                query.put(EntityListQueryFields.SORT_DIRECTION, sortDirection);
            }
            return provider.query(
                    runtimeContext(entityCode, listKey, scene, safeRequest.getContext()),
                    plan,
                    query);
        }

        if (StringUtils.hasText(sortField)) {
            return dataListService.findPageWithResolvedConfig(
                    entityCode, listKey, config, filters, pageNum, pageSize, sortField, sortDirection);
        }
        return dataListService.findPageWithResolvedConfig(
                entityCode,
                listKey,
                config,
                filters,
                pageNum,
                pageSize);
    }

    /**
     * 处理正数整数，并将结果传给后续步骤。
     *
     * @param value 待处理正数整数的原始输入，结果供调用方继续使用
     * @param fallback 兜底，主值不可用时供后续处理兜底
     * @return 处理后的正数整数结果，供调用方继续处理
     */
    private int positiveInt(
            Object value,
            int fallback) {
        if (value instanceof Number number) {
            return Math.max(1, number.intValue());
        }
        try {
            return value == null
                    ? fallback
                    : Math.max(1, Integer.parseInt(String.valueOf(value)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /**
     * 处理{@code simulate}，并将结果传给后续步骤。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param request 本次请求，后续经校验后用于处理{@code simulate}
     * @return 处理后的{@code simulate}结果，供调用方继续处理
     * @throws IllegalStateException 当前业务状态不允许继续处理时抛出
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    @Transactional(readOnly = true)
    public EntityListScopeSimulationDTO simulate(
            String entityCode,
            String listKey,
            EntityListScopeSimulationRequest request) {
        currentUserRoleService.requireSuperAdmin();
        if (systemEntityReadService.isSystemEntity(entityCode)) {
            throw new IllegalStateException(
                    "平台系统表不使用动态实体数据范围模拟");
        }
        EntityListConfig config = requireList(entityCode, listKey);
        String userId = request == null || !StringUtils.hasText(request.getUserId())
                ? UserContext.getUserId() : request.getUserId();
        SysUser user = sysUserService.getById(userId);
        if (user == null) {
            throw new IllegalArgumentException("模拟用户不存在");
        }
        Map<String, Object> filters = validateUserFilters(
                config,
                request == null ? Map.of() : request.getFilters());
        filters = EntityListFixedFilters.apply(filters, EntityListFixedFilters.normalize(
                readObject(config.getFixedFilterConfig(), "列表固定条件")));
        validateDatabaseQuery(config, filters);
        PermissionPreviewDTO preview =
                dataPermissionEngine.previewPermissionDetail(entityCode, listKey, user);
        PageResult<EntityDataDTO> page = dynamicService.findPageForUser(
                entityCode, listKey, filters, 1, 10, user);

        EntityListScopeSimulationDTO result = new EntityListScopeSimulationDTO();
        result.setEntityCode(entityCode);
        result.setListKey(listKey);
        result.setUserId(userId);
        result.setDataScopeMode(preview.getDataScopeMode());
        result.setReleaseVersion(preview.getReleaseVersion());
        result.setPreview(preview);
        result.setVisibleCount(page.getTotal());
        result.setSamples(page.getRecords());
        if ("OVERRIDE".equalsIgnoreCase(config.getDataScopeMode())) {
            result.getWarnings().add("当前列表使用独立范围，可能比实体默认范围更宽");
        }
        auditService.record(
                entityCode, listKey, UserContext.getUserId(), "SIMULATE", "SUCCESS",
                Map.of("targetUserId", userId, "visibleCount", page.getTotal()));
        return result;
    }

    /**
     * 校验并获取实体列表运行时列表；不满足约束时阻止后续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @return 校验并获取后的实体列表运行时列表结果，供调用方继续处理
     */
    private EntityListConfig requireList(String entityCode, String listKey) {
        return requireList(entityCode, listKey, null, Map.of(), null);
    }

    /** 普通来源按当前配置解析；关联来源只采用重新鉴权得到的服务端目标与固定条件。 */
    private EntityListConfig requireList(String entityCode, String listKey, String configHash,
            Map<String, Object> runtimeContext, UiViewCompositionActionService.ResolvedListContext compositionContext) {
        if (!StringUtils.hasText(entityCode) || !StringUtils.hasText(listKey)) {
            throw new IllegalArgumentException("entityCode 和 listKey 不能为空");
        }
        EntityListConfig config;
        if (compositionContext == null) {
            config = dataListService.findListConfig(
                    entityCode,
                    listKey,
                    configHash,
                    runtimeContext);
        } else {
            requireCompositionTarget(
                    compositionContext,
                    entityCode, null, null);
            EntityDefinition definition = definitionMapper
                    .findByEntityCode(entityCode)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "实体不存在: " + entityCode));
            EntityListConfig draft =
                    listConfigMapper.findByEntityIdAndListKey(
                            definition.getId(), listKey);
            if (draft == null
                    || !Objects.equals(
                    draft.getId(),
                    compositionContext.targetContentId())) {
                throw new ForbiddenException(
                        "关联内容列表上下文与目标列表不一致");
            }
            config = publishedRuntimeService
                    .resolveViewCompositionConfig(
                            draft,
                            compositionContext.targetReleaseId(),
                            compositionContext.targetReleaseVersion());
        }
        if (config == null
                || !listKey.equals(config.getListKey())
                || !entityCode.equals(config.getEntityCode())) {
            throw new IllegalArgumentException("列表不存在或未发布: " + listKey);
        }
        if (!Boolean.TRUE.equals(config.getPublishedSnapshot())
                || !StringUtils.hasText(config.getActiveReleaseId())
                || config.getPublishedVersion() == null
                || config.getPublishedVersion() < 1) {
            throw new IllegalStateException("列表尚未发布: " + listKey);
        }
        return config;
    }

    /**
     * 校验并获取固定列表；不满足约束时阻止后续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param releaseId 发布版本ID，后续用于校验并获取固定列表时定位或关联目标
     * @param releaseVersion 发布版本，作为 {@code publishedRuntimeService.resolveViewCompositionConfig} 的输入影响后续处理
     * @return 校验并获取后的固定列表结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private EntityListConfig requirePinnedList(
            String entityCode,
            String listKey,
            String releaseId,
            int releaseVersion) {
        if (!StringUtils.hasText(entityCode)
                || !StringUtils.hasText(listKey)
                || !StringUtils.hasText(releaseId)
                || releaseVersion < 1) {
            throw new IllegalArgumentException("固定列表发布坐标不完整");
        }
        EntityDefinition definition = definitionMapper
                .findByEntityCode(entityCode)
                .orElseThrow(() -> new IllegalArgumentException(
                        "实体不存在: " + entityCode));
        EntityListConfig draft = listConfigMapper.findByEntityIdAndListKey(
                definition.getId(), listKey);
        EntityListConfig config = publishedRuntimeService.resolveViewCompositionConfig(
                draft, releaseId, releaseVersion);
        if (config == null
                || !entityCode.equals(config.getEntityCode())
                || !listKey.equals(config.getListKey())
                || !Boolean.TRUE.equals(config.getPublishedSnapshot())
                || !Boolean.TRUE.equals(config.getPinnedRelease())
                || !releaseId.equals(config.getActiveReleaseId())
                || !Integer.valueOf(releaseVersion).equals(config.getPublishedVersion())) {
            throw new IllegalArgumentException("列表不存在或发布版本不匹配: " + listKey);
        }
        // pinned 只负责锁定本次 Session 的不可变发布版本，不创建第二套
        // “Embed 可兼容组件”白名单。自定义列渲染、Provider、DataSource、
        // 组合内容和后续新增组件继续走 Flow 原生注册表、映射用户权限与
        // DataScope；否则同一个 ACTIVE 列表在 Flow 与 iframe 中会产生两种语义。
        return config;
    }

    /**
     * 校验并获取组合目标；不满足约束时阻止后续处理。
     *
     * @param context 执行上下文，向后续组合目标步骤传递身份、配置或状态
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param requestedReleaseId 请求发布版本ID，后续用于校验并获取组合目标时定位或关联目标
     * @param requestedReleaseVersion 请求发布版本，作为 {@code equals} 的输入影响后续处理
     * @throws ForbiddenException 当前用户缺少所需访问权限时抛出
     */
    private void requireCompositionTarget(
            UiViewCompositionActionService.ResolvedListContext context,
            String entityCode,
            String requestedReleaseId,
            Integer requestedReleaseVersion) {
        if (!Objects.equals(
                entityCode, context.targetEntityCode())
                || (StringUtils.hasText(requestedReleaseId)
                && !Objects.equals(
                requestedReleaseId,
                context.targetReleaseId()))
                || (requestedReleaseVersion != null
                && !Objects.equals(
                requestedReleaseVersion,
                context.targetReleaseVersion()))) {
            throw new ForbiddenException(
                    "关联内容列表上下文与请求目标不一致");
        }
    }

    /**
     * 校验并获取列表访问；不满足约束时阻止后续处理。
     *
     * @param config 配置内容，决定后续列表访问的处理规则
     * @throws ForbiddenException 当前用户缺少所需访问权限时抛出
     */
    private void requireListAccess(EntityListConfig config) {
        String permission = resolveAccessPermission(config);
        Set<String> permissions =
                PermissionUtil.getCurrentUserPermissions();
        if (!permissions.contains("*")
                && !PermissionUtil.hasPermission(permission)) {
            throw new ForbiddenException("没有权限访问列表：" + config.getListName());
        }
    }

    /**
     * 解析访问权限；输出作为后续校验或处理的输入。
     *
     * @param config 配置内容，决定后续访问权限的处理规则
     * @return 解析后的访问权限文本，供调用方比较或展示
     */
    private String resolveAccessPermission(EntityListConfig config) {
        if (StringUtils.hasText(config.getAccessPermissionCode())) {
            return config.getAccessPermissionCode();
        }
        EntityDefinition definition =
                definitionMapper.findByEntityCode(config.getEntityCode())
                        .orElse(null);
        if (definition != null
                && definition.getStorageMode()
                == EntityDefinition.StorageMode.SYSTEM) {
            return systemEntityFieldPolicy
                    .requiredPermissions(config.getEntityCode())
                    .stream()
                    .findFirst()
                    .orElse("");
        }
        return "entity:"
                + config.getEntityCode()
                        .toLowerCase(Locale.ROOT)
                + ":list";
    }

    /**
     * 读取仅视图动作；查询结果供调用方展示或继续处理。
     *
     * @return 仅视图动作键值结果，供调用方继续处理
     */
    private Map<String, Object> readOnlyViewAction() {
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("key", "view");
        action.put("type", "built-in");
        action.put("label", "查看");
        action.put("buttonType", "primary");
        action.put("link", true);
        action.put("sort", 1);
        action.put("enabled", true);
        action.put("perm", "");
        return action;
    }

    /**
     * 校验用户过滤条件；不满足约束时阻止后续处理。
     *
     * @param config 配置内容，决定后续用户过滤条件的处理规则
     * @param requestFilters 请求过滤条件，供本方法校验用户过滤条件时使用
     * @return 用户过滤条件键值结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private Map<String, Object> validateUserFilters(
            EntityListConfig config,
            Map<String, Object> requestFilters) {
        if (requestFilters == null || requestFilters.isEmpty()) {
            return new LinkedHashMap<>();
        }
        Set<String> queryFields = new LinkedHashSet<>();
        for (EntityListField field : publishedRuntimeService.resolveFields(
                config,
                fieldMapper.findByListConfigId(config.getId()))) {
            if (Boolean.TRUE.equals(field.getIsQuery()) && EntityListQueryPolicy.isEntityField(field)) {
                queryFields.add(field.getFieldCode());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : requestFilters.entrySet()) {
            String base = stripSuffix(entry.getKey());
            if (!queryFields.contains(base)) {
                throw new IllegalArgumentException("字段未配置为可查询条件: " + base);
            }
            result.put(entry.getKey(), entry.getValue());
        }
        return result;
    }

    /** 普通、接口和事件查询统一拒绝虚拟筛选/排序，旧发布版必须通过正常编辑发布修正。 */
    private void validateDatabaseQuery(EntityListConfig config, Map<String, Object> filters) {
        List<EntityListField> fields = publishedRuntimeService.resolveFields(
                config, fieldMapper.findByListConfigId(config.getId()));
        EntityListQueryPolicy.validateConfiguration(fields);
        EntityListQueryPolicy.validateFilters(fields, filters);
        Map<String, Object> view = readObject(config.getViewConfig(), "列表视图配置");
        if (view.get("table") instanceof Map<?, ?> table) {
            EntityListQueryPolicy.validateSort(fields, text(table.get("defaultSortField")));
        }
    }

    /** 入口与事件回调均按同一发布快照核验表头排序，防止草稿开关或前置步骤扩大排序范围。 */
    private void validateRequestedSort(EntityListConfig config, String field, String direction) {
        if (!StringUtils.hasText(field) && !StringUtils.hasText(direction)) return;
        EntityListQueryPolicy.validateRequestedSort(publishedRuntimeService.resolveFields(
                config, fieldMapper.findByListConfigId(config.getId())), field, direction, jsonDocumentCodec);
    }

    /**
     * 解析上下文过滤条件；输出作为后续校验或处理的输入。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param scene {@code scene}，作为 {@code resolver.resolve} 的输入影响后续处理
     * @param context 执行上下文，向后续上下文过滤条件步骤传递身份、配置或状态
     * @return 上下文过滤条件键值结果，供调用方继续处理
     */
    private Map<String, Object> resolveContextFilters(
            String entityCode,
            String listKey,
            String scene,
            EntityListRuntimeContextDTO context) {
        if (context == null || !StringUtils.hasText(context.getRelationKey())) {
            return Map.of();
        }
        EntityListContextResolverProvider resolver = contextResolvers.stream()
                .filter(item -> item.getRelationKey().equalsIgnoreCase(context.getRelationKey()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "列表上下文关系未注册: " + context.getRelationKey()));
        Map<String, Object> resolved = resolver.resolve(
                runtimeContext(entityCode, listKey, scene, context));
        return resolved == null ? Map.of() : resolved;
    }

    /**
     * 处理运行时上下文，并将结果传给后续步骤。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param scene {@code scene}，作为 {@code EntityListRuntimeContext} 的输入影响后续处理
     * @param context 执行上下文，向后续运行时上下文步骤传递身份、配置或状态
     * @return 处理后的运行时上下文结果，供调用方继续处理
     */
    private EntityListRuntimeContext runtimeContext(
            String entityCode,
            String listKey,
            String scene,
            EntityListRuntimeContextDTO context) {
        return new EntityListRuntimeContext(
                entityCode,
                listKey,
                scene,
                context == null ? null : context.getSourceEntityCode(),
                context == null ? null : context.getSourceRecordId(),
                context == null ? null : context.getRelationKey(),
                context == null || context.getParameters() == null
                        ? Map.of() : context.getParameters());
    }

    /**
     * 同一字段上的 View 固定条件、Launch Context 和客户端条件按 AND 语义组合。
     * 当前列表过滤模型无法表达同字段的两个不同等值条件，因此冲突时必须返回空集，不能让后
     * 合并条件覆盖先前的租户/范围约束。
     *
     * @param current 当前，供本方法判断是否具有可信过滤冲突时使用
     * @param trusted 可信，供本方法判断是否具有可信过滤冲突时使用
     * @return 可信过滤冲突条件成立时为 true，否则为 false
     */
    private boolean hasTrustedFilterConflict(
            Map<String, Object> current,
            Map<String, Object> trusted) {
        if (trusted == null || trusted.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, Object> entry : trusted.entrySet()) {
            if (current.containsKey(entry.getKey())
                    && !Objects.equals(current.get(entry.getKey()), entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 处理空分页，并将结果传给后续步骤。
     *
     * @param request 本次请求，后续经校验后用于处理空分页
     * @return 处理后的空分页结果，供调用方继续处理
     */
    private PageResult<?> emptyPage(EntityListQueryRequest request) {
        return new PageResult<>(
                List.of(),
                0,
                Math.max(1, request.getPageNum()),
                Math.max(1, Math.min(200, request.getPageSize())));
    }

    /**
     * 读取对象；查询结果供调用方展示或继续处理。
     *
     * @param json JSON，供本方法读取对象时使用
     * @param label 标签，后续用于读取对象时匹配或展示
     * @return 对象键值结果，供调用方继续处理
     */
    private Map<String, Object> readObject(String json, String label) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        return jsonDocumentCodec.readObject(json, label);
    }

    /**
     * 生成{@code strip}后缀文本，供后续匹配或展示。
     *
     * @param key 键，后续用于授权校验、关联或幂等去重
     * @return 处理后的{@code strip}后缀文本，供调用方比较或展示
     */
    private String stripSuffix(String key) {
        for (String suffix : List.of("_start", "_end", "_op")) {
            if (key.endsWith(suffix)) {
                return key.substring(0, key.length() - suffix.length());
            }
        }
        return key;
    }

    /**
     * 处理当前用户，并将结果传给后续步骤。
     *
     * @return 处理后的当前用户结果，供调用方继续处理
     * @throws ForbiddenException 当前用户缺少所需访问权限时抛出
     */
    private SysUser currentUser() {
        SysUser user = sysUserService.getById(UserContext.getUserId());
        if (user == null) {
            throw new ForbiddenException("当前用户不存在");
        }
        return user;
    }

    /**
     * 生成规范化文本，供后续匹配或展示。
     *
     * @param value 待处理规范化的原始输入，结果供调用方继续使用
     * @param fallback 兜底，主值不可用时供后续处理兜底
     * @return 处理后的规范化文本，供调用方比较或展示
     */
    private String normalized(String value, String fallback) {
        return StringUtils.hasText(value)
                ? value.trim().toUpperCase(Locale.ROOT)
                : fallback;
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
}
