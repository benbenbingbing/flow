package com.workflow.entity.ui.application;

import com.workflow.entity.ui.application.model.UiBindingPoint;
import com.workflow.entity.ui.application.model.UiDataSourceExecutionAuthorization;
import com.workflow.entity.ui.application.validation.UiExtensionDefinitionValidator;

import com.workflow.entity.definition.application.EntityDefinitionAccessPolicy;
import com.workflow.entity.definition.application.EntityUiConfigurationPolicy;
import com.workflow.entity.permission.application.EntityPermissionAction;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.workflow.core.error.BusinessConflictException;
import com.workflow.core.error.BusinessForbiddenException;
import com.workflow.core.error.RevisionConflictException;
import com.workflow.admin.security.context.UserContext;
import com.workflow.admin.dictionary.application.SysDictItemService;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.contracts.entity.list.model.DataScopePlan;
import com.workflow.contracts.entity.ui.spi.UiDataSourceProvider;
import com.workflow.contracts.entity.ui.model.UiDataSourceUsages;
import com.workflow.contracts.entity.ui.context.UiInvocationContext;
import com.workflow.contracts.entity.ui.model.UiActionCommandPlan;
import com.workflow.contracts.entity.ui.spi.UiActionCommandPlanProvider;
import com.workflow.entity.ui.api.request.UiExtensionExecuteRequest;
import com.workflow.entity.ui.api.request.UiBoundExtensionExecuteRequest;
import com.workflow.entity.ui.api.request.UiExtensionDefinitionSaveRequest;
import com.workflow.entity.form.infrastructure.persistence.record.EntityForm;
import com.workflow.entity.form.application.FormContextRules;
import com.workflow.entity.list.infrastructure.persistence.record.EntityListConfig;
import com.workflow.admin.dictionary.infrastructure.persistence.record.SysDictItem;
import com.workflow.entity.ui.infrastructure.persistence.record.UiExtensionDefinition;
import com.workflow.entity.form.infrastructure.persistence.mapper.EntityFormMapper;
import com.workflow.entity.list.infrastructure.persistence.mapper.EntityListConfigMapper;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiExtensionDefinitionMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import com.workflow.core.concurrent.ExecutionDeadline;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 可调用接口扩展的定义与执行服务。
 *
 * <p>
 * 支持字典、静态选项、注册提供器、运行时上下文和结构化计算等
 * 接口实现类型，配置中禁止 SQL/脚本/URL 等危险字段；执行链路经
 * {@link UiDataSourceExecutionAccessService} 授权后按数据源类型分派，
 * 并提供带 TTL 的结果缓存。
 * </p>
 */
@lombok.extern.slf4j.Slf4j
@Service
public class UiInterfaceExtensionService {
        private static final Set<String> SOURCE_TYPES = Set.of(
                        "DICTIONARY", "STATIC_OPTIONS", "REGISTERED_PROVIDER",
                        "RUNTIME_CONTEXT", "STRUCTURED_COMPUTE");
        private static final Set<String> SCOPE_TYPES = Set.of("GLOBAL", "ENTITY");
        /** 历史快照保留页面范围，不允许通过新保存请求创建此范围。 */
        private static final Set<String> SNAPSHOT_SCOPE_TYPES = Set.of("GLOBAL", "ENTITY", "FORM", "LIST");
        private static final Set<String> CONTEXT_TYPES = Set.of("FORM", "LIST", "ENTITY");
        /** 与数据库 varchar(255) 对齐，并允许迁移后的 source.operation 编码。 */
        private static final Pattern EXTENSION_KEY =
                        Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,254}");
        private static final Set<String> USAGES = Set.of(
                        UiDataSourceUsages.FORM_INIT,
                        UiDataSourceUsages.FIELD_OPTIONS,
                        UiDataSourceUsages.FIELD_PICKER_SCHEMA,
                        UiDataSourceUsages.FIELD_PICKER_QUERY,
                        UiDataSourceUsages.FIELD_PICKER_RESOLVE,
                        UiDataSourceUsages.FIELD_DEFAULT,
                        UiDataSourceUsages.SUBFORM_ROWS,
                        UiDataSourceUsages.LIST_QUERY,
                        UiDataSourceUsages.LIST_COLUMN,
                        UiDataSourceUsages.AFTER_LOAD,
                        UiDataSourceUsages.BEFORE_SUBMIT,
                        UiDataSourceUsages.LIST_LOAD,
                        UiDataSourceUsages.LIST_EXPORT,
                        UiDataSourceUsages.DETAIL_LOAD,
                        UiDataSourceUsages.DATA_CREATE,
                        UiDataSourceUsages.DATA_UPDATE,
                        UiDataSourceUsages.DATA_DELETE,
                        UiDataSourceUsages.DATA_BATCH_DELETE,
                        UiDataSourceUsages.FORM_OPEN,
                        UiDataSourceUsages.FORM_SAVE,
                        UiDataSourceUsages.FORM_RESET,
                        UiDataSourceUsages.FORM_CLOSE,
                        UiDataSourceUsages.FIELD_CHANGE,
                        UiDataSourceUsages.ENTITY_SELECTED,
                        UiDataSourceUsages.FIELD_BUTTON_CLICK,
                        UiDataSourceUsages.SUBFORM_LOAD,
                        UiDataSourceUsages.SUBFORM_SAVE,
                        UiDataSourceUsages.TOOLBAR_BUTTON_CLICK,
                        UiDataSourceUsages.ROW_BUTTON_CLICK,
                        UiDataSourceUsages.FORM_BUTTON_CLICK,
                        UiDataSourceUsages.RELATED_CONTENT_RESOLVE,
                        UiDataSourceUsages.RELATED_CONTENT_ACTION);
        /** 统一扩展定义持久化入口；本服务只访问 INTERFACE 类型。 */
        @org.springframework.beans.factory.annotation.Autowired
        private org.springframework.beans.factory.ObjectProvider<UiConfigReleaseService> runtimeReleases;
        @org.springframework.beans.factory.annotation.Autowired
        private com.workflow.entity.form.application.FormContextDefaults formContextParameters;

        private final UiExtensionDefinitionMapper mapper;
        /** 表单作用域对象查询入口。 */
        private final EntityFormMapper formMapper;
        /** 列表作用域对象查询入口。 */
        private final EntityListConfigMapper listMapper;
        /** 实体作用域配置权限策略。 */
        private final EntityDefinitionAccessPolicy entityAccessPolicy;
        /** 表单和列表所属实体的 UI 配置权限策略。 */
        private final EntityUiConfigurationPolicy entityUiConfigurationPolicy;
        /** 字典型接口扩展的数据读取入口。 */
        private final SysDictItemService dictItemService;
        /** 草稿、发布绑定及数据权限执行授权服务。 */
        private final UiDataSourceExecutionAccessService executionAccessService;
        /** 阻止删除仍被线上发布版本引用的接口扩展。 */
        private UiPublishedDataSourceReferenceGuard publishedReferenceGuard;
        /** 强类型 FORM/LIST/ENTITY 调用上下文工厂。 */
        private final UiInvocationContextFactory invocationContextFactory;
        /** 接口定义、输入输出 Schema 和执行策略校验器。 */
        private final UiExtensionDefinitionValidator definitionValidator;
        /** 当前部署注册的接口 Provider。 */
        private final List<UiDataSourceProvider> providers;
        /** 只生成结构化实体变更计划的本地关联动作 Provider。 */
        private List<UiActionCommandPlanProvider> actionCommandPlanProviders =
                        List.of();
        /** JSON 配置、Schema 和操作文档编解码器。 */
        private final JsonDocumentCodec codec;
        /** Provider 超时执行使用的任务执行器。 */
        private final TaskExecutor taskExecutor;

        /** 最多 512 条、估算 16 MiB、128 个在途键；权限/版本隔离信息仍完整参与摘要。 */
        private final UiExtensionResultCache cache = new UiExtensionResultCache(512, 16 * 1024 * 1024, 128);

        /** 无访问的过期键也需回收，避免高基数输入长时间占用堆内存。 */
        @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
        public void cleanUpResultCache() {
                cache.cleanUp();
        }

        /**
         * 构造接口扩展执行服务，注入数据源提供器和异步执行器。
         *
         * @param mapper                 数据源定义 Mapper
         * @param formMapper             表单 Mapper
         * @param listMapper             列表配置 Mapper
         * @param entityAccessPolicy     实体访问策略
         * @param entityUiConfigurationPolicy 表单和列表所属实体的配置策略
         * @param dictItemService        字典项服务
         * @param executionAccessService 数据源执行访问控制服务
         * @param invocationContextFactory 强类型调用上下文工厂
         * @param definitionValidator    接口扩展定义与 Schema 校验器
         * @param providers              注册的数据源提供器集合
         * @param codec                  JSON 文档编解码器
         * @param taskExecutor           扩展接口专用执行器，隔离慢扩展对应用共享线程池的占用
         */
        public UiInterfaceExtensionService(
                        UiExtensionDefinitionMapper mapper,
                        EntityFormMapper formMapper,
                        EntityListConfigMapper listMapper,
                        EntityDefinitionAccessPolicy entityAccessPolicy,
                        EntityUiConfigurationPolicy entityUiConfigurationPolicy,
                        SysDictItemService dictItemService,
                        UiDataSourceExecutionAccessService executionAccessService,
                        UiInvocationContextFactory invocationContextFactory,
                        UiExtensionDefinitionValidator definitionValidator,
                        List<UiDataSourceProvider> providers,
                        JsonDocumentCodec codec,
                        @Qualifier("uiExtensionTaskExecutor") TaskExecutor taskExecutor) {
                this.mapper = mapper;
                this.formMapper = formMapper;
                this.listMapper = listMapper;
                this.entityAccessPolicy = entityAccessPolicy;
                this.entityUiConfigurationPolicy =
                                entityUiConfigurationPolicy;
                this.dictItemService = dictItemService;
                this.executionAccessService = executionAccessService;
                this.invocationContextFactory = invocationContextFactory;
                this.definitionValidator = definitionValidator;
                this.providers = providers;
                this.codec = codec;
                this.taskExecutor = taskExecutor;
        }

        /**
         * 注入线上发布引用删除保护。使用 setter 保持既有构造 API 兼容，
         * Spring 运行态仍将该保护作为必需依赖注入。
         *
         * @param value 待设置已发布引用保护的原始输入，结果供调用方继续使用
         */
        @Autowired
        public void setPublishedReferenceGuard(
                        UiPublishedDataSourceReferenceGuard value) {
                this.publishedReferenceGuard = value;
        }

        /**
         * 可选注入本地受控写计划 Provider，不影响只读接口扩展部署。
         *
         * @param value 待设置动作命令方案提供者集合的原始输入，结果供调用方继续使用
         */
        @Autowired(required = false)
        public void setActionCommandPlanProviders(
                        List<UiActionCommandPlanProvider> value) {
                actionCommandPlanProviders = value == null
                                ? List.of() : List.copyOf(value);
        }

        /**
         * 按作用域类型、作用域ID和数据源类型查询数据源定义列表。
         *
         * @param scopeType  作用域类型，为空忽略
         * @param scopeId    作用域ID，为空忽略
         * @param sourceType 数据源类型，为空忽略
         * @return 数据源定义列表
         */
        public List<UiExtensionDefinition> list(
                        String scopeType,
                        String scopeId,
                        String sourceType) {
                LambdaQueryWrapper<UiExtensionDefinition> query = new LambdaQueryWrapper<>();
                if (StringUtils.hasText(scopeType)) {
                        query.eq(UiExtensionDefinition::getScopeType, normalize(scopeType));
                }
                if (StringUtils.hasText(sourceType)) {
                        query.eq(UiExtensionDefinition::getImplementationType, normalize(sourceType));
                }
                query.eq(UiExtensionDefinition::getExtensionType, "INTERFACE")
                                .eq(UiExtensionDefinition::getDeleted, 0)
                                .orderByAsc(UiExtensionDefinition::getExtensionKey);
                // 范围是数组，按成员匹配而不是只查旧单值列，兼容所有支持的数据库。
                return mapper.selectList(query).stream()
                                .filter(value -> !StringUtils.hasText(scopeId)
                                                || ("ENTITY".equals(normalize(value.getScopeType()))
                                                    ? value.getScopeEntityIds().contains(scopeId.trim())
                                                    : Objects.equals(value.getScopeId(), scopeId.trim())))
                                .toList();
        }

        /**
         * 整理目录数据，供调用方遍历或继续处理。
         *
         * @return 目录键值结果，供调用方继续处理
         */
        public Map<String, Object> catalog() {
                List<Map<String, Object>> providerOptions = providers.stream()
                                .map(provider -> Map.<String, Object>of(
                                                "code", provider.getCode(),
                                                "name", provider.getDisplayName(),
                                                "schema", provider.configurationSchema()))
                                .toList();
                Map<String, Object> catalog = new LinkedHashMap<>();
                catalog.put("implementationTypes", SOURCE_TYPES);
                catalog.put("usages", USAGES);
                catalog.put("scopeTypes", SCOPE_TYPES);
                catalog.put("contextTypes", CONTEXT_TYPES);
                catalog.put("providers", providerOptions);
                catalog.put("actionCommandPlanProviders",
                                actionCommandPlanProviders.stream()
                                                .map(provider -> Map.<String, Object>of(
                                                                "code", provider.getCode(),
                                                                "name", provider.getDisplayName()))
                                                .toList());
                catalog.put("failurePolicies", List.of("FAIL", "EMPTY", "NULL"));
                return catalog;
        }

        /**
         * 保存界面接口扩展；后续读取或执行将使用更新后的状态。
         *
         * @param request 本次请求，后续经校验后用于保存界面接口扩展
         * @return 保存后的界面接口扩展结果，供调用方继续处理
         * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
         */
        @Transactional(rollbackFor = Exception.class)
        public UiExtensionDefinition save(
                        UiExtensionDefinitionSaveRequest request) {
                if (request == null) {
                        validateRequest(null);
                }
                UiExtensionDefinition current = StringUtils.hasText(request.getId())
                                ? mapper.selectById(request.getId().trim())
                                : null;
                if (StringUtils.hasText(request.getId()) && current == null) {
                        throw new IllegalArgumentException("接口扩展不存在");
                }
                if (current != null) {
                        requireStableIdentity(current, request);
                }
                validateRequest(request);
                if (current != null) {
                        requireRevision(request.getExpectedRevision(), current);
                }
                UiExtensionDefinition value = current == null ? new UiExtensionDefinition() : current;
                value.setExtensionType("INTERFACE");
                value.setExtensionKey(request.getExtensionKey().trim());
                value.setDisplayName(request.getDisplayName().trim());
                value.setVersion(request.getVersion() == null
                                ? 1 : request.getVersion());
                value.setSnapshotVersion(request.getSnapshotVersion() == null
                                ? 1 : request.getSnapshotVersion());
                value.setImplementationType(normalize(
                                request.getImplementationType()));
                value.setProviderCode(blankToNull(request.getProviderCode()));
                value.setScopeType(normalize(
                                StringUtils.hasText(request.getScopeType())
                                                ? request.getScopeType()
                                                : "GLOBAL"));
                // 新记录统一按实体集合保存，清除历史页面 ID，避免混用两套范围来源。
                value.setScopeId(null);
                value.setScopeEntityIds("ENTITY".equals(value.getScopeType())
                                ? requestedScopeEntityIds(request) : List.of());
                value.setImplementationConfigDocument(write(
                                request.getImplementationConfig(), "接口实现配置"));
                value.setExecutionPolicyDocument(
                                write(request.getExecutionPolicy(), "接口执行策略"));
                value.setInputSchemaDocument(write(
                                request.getInputSchema(), "接口输入Schema"));
                value.setOutputSchemaDocument(write(
                                request.getOutputSchema(), "接口输出Schema"));
                value.setInterfaceKind(normalize(request.getInterfaceKind()));
                value.setInterfaceContextType(normalize(
                                request.getInterfaceContextType()));
                value.setProviderOperationCode(StringUtils.hasText(
                                request.getProviderOperationCode())
                                ? request.getProviderOperationCode().trim()
                                : value.getExtensionKey());
                value.setStatus(StringUtils.hasText(request.getStatus())
                                ? normalize(request.getStatus()) : "ACTIVE");
                value.setUpdatedAt(LocalDateTime.now());
                value.setDeleted(0);
                if (current == null) {
                        value.setRevision(1);
                        value.setCreatedAt(LocalDateTime.now());
                        mapper.insert(value);
                } else {
                        int currentRevision = current.getRevision();
                        value.setRevision(currentRevision + 1);
                        UpdateWrapper<UiExtensionDefinition> wrapper = new UpdateWrapper<>();
                        wrapper.eq("id", value.getId())
                                        .eq("revision", currentRevision)
                                        .eq("deleted", 0)
                                        .set("extension_type", "INTERFACE")
                                        .set("extension_key", value.getExtensionKey())
                                        .set("display_name", value.getDisplayName())
                                        .set("version", value.getVersion())
                                        .set("snapshot_version", value.getSnapshotVersion())
                                        .set("implementation_type", value.getImplementationType())
                                        .set("provider_code", value.getProviderCode())
                                        .set("scope_type", value.getScopeType())
                                        .set("scope_id", value.getScopeId())
                                        .set("scope_entity_ids_document", value.getScopeEntityIdsDocument())
                                        .set("implementation_config_document", value.getImplementationConfigDocument())
                                        .set("execution_policy_document", value.getExecutionPolicyDocument())
                                        .set("input_schema_document", value.getInputSchemaDocument())
                                        .set("output_schema_document", value.getOutputSchemaDocument())
                                        .set("interface_kind", value.getInterfaceKind())
                                        .set("interface_context_type", value.getInterfaceContextType())
                                        .set("provider_operation_code", value.getProviderOperationCode())
                                        .set("status", value.getStatus())
                                        .set("revision", value.getRevision())
                                        .set("update_time", value.getUpdatedAt());
                        if (mapper.update(null, wrapper) != 1) {
                                throw new RevisionConflictException(
                                                "接口扩展已被其他人修改，请刷新后重试",
                                                mapper.selectById(value.getId()));
                        }
                }
                return mapper.selectById(value.getId());
        }

        /**
         * 更新只能落在既有 INTERFACE 记录上，且稳定 key 不允许修改。该服务可能
         * 被内部代码直接调用，因此不能只依赖统一目录入口的身份校验。
         *
         * @param current 当前，供本方法校验并获取稳定身份时使用
         * @param request 本次请求，后续经校验后用于校验并获取稳定身份
         */
        private void requireStableIdentity(
                        UiExtensionDefinition current,
                        UiExtensionDefinitionSaveRequest request) {
                if (!"INTERFACE".equals(normalize(
                                current.getExtensionType()))) {
                        throw new IllegalArgumentException(
                                        "更新目标不是接口扩展");
                }
                if (!StringUtils.hasText(request.getExtensionKey())) {
                        throw new IllegalArgumentException("接口扩展编码不能为空");
                }
                if (!Objects.equals(
                                current.getExtensionKey(),
                                request.getExtensionKey().trim())) {
                        throw new IllegalArgumentException(
                                        "更新时不能修改接口扩展注册名");
                }
        }

        /**
         * 删除界面接口扩展；后续读取或执行将使用更新后的状态。
         *
         * @param id 目标记录 ID，后续用于定位具体数据或配置
         * @param expectedRevision 预期修订版本，作为 {@code requireRevision} 的输入影响后续处理
         * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
         * @throws BusinessConflictException 目标状态已被其他操作改变时抛出
         */
        @Transactional(rollbackFor = Exception.class)
        public void delete(String id, Integer expectedRevision) {
                UiExtensionDefinition current = mapper.selectById(id);
                if (current == null || !"INTERFACE".equals(normalize(
                                current.getExtensionType()))) {
                        throw new IllegalArgumentException("接口扩展不存在");
                }
                requireRevision(expectedRevision, current);
                // 软删除会让运行时立即拒绝该接口扩展；必须先在同一事务内确认
                // 所有实际生效发布快照均已解除引用。
                if (publishedReferenceGuard == null) {
                        throw new BusinessConflictException(
                                        "UI_DATA_SOURCE_REFERENCE_GUARD_UNAVAILABLE",
                                        "接口扩展发布引用保护不可用，拒绝删除");
                }
                publishedReferenceGuard.requireNoExecutableReferences(
                                id, current.getLegacyServiceId());
                UpdateWrapper<UiExtensionDefinition> wrapper = new UpdateWrapper<>();
                wrapper.eq("id", id)
                                .eq("revision", current.getRevision())
                                .eq("deleted", 0)
                                .set("deleted", 1)
                                .setSql("revision = revision + 1")
                                .set("update_time", LocalDateTime.now());
                if (mapper.update(null, wrapper) != 1) {
                        throw new RevisionConflictException(
                                        "接口扩展已被其他人修改，请刷新后重试",
                                        mapper.selectById(id));
                }
        }

        /**
         * 处理预览，并将结果传给后续步骤。
         *
         * @param id 目标记录 ID，后续用于定位具体数据或配置
         * @param request 本次请求，后续经校验后用于处理预览
         * @return 处理后的预览结果，供调用方继续处理
         */
        public Object preview(String id, UiExtensionExecuteRequest request) {
                requireOperationRequest(request);
                UiExtensionDefinition definition =
                                requireExecutableDefinition(id);
                request.setOperationCode(
                                definition.getProviderOperationCode());
                requireUsage(request.getUsage());
                UiDataSourceExecutionAuthorization authorization =
                                executionAccessService.authorizePreview(
                                                definition,
                                                request);
                requireOperationContext(definition, authorization.configType());
                return executeAuthorized(definition, request, authorization);
        }

        /**
         * 执行界面接口扩展，并将结果传给后续步骤。
         *
         * @param id 目标记录 ID，后续用于定位具体数据或配置
         * @param request 本次请求，后续经校验后用于执行界面接口扩展
         * @return 执行后的界面接口扩展结果，供调用方继续处理
         */
        public Object execute(String id, UiExtensionExecuteRequest request) {
                requireOperationRequest(request);
                UiExtensionDefinition definition =
                                requireExecutableDefinition(id);
                request.setOperationCode(
                                definition.getProviderOperationCode());
                return executeResolved(definition, request);
        }

        /**
         * 执行绑定操作，并将结果传给后续步骤。
         *
         * @param request 本次请求，后续经校验后用于执行绑定操作
         * @return 执行后的绑定操作结果，供调用方继续处理
         */
        public Object executeBoundOperation(
                        UiBoundExtensionExecuteRequest request) {
                return executeBoundOperation(request, null, null, false);
        }

        /**
         * 按服务端委托策略固定的历史 Form Release 执行原生数据源绑定。
         *
         * <p>该入口只供已经通过 Embed MVC 授权的控制器调用；发布坐标来自
         * 服务端请求属性而不是公开 DTO，避免会话打开后 ACTIVE 切换导致行为漂移。</p>
         *
         * @param request 本次请求，后续经校验后用于执行绑定操作时间发布版本
         * @param releaseId 发布版本ID，后续用于执行绑定操作时间发布版本时定位或关联目标
         * @param releaseVersion 发布版本，作为 {@code executeBoundOperation} 的输入影响后续处理
         * @return 执行后的绑定操作时间发布版本结果，供调用方继续处理
         */
        public Object executeBoundOperationAtRelease(
                        UiBoundExtensionExecuteRequest request,
                        String releaseId,
                        Integer releaseVersion) {
                if (!StringUtils.hasText(releaseId)
                                || releaseVersion == null
                                || releaseVersion < 1) {
                        throw new BusinessForbiddenException(
                                        "UI_DATA_SOURCE_PINNED_RELEASE_REQUIRED",
                                        "Embed 原生数据源执行缺少服务端固定发布版本");
                }
                return executeBoundOperation(
                                request, releaseId, releaseVersion, true);
        }

        /**
         * 执行绑定操作，并将结果传给后续步骤。
         *
         * @param request 本次请求，后续经校验后用于执行绑定操作
         * @param releaseId 发布版本ID，后续用于执行绑定操作时定位或关联目标
         * @param releaseVersion 发布版本，作为 {@code internal.setReleaseVersion} 的输入影响后续处理
         * @param pinned 固定，供本方法执行绑定操作时使用
         * @return 执行后的绑定操作结果，供调用方继续处理
         * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
         */
        private Object executeBoundOperation(
                        UiBoundExtensionExecuteRequest request,
                        String releaseId,
                        Integer releaseVersion,
                        boolean pinned) {
                if (request == null
                                || !StringUtils.hasText(request.getOwnerType())
                                || !StringUtils.hasText(request.getOwnerId())
                                || !StringUtils.hasText(request.getBindingCode())
                                || !StringUtils.hasText(request.getTargetType())
                                || !StringUtils.hasText(request.getExtensionId())) {
                        throw new IllegalArgumentException(
                                        "接口执行缺少 owner、binding 或 extensionId");
                }
                if (UiDataSourceUsages.FORM_BUTTON_CLICK.equals(
                                normalize(request.getBindingCode()))) {
                        // 表单按钮必须经过按钮可用性/权限、幂等回执和钉版定义校验；
                        // 通用绑定接口只能验证“引用存在”，不能替代完整事件运行时。
                        throw new BusinessForbiddenException(
                                        "UI_EVENT_RUNTIME_REQUIRED",
                                        "FORM_BUTTON_CLICK 必须通过 UI 事件运行接口执行");
                }
                if (UiDataSourceUsages.FORM_CLOSE.equals(normalize(request.getBindingCode()))) {
                        throw new BusinessForbiddenException("UI_EVENT_RUNTIME_REQUIRED", "FORM_CLOSE 必须通过 UI 事件运行接口执行");
                }
                String targetType = normalize(request.getTargetType());
                if (!"OWNER".equals(targetType)
                                && !StringUtils.hasText(request.getTargetKey())) {
                        throw new IllegalArgumentException(
                                        "非 OWNER 绑定必须指定 targetKey");
                }
                UiBindingPoint bindingPoint = new UiBindingPoint(
                                normalize(request.getOwnerType()),
                                request.getOwnerId().trim(),
                                targetType,
                                blankToNull(request.getTargetKey()),
                                normalize(request.getBindingCode()),
                                request.getExtensionId().trim(),
                                null);
                UiExtensionDefinition definition = requireExecutableDefinition(
                                bindingPoint.extensionId(), request.getLegacyOperationCode());
                UiExtensionExecuteRequest internal = new UiExtensionExecuteRequest();
                Map<String, Object> input = request.getInput() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(request.getInput());
                if (runtimeReleases != null && "FORM".equals(bindingPoint.ownerType())) {
                        var releases = runtimeReleases.getObject();
                        var context = releases.authorizeRuntimeContext(bindingPoint.ownerId(), request.getRuntimeContext());
                        var resolved = releases.resolveAuthorizedRuntimeFormRelease(bindingPoint.ownerId(), request.getConfigHash(), request.getRuntimeContext());
                        internal.setServerReadOnly(context != null && context.purpose()
                                == com.workflow.port.entity.model.ui.UiRuntimePurpose.HISTORICAL);
                        if (context != null && StringUtils.hasText(context.processInstanceId())) {
                                Map<String, Object> source = request.getRuntimeContext();
                                boolean nested = source.containsKey("rootFormId")
                                        && source.get("componentPath") instanceof List<?> path && !path.isEmpty();
                                String scopedRecord = nested ? text(source.get("childRecordId")) : context.recordId();
                                if (StringUtils.hasText(request.getRecordId()) && !Objects.equals(request.getRecordId(), scopedRecord))
                                        throw new BusinessForbiddenException("FORM_DATA_SOURCE_RECORD_CONTEXT_MISMATCH", "数据源记录与已授权流程来源不一致");
                                // Provider 的任务/记录身份只来自实时授权结果，input 中同名业务值不能覆盖它。
                                internal.setServerRecordId(scopedRecord);
                                internal.setServerTaskId(context.taskId());
                                internal.setServerProcessInstanceId(context.processInstanceId());
                                internal.setServerFormMode(internal.isServerReadOnly() ? "view" : "approve");
                        }
                        if (!pinned && resolved != null && UiDataSourceUsages.FIELD_OPTIONS.equals(bindingPoint.bindingCode())) {
                                applyOptionContext(resolved.form(), bindingPoint.targetKey(), releases, context,
                                        internal.getServerFormMode(), request, input);
                        }
                } else if (runtimeReleases != null && "LIST".equals(bindingPoint.ownerType()) && !pinned) {
                        runtimeReleases.getObject().resolveRuntimeListRelease(bindingPoint.ownerId(), request.getConfigHash(), request.getRuntimeContext());
                }
                if ("WRITE".equals(normalize(definition.getInterfaceKind())) && !StringUtils.hasText(request.getConfigHash())) {
                        throw new BusinessForbiddenException("CONFIGURATION_HASH_REQUIRED", "写接口缺少页面配置摘要，请重新加载后核对");
                }
                internal.setUsage(bindingPoint.bindingCode());
                internal.setOperationCode(
                                definition.getProviderOperationCode());
                internal.setConfigType(bindingPoint.ownerType());
                internal.setConfigId(bindingPoint.ownerId());
                internal.setTargetType(bindingPoint.targetType());
                internal.setTargetKey(bindingPoint.targetKey());
                internal.setInput(input);
                if (pinned) {
                        // serverPinnedRelease 与内部执行种子只在此服务端分支设置，
                        // 公开请求没有对应字段，不能自行选择历史快照。
                        internal.setReleaseId(releaseId);
                        internal.setReleaseVersion(releaseVersion);
                        internal.setServerPinnedRelease(true);
                        internal.setServerIdempotencyKey(
                                        "embed-delegated-runtime");
                }
                return executeResolved(definition, internal);
        }

        /** 已发布选项参数的上下文来源由服务端覆写。普通表单的编辑提示仅用于业务入参。 */
        private void applyOptionContext(EntityForm form, String fieldCode, UiConfigReleaseService releases,
                        com.workflow.port.entity.context.ui.UiRuntimeResolutionContext entry, String authorizedMode,
                        UiBoundExtensionExecuteRequest request, Map<String, Object> input) {
                if (formContextParameters == null || form == null || form.getNodes() == null || fieldCode == null) return;
                for (var node : form.getNodes()) {
                        if (!"FIELD".equals(node.getNodeType())) continue;
                        Map<String, Object> props = codec.readObject(node.getPropsDocument(), "已发布字段属性");
                        if (!fieldCode.equals(props.getOrDefault("fieldCode", node.getBindingRef()))) continue;
                        Map<?, ?> rules = FormContextRules.nodeLinkageRules(props);
                        Map<String, Object> query = PageParameterPolicy.map(rules.get("optionsLinkage"));
                        if (!"query".equals(query.get("mode")) || !(query.get("parameterMappings") instanceof List<?> mappings)) return;
                        var candidates = mappings.stream().map(PageParameterPolicy::map)
                                .filter(mapping -> mapping.get("fieldCode") instanceof String source && source.startsWith("ctx.")).toList();
                        if (candidates.isEmpty()) return;
                        String mode = StringUtils.hasText(authorizedMode) ? authorizedMode
                                : !StringUtils.hasText(request.getRecordId()) ? "create"
                                : "edit".equals(request.getFormMode()) ? "edit" : "view";
                        if ("create".equals(mode) && StringUtils.hasText(request.getEntityCode())) {
                                // 新增记录尚未生成实例，流程值来自当前实体已发布且匹配本表单的入口。
                                entry = releases.resolveNewRecordContext(request.getEntityCode(), form.getId());
                        }
                        Map<String, Object> variables = formContextParameters.valuesForConfiguration(candidates, entry, mode);
                        Map<String, Object> options = new LinkedHashMap<>(PageParameterPolicy.map(input.get("optionParams")));
                        for (var mapping : candidates) {
                                String key = text(mapping.get("fieldCode")).substring(4);
                                String parameter = text(mapping.get("parameter"));
                                if (StringUtils.hasText(parameter)) options.put(parameter, variables.get(key));
                        }
                        input.put("optionParams", options);
                        return;
                }
        }

        /**
         * 执行已解析，并将结果传给后续步骤。
         *
         * @param definition 定义，作为 {@code executionAccessService.authorizePublished} 的输入影响后续处理
         * @param request 本次请求，后续经校验后用于执行已解析
         * @return 执行后的已解析结果，供调用方继续处理
         */
        private Object executeResolved(
                        UiExtensionDefinition definition,
                        UiExtensionExecuteRequest request) {
                requireUsage(request == null ? null : request.getUsage());
                UiDataSourceExecutionAuthorization authorization =
                                executionAccessService.authorizePublished(
                                                definition,
                                                request);
                requireOperationContext(
                                definition,
                                authorization.configType());
                return executeAuthorized(
                                definition,
                                request,
                                authorization);
        }

        /**
         * 执行指定接口扩展；operationCode 仅供历史快照内部兼容。
         *
         * @param id 目标记录 ID，后续用于定位具体数据或配置
         * @param operationCode 操作编码，后续用于执行操作时定位或关联目标
         * @param request 本次请求，后续经校验后用于执行操作
         * @return 执行后的操作结果，供调用方继续处理
         */
        public Object executeOperation(
                        String id,
                        String operationCode,
                        UiExtensionExecuteRequest request) {
                UiExtensionDefinition definition = requireExecutableDefinition(
                                id, operationCode);
                UiExtensionDefinition operationDefinition = resolveOperationDefinition(definition, operationCode);
                if (request != null) {
                        request.setOperationCode(blankToNull(operationCode));
                }
                requireUsage(request == null ? null : request.getUsage());
                UiDataSourceExecutionAuthorization authorization = executionAccessService.authorizePublished(
                                operationDefinition,
                                request);
                requireOperationContext(
                                operationDefinition,
                                authorization.configType());
                return executeAuthorized(
                                operationDefinition,
                                request,
                                authorization);
        }

        /**
         * 执行字段事件接口，授权绑定使用事件解析时的同一份有效表单快照。
         * 流程热修复新增的回填步骤可能不在基础发布中，不能重新查询基础版判断是否绑定。
         *
         * @param id 已发布事件步骤引用的接口 ID
         * @param operationCode 历史接口路由编码，当前 extensionId 引用可为空
         * @param request 已完成版本及操作权限校验的内部字段事件请求
         * @param resolvedHostSnapshot 已验真的有效表单快照
         * @param expectedHostHash 解析时确认的快照哈希
         * @return Provider 的已校验输出
         */
        public Object executeResolvedFormFieldOperation(
                        String id,
                        String operationCode,
                        UiExtensionExecuteRequest request,
                        Map<String, Object> resolvedHostSnapshot,
                        String expectedHostHash) {
                UiExtensionDefinition definition = resolveOperationDefinition(
                                requireExecutableDefinition(id, operationCode), operationCode);
                requireUsage(request == null ? null : request.getUsage());
                UiDataSourceExecutionAuthorization authorization =
                                executionAccessService.authorizeResolvedFormFieldEvent(
                                                definition, request, resolvedHostSnapshot, expectedHostHash);
                requireOperationContext(definition, authorization.configType());
                return executeAuthorized(definition, request, authorization);
        }

        /**
         * 在管理端调试指定接口扩展，不要求该接口已经绑定到发布页面。
         *
         * @param id 目标记录 ID，后续用于定位具体数据或配置
         * @param operationCode 操作编码，后续用于处理预览操作时定位或关联目标
         * @param request 本次请求，后续经校验后用于处理预览操作
         * @return 处理后的预览操作结果，供调用方继续处理
         */
        public Object previewOperation(
                        String id,
                        String operationCode,
                        UiExtensionExecuteRequest request) {
                UiExtensionDefinition definition = requireExecutableDefinition(
                                id, operationCode);
                UiExtensionDefinition operationDefinition = resolveOperationDefinition(definition, operationCode);
                if (request != null) {
                        request.setOperationCode(blankToNull(operationCode));
                }
                requireUsage(request == null ? null : request.getUsage());
                UiDataSourceExecutionAuthorization authorization = executionAccessService.authorizeManagementPreview(
                                operationDefinition,
                                request);
                requireOperationContext(
                                operationDefinition,
                                authorization.configType());
                return executeAuthorized(
                                operationDefinition,
                                request,
                                authorization);
        }

        /**
         * 为关联内容“使用真实数据测试”执行当前接口定义中的只读解析操作。
         *
         * <p>操作解析、READ/失败即终止策略校验和执行使用同一个内存定义，
         * 避免先通过操作目录校验、随后定义被改为 WRITE 或回退策略的竞态。
         * 此入口仍走管理预览鉴权，且只接受关联内容专用 usage。</p>
         *
         * @param id 目标记录 ID，后续用于定位具体数据或配置
         * @param operationCode 操作编码，后续用于处理预览关联内容读取操作时定位或关联目标
         * @param request 本次请求，后续经校验后用于处理预览关联内容读取操作
         * @return 处理后的预览关联内容读取操作结果，供调用方继续处理
         */
        public Object previewRelatedContentReadOperation(
                        String id,
                        String operationCode,
                        UiExtensionExecuteRequest request) {
                if (request == null
                                || !UiDataSourceUsages.RELATED_CONTENT_RESOLVE.equals(
                                                normalize(request.getUsage()))) {
                        throw new IllegalArgumentException(
                                        "关联内容真实数据测试必须使用专用解析位置");
                }
                UiExtensionDefinition operationDefinition =
                                resolveOperationDefinition(
                                                requireExecutableDefinition(
                                                                id,
                                                                operationCode),
                                                operationCode);
                requirePinnedReadFailurePolicy(operationDefinition);
                request.setOperationCode(blankToNull(operationCode));
                UiDataSourceExecutionAuthorization authorization =
                                executionAccessService.authorizeManagementPreview(
                                                operationDefinition,
                                                request);
                requireOperationContext(
                                operationDefinition,
                                authorization.configType());
                return executeAuthorized(
                                operationDefinition,
                                request,
                                authorization);
        }

        /**
         * 固定一条接口扩展的完整可执行定义。
         *
         * <p>新快照使用 extension/interface 命名并保存配置、Schema、执行策略和
         * Provider 内部路由，运行时因此无需回读可变定义。</p>
         *
         * @param extensionId 接口扩展 ID
         * @return 规范 JSON 文档及 SHA-256
         */
        public PublishedOperationSnapshot freezeExtension(
                        String extensionId) {
                return freezeDefinition(requireExecutableDefinition(
                                extensionId));
        }

        /**
         * 兼容不可变历史引用的钉版入口。
         *
         * @param id 当前 extensionId 或迁移前 serviceId
         * @param operationCode 迁移前操作编码；当前调用应使用
         * {@link #freezeExtension(String)}
         * @return 处理后的{@code freeze}操作结果，供调用方继续处理
         */
        public PublishedOperationSnapshot freezeOperation(
                        String id,
                        String operationCode) {
                UiExtensionDefinition resolved = resolveOperationDefinition(
                                requireExecutableDefinition(id, operationCode),
                                operationCode);
                return freezeDefinition(resolved);
        }

        /**
         * 处理{@code freeze}定义，并将结果传给后续步骤。
         *
         * @param resolved 已解析，作为 {@code snapshot.put} 的输入影响后续处理
         * @return 处理后的{@code freeze}定义结果，供调用方继续处理
         */
        private PublishedOperationSnapshot freezeDefinition(
                        UiExtensionDefinition resolved) {
                Map<String, Object> snapshot = new LinkedHashMap<>();
                snapshot.put("schemaVersion", 4);
                snapshot.put("extensionType", "INTERFACE");
                snapshot.put("extensionId", resolved.getId());
                snapshot.put("extensionKey", resolved.getExtensionKey());
                snapshot.put("displayName", resolved.getDisplayName());
                snapshot.put("implementationType", normalize(
                                resolved.getImplementationType()));
                snapshot.put("providerCode", resolved.getProviderCode());
                if ("REGISTERED_PROVIDER".equals(
                                normalize(resolved.getImplementationType()))) {
                        ProviderIdentity identity = currentProviderIdentity(
                                        resolved);
                        snapshot.put("providerVersion", identity.version());
                        snapshot.put(
                                        "providerArtifactDigest",
                                        identity.artifactDigest());
                }
                snapshot.put("scopeType", normalize(resolved.getScopeType()));
                snapshot.put("scopeId", resolved.getScopeId());
                snapshot.put("scopeEntityIds", resolved.getScopeEntityIds());
                snapshot.put("extensionRevision", resolved.getRevision());
                snapshot.put("providerOperationCode",
                                resolved.getProviderOperationCode());
                snapshot.put("interfaceContextType",
                                resolved.getInterfaceContextType());
                snapshot.put("interfaceKind", resolved.getInterfaceKind());
                snapshot.put("implementationConfigDocument", canonicalDocument(
                                resolved.getImplementationConfigDocument(),
                                "接口扩展配置"));
                snapshot.put("executionPolicyDocument", canonicalDocument(
                                resolved.getExecutionPolicyDocument(),
                                "接口扩展执行策略"));
                snapshot.put("inputSchemaDocument", canonicalDocument(
                                resolved.getInputSchemaDocument(),
                                "接口扩展输入 Schema"));
                snapshot.put("outputSchemaDocument", canonicalDocument(
                                resolved.getOutputSchemaDocument(),
                                "接口扩展输出 Schema"));
                String document = codec.canonicalize(
                                codec.write(snapshot, "接口扩展发布快照"),
                                "接口扩展发布快照");
                return new PublishedOperationSnapshot(
                                resolved.getId(),
                                resolved.getExtensionKey(),
                                resolved.getRevision(),
                                resolved.getProviderOperationCode(),
                                document,
                                sha256(document));
        }

        /**
         * 从宿主快照执行固定接口。当前接口扩展被修改或重新发布时，
         * 旧宿主仍使用这份定义；快照或哈希不完整则直接 fail-closed。
         *
         * @param snapshotDocument 快照文档，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param expectedHash 预期哈希，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param request 本次请求，后续经校验后用于执行固定操作
         * @return 执行后的固定操作结果，供调用方继续处理
         */
        public Object executePinnedOperation(
                        String snapshotDocument,
                        String expectedHash,
                        UiExtensionExecuteRequest request) {
                UiExtensionDefinition definition = readPinnedOperation(
                                snapshotDocument,
                                expectedHash);
                requirePinnedReadFailurePolicy(definition);
                requirePinnedProviderAvailable(definition);
                if (request != null) {
                        request.setOperationCode(
                                        definition.getOperationCode());
                }
                requireUsage(request == null ? null : request.getUsage());
                UiDataSourceExecutionAuthorization authorization =
                                executionAccessService.authorizePublished(
                                                definition,
                                                request);
                requireOperationContext(
                                definition,
                                authorization.configType());
                return executeAuthorized(
                                definition,
                                request,
                                authorization);
        }

        /**
         * 从同一次表单按钮事件解析出的可信宿主快照执行固定 READ 操作。
         *
         * <p>该入口不会再次解析 ACTIVE/历史基础发布，因此批准热修复和并发版本
         * 切换都不会改变本次请求的绑定身份。宿主快照、接口快照各自独立验哈希，
         * 并继续执行当前用户 DataScope。</p>
         *
         * @param snapshotDocument 钉版接口定义文档
         * @param expectedHash 钉版接口定义哈希
         * @param request 服务端构造的表单按钮操作请求
         * @param resolvedHostSnapshot 同一次事件解析得到的有效表单快照
         * @param expectedHostHash 有效表单快照的可信内容哈希
         * @return Provider 的已校验结果
         */
        public Object executePinnedOperation(
                        String snapshotDocument,
                        String expectedHash,
                        UiExtensionExecuteRequest request,
                        Map<String, Object> resolvedHostSnapshot,
                        String expectedHostHash) {
                UiExtensionDefinition definition = readPinnedOperation(
                                snapshotDocument,
                                expectedHash);
                requirePinnedReadFailurePolicy(definition);
                requirePinnedProviderAvailable(definition);
                if (request != null) {
                        request.setOperationCode(
                                        definition.getOperationCode());
                }
                requireUsage(request == null ? null : request.getUsage());
                UiDataSourceExecutionAuthorization authorization =
                                executionAccessService
                                                .authorizeResolvedFormButton(
                                                                definition,
                                                                request,
                                                                resolvedHostSnapshot,
                                                                expectedHostHash);
                requireOperationContext(
                                definition,
                                authorization.configType());
                return executeAuthorized(
                                definition,
                                request,
                                authorization);
        }

        /**
         * 校验关联内容宿主快照中的钉版读操作，不回读当前接口定义。
         *
         * @param snapshotDocument 快照文档，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param expectedHash 预期哈希，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param serviceId 服务ID，后续用于校验固定读取操作时定位或关联目标
         * @param sourceCode 来源编码，后续用于校验固定读取操作时定位或关联目标
         * @param serviceRevision 服务修订版本，供本方法校验固定读取操作时使用
         * @param operationCode 操作编码，后续用于校验固定读取操作时定位或关联目标
         * @param ownerType 归属方类型标识，决定后续固定读取操作采用的处理分支
         */
        public void validatePinnedReadOperation(
                        String snapshotDocument,
                        String expectedHash,
                        String serviceId,
                        String sourceCode,
                        Integer serviceRevision,
                        String operationCode,
                        String ownerType) {
                UiExtensionDefinition definition = readPinnedOperation(
                                snapshotDocument,
                                expectedHash);
                if (!Objects.equals(serviceId, definition.getId())
                                || !Objects.equals(
                                                sourceCode,
                                                definition.getSourceCode())
                                || !Objects.equals(
                                                serviceRevision,
                                                definition.getRevision())
                                || !Objects.equals(
                                                operationCode,
                                                definition.getOperationCode())) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_IDENTITY_CONFLICT",
                                        "已发布接口快照与历史绑定身份不一致");
                }
                requirePinnedReadFailurePolicy(definition);
                requirePinnedProviderAvailable(definition);
                if (!normalize(ownerType).equals(normalize(
                                                definition
                                                        .getOperationContextType()))) {
                        throw new BusinessForbiddenException(
                                        "UI_INTERFACE_PINNED_OPERATION_FORBIDDEN",
                                        "关联内容只允许当前宿主上下文的钉版 READ 操作");
                }
        }

        /**
         * 校验新版宿主快照中以 {@code extensionId} 标识的钉版读接口。
         *
         * <p>Provider 路由已包含在独立验哈希的可执行快照中，不再要求
         * 宿主配置重复保存 operationCode，从而保持“一条扩展=一个接口”。</p>
         *
         * @param snapshotDocument 快照文档，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param expectedHash 预期哈希，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param extensionId 扩展ID，后续用于校验固定读取扩展时定位或关联目标
         * @param extensionKey 扩展键，后续用于授权校验、关联或幂等去重
         * @param extensionRevision 扩展修订版本，供本方法校验固定读取扩展时使用
         * @param ownerType 归属方类型标识，决定后续固定读取扩展采用的处理分支
         */
        public void validatePinnedReadExtension(
                        String snapshotDocument,
                        String expectedHash,
                        String extensionId,
                        String extensionKey,
                        Integer extensionRevision,
                        String ownerType) {
                UiExtensionDefinition definition = readPinnedOperation(
                                snapshotDocument,
                                expectedHash);
                if (!Objects.equals(extensionId, definition.getId())
                                || !Objects.equals(
                                                extensionKey,
                                                definition.getSourceCode())
                                || !Objects.equals(
                                                extensionRevision,
                                                definition.getRevision())) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_IDENTITY_CONFLICT",
                                        "已发布接口快照与扩展标识或修订号不一致");
                }
                requirePinnedReadFailurePolicy(definition);
                requirePinnedProviderAvailable(definition);
                if (!normalize(ownerType).equals(normalize(
                                definition.getOperationContextType()))) {
                        throw new BusinessForbiddenException(
                                        "UI_INTERFACE_PINNED_OPERATION_FORBIDDEN",
                                        "当前宿主不允许执行该钉版 READ 接口");
                }
        }

        /**
         * 校验 extensionId 引用的关联动作接口是否可安全发布。
         *
         * @param extensionId 扩展ID，后续用于校验动作扩展时定位或关联目标
         * @param ownerType 归属方类型标识，决定后续动作扩展采用的处理分支
         * @return 校验后的动作扩展结果，供调用方继续处理
         */
        public ActionOperationDescriptor validateActionExtension(
                        String extensionId,
                        String ownerType) {
                UiExtensionDefinition definition = requireExecutableDefinition(
                                extensionId);
                requireActionOperation(definition, ownerType);
                return descriptor(definition);
        }

        /**
         * 校验历史关联动作引用。
         *
         * <p>仅用于读取 {@code serviceId + operationCode} 的旧配置；新草稿应调用
         * {@link #validateActionExtension(String, String)}。</p>
         *
         * @param serviceId 服务ID，后续用于校验动作操作时定位或关联目标
         * @param operationCode 操作编码，后续用于校验动作操作时定位或关联目标
         * @param ownerType 归属方类型标识，决定后续动作操作采用的处理分支
         * @return 校验后的动作操作结果，供调用方继续处理
         */
        public ActionOperationDescriptor validateActionOperation(
                        String serviceId,
                        String operationCode,
                        String ownerType) {
                UiExtensionDefinition definition = resolveOperationDefinition(
                                requireExecutableDefinition(
                                                serviceId, operationCode),
                                operationCode);
                requireActionOperation(definition, ownerType);
                return descriptor(definition);
        }

        /**
         * 固定 extensionId 引用且已通过动作治理校验的接口。
         *
         * @param extensionId 扩展ID，后续用于处理{@code freeze}动作扩展时定位或关联目标
         * @return 处理后的{@code freeze}动作扩展结果，供调用方继续处理
         */
        public PublishedOperationSnapshot freezeActionExtension(
                        String extensionId) {
                UiExtensionDefinition definition = requireExecutableDefinition(
                                extensionId);
                requireActionOperation(definition, null);
                return freezeDefinition(definition);
        }

        /**
         * 固定历史动作接口引用；新草稿应调用
         * {@link #freezeActionExtension(String)}。
         *
         * @param serviceId 服务ID，后续用于处理{@code freeze}动作操作时定位或关联目标
         * @param operationCode 操作编码，后续用于处理{@code freeze}动作操作时定位或关联目标
         * @return 处理后的{@code freeze}动作操作结果，供调用方继续处理
         */
        public PublishedOperationSnapshot freezeActionOperation(
                        String serviceId,
                        String operationCode) {
                UiExtensionDefinition definition = resolveOperationDefinition(
                                requireExecutableDefinition(
                                                serviceId, operationCode),
                                operationCode);
                requireActionOperation(definition, null);
                return freezeOperation(serviceId, operationCode);
        }

        /**
         * 校验宿主发布快照内动作绑定的身份、上下文和执行类型。
         *
         * @param snapshotDocument 快照文档，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param expectedHash 预期哈希，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param serviceId 服务ID，后续用于校验固定动作操作时定位或关联目标
         * @param sourceCode 来源编码，后续用于校验固定动作操作时定位或关联目标
         * @param serviceRevision 服务修订版本，供本方法校验固定动作操作时使用
         * @param operationCode 操作编码，后续用于校验固定动作操作时定位或关联目标
         * @param ownerType 归属方类型标识，决定后续固定动作操作采用的处理分支
         * @return 校验后的固定动作操作结果，供调用方继续处理
         */
        public ActionOperationDescriptor validatePinnedActionOperation(
                        String snapshotDocument,
                        String expectedHash,
                        String serviceId,
                        String sourceCode,
                        Integer serviceRevision,
                        String operationCode,
                        String ownerType) {
                UiExtensionDefinition definition = readPinnedOperation(
                                snapshotDocument, expectedHash);
                requirePinnedIdentity(
                                definition,
                                serviceId,
                                sourceCode,
                                serviceRevision,
                                operationCode);
                requireActionOperation(definition, ownerType);
                requirePinnedProviderAvailable(definition);
                return descriptor(definition);
        }

        /**
         * 校验只保存 extensionId 的新版关联动作钉版引用。
         *
         * @param snapshotDocument 快照文档，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param expectedHash 预期哈希，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param extensionId 扩展ID，后续用于校验固定动作扩展时定位或关联目标
         * @param extensionKey 扩展键，后续用于授权校验、关联或幂等去重
         * @param extensionRevision 扩展修订版本，供本方法校验固定动作扩展时使用
         * @param ownerType 归属方类型标识，决定后续固定动作扩展采用的处理分支
         * @return 校验后的固定动作扩展结果，供调用方继续处理
         */
        public ActionOperationDescriptor validatePinnedActionExtension(
                        String snapshotDocument,
                        String expectedHash,
                        String extensionId,
                        String extensionKey,
                        Integer extensionRevision,
                        String ownerType) {
                UiExtensionDefinition definition = readPinnedOperation(
                                snapshotDocument, expectedHash);
                if (!Objects.equals(extensionId, definition.getId())
                                || !Objects.equals(
                                                extensionKey,
                                                definition.getSourceCode())
                                || !Objects.equals(
                                                extensionRevision,
                                                definition.getRevision())) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_IDENTITY_CONFLICT",
                                        "已发布动作接口快照与扩展标识或修订号不一致");
                }
                requireActionOperation(definition, ownerType);
                requirePinnedProviderAvailable(definition);
                return descriptor(definition);
        }

        /**
         * 从宿主发布快照生成本地 WRITE 的强类型计划。
         *
         * <p>此方法只负责验证钉版绑定、Schema 和调用上下文并调用计划 Provider；
         * 不执行实体写入。调用方必须再通过平台权限和 TrustedEntityRecordMutationPort。</p>
         *
         * @param snapshotDocument 快照文档，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param expectedHash 预期哈希，作为 {@code readPinnedOperation} 的输入影响后续处理
         * @param request 本次请求，后续经校验后用于处理方案固定动作操作
         * @return 处理后的方案固定动作操作结果，供调用方继续处理
         */
        public UiActionCommandPlan planPinnedActionOperation(
                        String snapshotDocument,
                        String expectedHash,
                        UiExtensionExecuteRequest request) {
                UiExtensionDefinition definition = readPinnedOperation(
                                snapshotDocument, expectedHash);
                requireActionOperation(
                                definition,
                                request == null ? null : request.getConfigType());
                if (!"WRITE".equals(normalize(definition.getOperationKind()))) {
                        throw new BusinessForbiddenException(
                                        "UI_INTERFACE_ACTION_KIND_INVALID",
                                        "当前接口不是本地受控写入接口");
                }
                if (request != null) {
                        request.setOperationCode(definition.getOperationCode());
                }
                requireUsage(request == null ? null : request.getUsage());
                UiDataSourceExecutionAuthorization authorization =
                                executionAccessService.authorizePublished(
                                                definition, request);
                requireOperationContext(
                                definition, authorization.configType());
                if (!authorization.dataScopePlan().allowed()) {
                        throw new BusinessForbiddenException(
                                        "UI_DATA_SOURCE_DATA_SCOPE_DENIED",
                                        "当前用户的数据权限计划拒绝执行该本地动作");
                }
                Map<String, Object> input = request == null
                                || request.getInput() == null
                                ? Map.of() : request.getInput();
                Map<String, Object> inputSchema = read(
                                definition.getOperationInputSchemaDocument(),
                                "接口输入Schema");
                definitionValidator.validateSchemaDefinition(
                                inputSchema, "数据源输入Schema");
                definitionValidator.validateSchemaValue(
                                inputSchema, input, "数据源输入");
                UiActionCommandPlanProvider provider = actionPlanProvider(
                                definition,
                                true);
                UiInvocationContext context = invocationContextFactory.create(
                                definition, authorization, request);
                UiActionCommandPlan plan = provider.plan(
                                context,
                                Collections.unmodifiableMap(read(
                                                definition.getConfigDocument(),
                                                "接口扩展配置")),
                                Collections.unmodifiableMap(
                                                new LinkedHashMap<>(input)));
                if (plan == null) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_ACTION_PLAN_EMPTY",
                                        "本地受控写入 Provider 未返回命令计划");
                }
                Map<String, Object> outputSchema = read(
                                definition.getOperationOutputSchemaDocument(),
                                "接口输出Schema");
                definitionValidator.validateSchemaDefinition(
                                outputSchema, "数据源输出Schema");
                definitionValidator.validateSchemaValue(
                                outputSchema, plan.result(), "数据源输出");
                return plan;
        }

        /**
         * 校验并获取固定身份；不满足约束时阻止后续处理。
         *
         * @param definition 定义，供本方法校验并获取固定身份时使用
         * @param serviceId 服务ID，后续用于校验并获取固定身份时定位或关联目标
         * @param sourceCode 来源编码，后续用于校验并获取固定身份时定位或关联目标
         * @param serviceRevision 服务修订版本，供本方法校验并获取固定身份时使用
         * @param operationCode 操作编码，后续用于校验并获取固定身份时定位或关联目标
         * @throws BusinessConflictException 目标状态已被其他操作改变时抛出
         */
        private void requirePinnedIdentity(
                        UiExtensionDefinition definition,
                        String serviceId,
                        String sourceCode,
                        Integer serviceRevision,
                        String operationCode) {
                if (!Objects.equals(serviceId, definition.getId())
                                || !Objects.equals(sourceCode, definition.getSourceCode())
                                || !Objects.equals(serviceRevision, definition.getRevision())
                                || !Objects.equals(operationCode,
                                                definition.getOperationCode())) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_IDENTITY_CONFLICT",
                                        "已发布接口快照与历史绑定身份不一致");
                }
        }

        /**
         * 发布时选择当前最高版本 Provider，并把版本与制品摘要写入宿主快照。
         * 同一编码和版本若出现不同摘要会直接失败，避免依赖注入顺序决定行为。
         *
         * @param definition 定义，作为 {@code actionPlanProvider} 的输入影响后续处理
         * @return 处理后的当前提供者身份结果，供调用方继续处理
         */
        private ProviderIdentity currentProviderIdentity(
                        UiExtensionDefinition definition) {
                if ("WRITE".equals(normalize(
                                definition.getOperationKind()))) {
                        UiActionCommandPlanProvider provider =
                                        actionPlanProvider(definition, false);
                        return new ProviderIdentity(
                                        providerVersion(provider),
                                        providerDigest(provider));
                }
                UiDataSourceProvider provider = dataSourceProvider(
                                definition, false);
                return new ProviderIdentity(
                                providerVersion(provider),
                                providerDigest(provider));
        }

        /**
         * 已钉版定义必须命中精确 Provider；schema v1 仅保留兼容选择最新版。
         *
         * @param definition 定义，作为 {@code actionPlanProvider} 的输入影响后续处理
         */
        private void requirePinnedProviderAvailable(
                        UiExtensionDefinition definition) {
                if (!"REGISTERED_PROVIDER".equals(normalize(
                                definition.getSourceType()))) {
                        return;
                }
                boolean pinned = definition.getProviderVersion() != null;
                if ("WRITE".equals(normalize(
                                definition.getOperationKind()))) {
                        actionPlanProvider(definition, pinned);
                } else {
                        dataSourceProvider(definition, pinned);
                }
        }

        /**
         * 处理数据来源提供者，并将结果传给后续步骤。
         *
         * @param definition 定义，作为 {@code equals} 的输入影响后续处理
         * @param requirePinnedIdentity {@code require}固定身份，作为 {@code pinnedProviderMissing} 的输入影响后续处理
         * @return 处理后的数据来源提供者结果，供调用方继续处理
         */
        private UiDataSourceProvider dataSourceProvider(
                        UiExtensionDefinition definition,
                        boolean requirePinnedIdentity) {
                UiDataSourceProvider selected = null;
                for (UiDataSourceProvider provider : providers) {
                        if (provider == null || !sameProviderCode(
                                        provider.getCode(),
                                        definition.getProviderCode())) {
                                continue;
                        }
                        int version = providerVersion(provider);
                        String digest = providerDigest(provider);
                        if (requirePinnedIdentity) {
                                if (Objects.equals(
                                                definition.getProviderVersion(), version)
                                                && Objects.equals(
                                                definition.getProviderArtifactDigest(),
                                                digest)) {
                                        return provider;
                                }
                                continue;
                        }
                        selected = preferLatest(
                                        definition.getProviderCode(),
                                        selected,
                                        provider);
                }
                if (selected != null) {
                        return selected;
                }
                throw pinnedProviderMissing(
                                definition,
                                requirePinnedIdentity,
                                "数据源 Provider");
        }

        /**
         * 处理动作方案提供者，并将结果传给后续步骤。
         *
         * @param definition 定义，作为 {@code equals} 的输入影响后续处理
         * @param requirePinnedIdentity {@code require}固定身份，作为 {@code pinnedProviderMissing} 的输入影响后续处理
         * @return 处理后的动作方案提供者结果，供调用方继续处理
         */
        private UiActionCommandPlanProvider actionPlanProvider(
                        UiExtensionDefinition definition,
                        boolean requirePinnedIdentity) {
                UiActionCommandPlanProvider selected = null;
                for (UiActionCommandPlanProvider provider
                                : actionCommandPlanProviders) {
                        if (provider == null || !sameProviderCode(
                                        provider.getCode(),
                                        definition.getProviderCode())) {
                                continue;
                        }
                        int version = providerVersion(provider);
                        String digest = providerDigest(provider);
                        if (requirePinnedIdentity) {
                                if (Objects.equals(
                                                definition.getProviderVersion(), version)
                                                && Objects.equals(
                                                definition.getProviderArtifactDigest(),
                                                digest)) {
                                        return provider;
                                }
                                continue;
                        }
                        selected = preferLatestAction(
                                        definition.getProviderCode(),
                                        selected,
                                        provider);
                }
                if (selected != null) {
                        return selected;
                }
                throw pinnedProviderMissing(
                                definition,
                                requirePinnedIdentity,
                                "本地受控写入 Provider");
        }

        /**
         * 优先选择最新；结果供调用方的后续步骤使用。
         *
         * @param code 编码，后续用于优先选择最新时定位或关联目标
         * @param current 当前，作为 {@code providerDigest} 的输入影响后续处理
         * @param candidate 候选人，后续用于判断有效期或展示该事件的发生时间
         * @return 优先选择后的最新结果，供调用方继续处理
         */
        private UiDataSourceProvider preferLatest(
                        String code,
                        UiDataSourceProvider current,
                        UiDataSourceProvider candidate) {
                if (current == null
                                || providerVersion(candidate)
                                > providerVersion(current)) {
                        return candidate;
                }
                if (providerVersion(candidate) == providerVersion(current)
                                && !Objects.equals(
                                providerDigest(candidate),
                                providerDigest(current))) {
                        throw ambiguousProvider(code, providerVersion(candidate));
                }
                return current;
        }

        /**
         * 优先选择最新动作；结果供调用方的后续步骤使用。
         *
         * @param code 编码，后续用于优先选择最新动作时定位或关联目标
         * @param current 当前，作为 {@code providerDigest} 的输入影响后续处理
         * @param candidate 候选人，后续用于判断有效期或展示该事件的发生时间
         * @return 优先选择后的最新动作结果，供调用方继续处理
         */
        private UiActionCommandPlanProvider preferLatestAction(
                        String code,
                        UiActionCommandPlanProvider current,
                        UiActionCommandPlanProvider candidate) {
                if (current == null
                                || providerVersion(candidate)
                                > providerVersion(current)) {
                        return candidate;
                }
                if (providerVersion(candidate) == providerVersion(current)
                                && !Objects.equals(
                                providerDigest(candidate),
                                providerDigest(current))) {
                        throw ambiguousProvider(code, providerVersion(candidate));
                }
                return current;
        }

        /**
         * 处理提供者版本，并将结果传给后续步骤。
         *
         * @param provider 提供者，作为 {@code invalidProviderIdentity} 的输入影响后续处理
         * @return 处理后的提供者版本结果，供调用方继续处理
         */
        private int providerVersion(UiDataSourceProvider provider) {
                int version = provider.getVersion();
                if (version < 1) {
                        throw invalidProviderIdentity(provider.getCode());
                }
                return version;
        }

        /**
         * 处理提供者版本，并将结果传给后续步骤。
         *
         * @param provider 提供者，作为 {@code invalidProviderIdentity} 的输入影响后续处理
         * @return 处理后的提供者版本结果，供调用方继续处理
         */
        private int providerVersion(UiActionCommandPlanProvider provider) {
                int version = provider.getVersion();
                if (version < 1) {
                        throw invalidProviderIdentity(provider.getCode());
                }
                return version;
        }

        /**
         * 生成提供者摘要文本，供后续匹配或展示。
         *
         * @param provider 提供者，作为 {@code normalizeDigest} 的输入影响后续处理
         * @return 处理后的提供者摘要文本，供调用方比较或展示
         */
        private String providerDigest(UiDataSourceProvider provider) {
                String digest = normalizeDigest(provider.getArtifactDigest());
                if (digest == null) {
                        throw invalidProviderIdentity(provider.getCode());
                }
                return digest;
        }

        /**
         * 生成提供者摘要文本，供后续匹配或展示。
         *
         * @param provider 提供者，作为 {@code normalizeDigest} 的输入影响后续处理
         * @return 处理后的提供者摘要文本，供调用方比较或展示
         */
        private String providerDigest(UiActionCommandPlanProvider provider) {
                String digest = normalizeDigest(provider.getArtifactDigest());
                if (digest == null) {
                        throw invalidProviderIdentity(provider.getCode());
                }
                return digest;
        }

        /**
         * 判断相同提供者编码条件是否成立，供调用方选择后续分支。
         *
         * @param left 左侧，供本方法处理相同提供者编码时使用
         * @param right 右侧，供本方法处理相同提供者编码时使用
         * @return 相同提供者编码条件成立时为 true，否则为 false
         */
        private boolean sameProviderCode(String left, String right) {
                return StringUtils.hasText(left)
                                && StringUtils.hasText(right)
                                && left.trim().equalsIgnoreCase(right.trim());
        }

        /**
         * 构造固定提供者缺失异常，供调用方区分失败原因。
         *
         * @param definition 定义，供本方法处理固定提供者缺失时使用
         * @param pinned 固定，供本方法处理固定提供者缺失时使用
         * @param label 标签，后续用于处理固定提供者缺失时匹配或展示
         * @return 处理后的固定提供者缺失结果，供调用方继续处理
         */
        private BusinessConflictException pinnedProviderMissing(
                        UiExtensionDefinition definition,
                        boolean pinned,
                        String label) {
                String identity = pinned
                                ? " v" + definition.getProviderVersion()
                                + " / " + definition.getProviderArtifactDigest()
                                : "";
                return new BusinessConflictException(
                                "UI_INTERFACE_PINNED_PROVIDER_MISSING",
                                label + " 未注册精确版本: "
                                                + definition.getProviderCode()
                                                + identity);
        }

        /**
         * 构造{@code ambiguous}提供者异常，供调用方区分失败原因。
         *
         * @param code 编码，后续用于处理{@code ambiguous}提供者时定位或关联目标
         * @param version 版本，供本方法处理{@code ambiguous}提供者时使用
         * @return 处理后的{@code ambiguous}提供者结果，供调用方继续处理
         */
        private BusinessConflictException ambiguousProvider(
                        String code,
                        int version) {
                return new BusinessConflictException(
                                "UI_INTERFACE_PROVIDER_IDENTITY_CONFLICT",
                                "同一 Provider 编码和版本注册了不同制品: "
                                                + code + " v" + version);
        }

        /**
         * 构造无效提供者身份异常，供调用方区分失败原因。
         *
         * @param code 编码，后续用于处理无效提供者身份时定位或关联目标
         * @return 处理后的无效提供者身份结果，供调用方继续处理
         */
        private BusinessConflictException invalidProviderIdentity(
                        String code) {
                return new BusinessConflictException(
                                "UI_INTERFACE_PROVIDER_IDENTITY_INVALID",
                                "Provider 必须声明正整数版本和 64 位制品摘要: "
                                                + code);
        }

        /**
         * 校验并获取动作操作；不满足约束时阻止后续处理。
         *
         * @param definition 定义，作为 {@code requirePinnedReadFailurePolicyValue} 的输入影响后续处理
         * @param ownerType 归属方类型标识，决定后续动作操作采用的处理分支
         */
        private void requireActionOperation(
                        UiExtensionDefinition definition,
                        String ownerType) {
                requirePinnedReadFailurePolicyValue(definition);
                if (StringUtils.hasText(ownerType)
                                && !normalize(ownerType).equals(normalize(
                                definition.getOperationContextType()))) {
                        throw new BusinessForbiddenException(
                                        "UI_INTERFACE_PINNED_OPERATION_FORBIDDEN",
                                        "接口动作上下文必须与当前宿主一致");
                }
                String kind = normalize(definition.getOperationKind());
                if ("READ".equals(kind)) {
                        return;
                }
                if (!"WRITE".equals(kind)) {
                        throw new BusinessForbiddenException(
                                        "UI_INTERFACE_ACTION_KIND_INVALID",
                                        "接口动作类型只支持 READ 或 WRITE");
                }
                if (!"REGISTERED_PROVIDER".equals(normalize(
                                definition.getSourceType()))
                                || actionCommandPlanProviders.stream().noneMatch(
                                item -> item.getCode().equalsIgnoreCase(
                                                definition.getProviderCode()))) {
                        throw new BusinessForbiddenException(
                                        "UI_INTERFACE_LOCAL_WRITE_PLAN_REQUIRED",
                                        "本地写入必须使用已注册的受控命令计划 Provider，不能直接执行普通接口写操作");
                }
        }

        /**
         * 校验并获取固定读取失败策略值；不满足约束时阻止后续处理。
         *
         * @param definition 定义，作为 {@code read} 的输入影响后续处理
         */
        private void requirePinnedReadFailurePolicyValue(
                        UiExtensionDefinition definition) {
                Map<String, Object> policy = read(
                                definition.getExecutionPolicyDocument(),
                                "已发布接口策略");
                if (!"FAIL".equals(normalize(text(
                                policy.getOrDefault("failurePolicy", "FAIL"))))) {
                        throw new BusinessForbiddenException(
                                        "UI_INTERFACE_PINNED_FALLBACK_FORBIDDEN",
                                        "关联内容接口必须使用失败即终止策略");
                }
        }

        /**
         * 处理描述，并将结果传给后续步骤。
         *
         * @param definition 定义，作为 {@code ActionOperationDescriptor} 的输入影响后续处理
         * @return 处理后的描述结果，供调用方继续处理
         */
        private ActionOperationDescriptor descriptor(
                        UiExtensionDefinition definition) {
                return new ActionOperationDescriptor(
                                definition.getId(),
                                definition.getSourceCode(),
                                definition.getRevision(),
                                definition.getOperationCode(),
                                normalize(definition.getOperationKind()),
                                normalize(definition.getSourceType()),
                                definition.getProviderCode(),
                                normalize(definition.getOperationContextType()));
        }

        /**
         * 校验并获取固定读取失败策略；不满足约束时阻止后续处理。
         *
         * @param definition 定义，作为 {@code requirePinnedReadFailurePolicyValue} 的输入影响后续处理
         */
        private void requirePinnedReadFailurePolicy(
                        UiExtensionDefinition definition) {
                if (!"READ".equals(normalize(
                                definition.getOperationKind()))) {
                        throw new BusinessForbiddenException(
                                        "UI_INTERFACE_PINNED_OPERATION_FORBIDDEN",
                                        "关联内容只允许执行钉版 READ 操作");
                }
                requirePinnedReadFailurePolicyValue(definition);
        }

        /**
         * 读取固定操作；查询结果供调用方展示或继续处理。
         *
         * @param snapshotDocument 快照文档，作为 {@code codec.canonicalize} 的输入影响后续处理
         * @param expectedHash 预期哈希，供本方法读取固定操作时使用
         * @return 读取后的固定操作结果，供调用方继续处理
         * @throws BusinessConflictException 目标状态已被其他操作改变时抛出
         */
        private UiExtensionDefinition readPinnedOperation(
                        String snapshotDocument,
                        String expectedHash) {
                if (!StringUtils.hasText(snapshotDocument)
                                || !StringUtils.hasText(expectedHash)) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_SNAPSHOT_REQUIRED",
                                        "已发布接口缺少不可变快照或哈希");
                }
                String canonical = codec.canonicalize(
                                snapshotDocument,
                                "已发布接口快照");
                if (!constantTimeEquals(
                                expectedHash.trim().toLowerCase(Locale.ROOT),
                                sha256(canonical))) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_SNAPSHOT_TAMPERED",
                                        "已发布接口快照完整性校验失败");
                }
                Map<String, Object> value = codec.readObject(
                                canonical,
                                "已发布接口快照");
                Set<String> legacyAllowed = Set.of(
                                "schemaVersion", "id", "sourceCode", "sourceName",
                                "sourceType", "providerCode", "providerVersion",
                                "providerArtifactDigest", "scopeType", "scopeId",
                                "revision", "operationCode", "operationContextType",
                                "operationKind", "configDocument",
                                "executionPolicyDocument", "inputSchemaDocument",
                                "outputSchemaDocument");
                Set<String> extensionAllowed = Set.of(
                                "schemaVersion", "extensionType", "extensionId",
                                "extensionKey", "displayName", "implementationType",
                                "providerCode", "providerVersion",
                                "providerArtifactDigest", "scopeType", "scopeId",
                                "scopeEntityIds", "extensionRevision", "providerOperationCode",
                                "interfaceContextType", "interfaceKind",
                                "implementationConfigDocument",
                                "executionPolicyDocument", "inputSchemaDocument",
                                "outputSchemaDocument");
                int schemaVersion = integer(value.get("schemaVersion"), 0);
                boolean extensionSchema = schemaVersion >= 3;
                Set<String> allowed = extensionSchema
                                ? extensionAllowed : legacyAllowed;
                if (!allowed.containsAll(value.keySet())
                                || !Set.of(1, 2, 3, 4).contains(schemaVersion)
                                || (schemaVersion < 4 && value.containsKey("scopeEntityIds"))) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_SNAPSHOT_INVALID",
                                        "已发布接口快照版本或字段不受支持");
                }
                UiExtensionDefinition definition = new UiExtensionDefinition();
                if (extensionSchema
                                && !"INTERFACE".equals(normalize(
                                requiredSnapshotText(value,
                                                "extensionType")))) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_SNAPSHOT_INVALID",
                                        "已发布接口快照类型无效");
                }
                definition.setId(requiredSnapshotText(
                                value, extensionSchema
                                                ? "extensionId" : "id"));
                definition.setExtensionKey(requiredSnapshotText(
                                value, extensionSchema
                                                ? "extensionKey" : "sourceCode"));
                definition.setDisplayName(text(value.get(extensionSchema
                                ? "displayName" : "sourceName")));
                definition.setImplementationType(normalize(
                                requiredSnapshotText(value, extensionSchema
                                                ? "implementationType" : "sourceType")));
                if (!SOURCE_TYPES.contains(
                                definition.getImplementationType())) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_SNAPSHOT_INVALID",
                                        "已发布接口实现类型不受支持");
                }
                definition.setProviderCode(text(value.get("providerCode")));
                if (schemaVersion >= 2
                                && "REGISTERED_PROVIDER".equals(
                                definition.getImplementationType())) {
                        int providerVersion = integer(
                                        value.get("providerVersion"), 0);
                        String artifactDigest = normalizeDigest(text(
                                        value.get("providerArtifactDigest")));
                        if (providerVersion < 1 || artifactDigest == null) {
                                throw new BusinessConflictException(
                                                "UI_INTERFACE_PINNED_PROVIDER_IDENTITY_INVALID",
                                                "已发布接口缺少有效的 Provider 版本或制品摘要");
                        }
                        definition.setProviderVersion(providerVersion);
                        definition.setProviderArtifactDigest(artifactDigest);
                }
                definition.setScopeType(normalize(requiredSnapshotText(
                                value, "scopeType")));
                if (!SNAPSHOT_SCOPE_TYPES.contains(definition.getScopeType())) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_SNAPSHOT_INVALID",
                                        "已发布接口作用域不受支持");
                }
                definition.setScopeId(text(value.get("scopeId")));
                if (schemaVersion >= 4) {
                        // v4 显式冻结整个实体集合；旧版本继续使用原 scopeId，不能补入当前草稿范围。
                        if (!(value.get("scopeEntityIds") instanceof List<?> entityIds)) {
                                throw new BusinessConflictException("UI_INTERFACE_PINNED_SNAPSHOT_INVALID",
                                                "已发布接口缺少实体作用范围");
                        }
                        definition.setScopeEntityIds(UiExtensionDefinition.normalizeScopeEntityIds(entityIds));
                        if ("ENTITY".equals(definition.getScopeType())
                                        && definition.getScopeEntityIds().isEmpty()) {
                                throw new BusinessConflictException("UI_INTERFACE_PINNED_SNAPSHOT_INVALID",
                                                "已发布接口实体作用范围不能为空");
                        }
                }
                definition.setRevision(integer(value.get(extensionSchema
                                ? "extensionRevision" : "revision"), 0));
                if (definition.getRevision() < 1) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_SNAPSHOT_INVALID",
                                        "已发布接口修订号无效");
                }
                definition.setProviderOperationCode(requiredSnapshotText(
                                value, extensionSchema
                                                ? "providerOperationCode"
                                                : "operationCode"));
                definition.setInterfaceContextType(normalize(
                                requiredSnapshotText(value, extensionSchema
                                                ? "interfaceContextType"
                                                : "operationContextType")));
                if (!CONTEXT_TYPES.contains(
                                definition.getInterfaceContextType())) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_SNAPSHOT_INVALID",
                                        "已发布接口上下文不受支持");
                }
                definition.setInterfaceKind(normalize(requiredSnapshotText(
                                value, extensionSchema
                                                ? "interfaceKind"
                                                : "operationKind")));
                definition.setImplementationConfigDocument(
                                requiredJsonDocument(value, extensionSchema
                                                ? "implementationConfigDocument"
                                                : "configDocument"));
                definition.setExecutionPolicyDocument(requiredJsonDocument(
                                value, "executionPolicyDocument"));
                definition.setInputSchemaDocument(
                                requiredJsonDocument(
                                        value, "inputSchemaDocument"));
                definition.setOutputSchemaDocument(
                                requiredJsonDocument(
                                        value, "outputSchemaDocument"));
                definition.setExtensionType("INTERFACE");
                definition.setEnabled(true);
                definition.setDeleted(0);
                definitionValidator.validateNoForbiddenKeys(
                                read(definition.getImplementationConfigDocument(),
                                        "已发布接口扩展配置"),
                                "config");
                definitionValidator.validateExecutionPolicy(read(
                                definition.getExecutionPolicyDocument(),
                                "已发布接口扩展策略"));
                return definition;
        }

        /**
         * 生成必填快照文本文本，供后续匹配或展示。
         *
         * @param value 待处理必填快照文本的原始输入，结果供调用方继续使用
         * @param key 键，后续用于授权校验、关联或幂等去重
         * @return 处理后的必填快照文本文本，供调用方比较或展示
         * @throws BusinessConflictException 目标状态已被其他操作改变时抛出
         */
        private String requiredSnapshotText(
                        Map<String, Object> value,
                        String key) {
                String result = text(value.get(key));
                if (!StringUtils.hasText(result)) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_PINNED_SNAPSHOT_INVALID",
                                        "已发布接口快照缺少字段: " + key);
                }
                return result;
        }

        /**
         * 生成必填JSON文档文本，供后续匹配或展示。
         *
         * @param value 待处理必填JSON文档的原始输入，结果供调用方继续使用
         * @param key 键，后续用于授权校验、关联或幂等去重
         * @return 处理后的必填JSON文档文本，供调用方比较或展示
         */
        private String requiredJsonDocument(
                        Map<String, Object> value,
                        String key) {
                String document = text(value.get(key));
                if (!StringUtils.hasText(document)) {
                        // 空配置、策略或 Schema 在快照中也使用显式空对象，
                        // 避免“缺少”被解释成运行时默认值。
                        return "{}";
                }
                codec.readObject(document, "已发布接口 " + key);
                return codec.canonicalize(
                                document,
                                "已发布接口 " + key);
        }

        /**
         * 生成规范文档文本，供后续匹配或展示。
         *
         * @param document 文档，供本方法处理规范文档时使用
         * @param label 标签，后续用于处理规范文档时匹配或展示
         * @return 处理后的规范文档文本，供调用方比较或展示
         */
        private String canonicalDocument(String document, String label) {
                return StringUtils.hasText(document)
                                ? codec.canonicalize(document, label) : "{}";
        }

        /**
         * 校验并获取{@code executable}定义；不满足约束时阻止后续处理。
         *
         * @param id 目标记录 ID，后续用于定位具体数据或配置
         * @return 校验并获取后的{@code executable}定义结果，供调用方继续处理
         */
        private UiExtensionDefinition requireExecutableDefinition(String id) {
                return requireExecutableDefinition(id, null);
        }

        /**
         * 解析当前扩展 ID，或为不可变历史快照解析迁移前的 serviceId +
         * operationCode。新配置永远直接传 extensionId，不进入兼容查询。
         *
         * @param id 目标记录 ID，后续用于定位具体数据或配置
         * @param legacyOperationCode 旧版操作编码，后续用于校验并获取{@code executable}定义时定位或关联目标
         * @return 校验并获取后的{@code executable}定义结果，供调用方继续处理
         */
        UiExtensionDefinition requireExecutableDefinition(
                        String id,
                        String legacyOperationCode) {
                UiExtensionDefinition definition = resolveDefinitionReference(
                                id, legacyOperationCode);
                if (!Boolean.TRUE.equals(definition.getEnabled())) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_EXTENSION_NOT_EXECUTABLE",
                                        "接口扩展已停用");
                }
                return definition;
        }

        /**
         * 解析当前 extensionId 或历史 serviceId + operationCode，允许返回已停用定义。
         *
         * <p>仅供草稿回显和保存前规范化使用；真正执行必须继续调用
         * {@link #requireExecutableDefinition(String, String)} 检查 ACTIVE 状态。</p>
         *
         * @param id 目标记录 ID，后续用于定位具体数据或配置
         * @param legacyOperationCode 旧版操作编码，后续用于解析定义引用时定位或关联目标
         * @return 解析后的定义引用结果，供调用方继续处理
         */
        UiExtensionDefinition resolveDefinitionReference(
                        String id,
                        String legacyOperationCode) {
                UiExtensionDefinition definition = StringUtils.hasText(id)
                                ? mapper.selectById(id.trim()) : null;
                if ((definition == null
                                || !"INTERFACE".equals(normalize(
                                                definition.getExtensionType())))
                                && StringUtils.hasText(id)
                                && StringUtils.hasText(legacyOperationCode)) {
                        definition = mapper.selectOne(
                                        new LambdaQueryWrapper<UiExtensionDefinition>()
                                                        .eq(UiExtensionDefinition::getExtensionType,
                                                                        "INTERFACE")
                                                        .eq(UiExtensionDefinition::getLegacyServiceId,
                                                                        id.trim())
                                                        .eq(UiExtensionDefinition::getProviderOperationCode,
                                                                        legacyOperationCode.trim())
                                                        .eq(UiExtensionDefinition::getDeleted, 0));
                }
                if (definition == null
                                || !"INTERFACE".equals(normalize(
                                                definition.getExtensionType()))
                                || Integer.valueOf(1).equals(definition.getDeleted())) {
                        throw new BusinessConflictException(
                                        "UI_INTERFACE_EXTENSION_NOT_FOUND",
                                        "接口扩展不存在或已删除");
                }
                return definition;
        }

        /**
         * 执行已授权，并将结果传给后续步骤。
         *
         * @param definition 定义，作为 {@code read} 的输入影响后续处理
         * @param request 本次请求，后续经校验后用于执行已授权
         * @param authorization 授权，作为 {@code cacheKey} 的输入影响后续处理
         * @return 执行后的已授权结果，供调用方继续处理
         */
        private Object executeAuthorized(
                        UiExtensionDefinition definition,
                        UiExtensionExecuteRequest request,
                        UiDataSourceExecutionAuthorization authorization) {
                // 只读流程上下文不能通过字段事件或通用绑定接口变为写能力。
                if (request != null && request.isServerReadOnly() && "WRITE".equals(normalize(definition.getInterfaceKind()))) {
                        throw new BusinessForbiddenException("PROCESS_FORM_READ_ONLY", "流程查看页面不能执行写接口");
                }
                if (request != null && UiDataSourceUsages.FORM_CLOSE.equals(request.getUsage())
                                && "WRITE".equals(normalize(definition.getInterfaceKind()))
                                && !"approve".equals(request.getServerFormMode())) {
                        // 关闭查看窗口只需要读取权限，实际执行写接口时还要校验相应的实体写权限。
                        EntityPermissionAction action = StringUtils.hasText(request.getServerRecordId())
                                        ? EntityPermissionAction.UPDATE : EntityPermissionAction.CREATE;
                        if (!com.workflow.admin.authorization.application.PermissionUtil.hasPermission(action.permissionCode(authorization.entityCode()))) {
                                throw new BusinessForbiddenException("FORM_CLOSE_WRITE_FORBIDDEN", "关闭表单事件缺少实体写入权限");
                        }
                }
                // 字段选项可能在挂载、逐级展开和只读回显时自动请求；接口定义发布后变更
                // 也不能把这些读取转换成写操作，必须在实际调用当前 Provider 前重新检查。
                if (request != null && UiDataSourceUsages.FIELD_OPTIONS.equals(normalize(request.getUsage()))
                                && !"READ".equals(normalize(definition.getInterfaceKind()))) {
                        throw new BusinessForbiddenException("FIELD_OPTIONS_READ_REQUIRED", "字段选项接口必须为 READ");
                }
                // 状态名称来自实体配置。业务记录范围拒绝时按实体元数据权限校验，每次命中缓存前也要校验。
                if (isEntityStatusFieldOptions(definition, authorization) && !authorization.dataScopePlan().allowed()) {
                        executionAccessService.requireEntityMetadataAccess(authorization.entityCode());
                }
                // 面板挂载和回显会自动执行；发布时校验之外，在真正调用 Provider 前再次限制为读取。
                if (request != null && UiDataSourceUsages.FIELD_PICKER_USAGES.contains(normalize(request.getUsage()))) {
                        if (!"READ".equals(normalize(definition.getInterfaceKind()))) {
                                throw new BusinessForbiddenException("FIELD_PICKER_READ_REQUIRED", "数据选择器接口必须为 READ");
                        }
                        com.workflow.entity.ui.application.validation.DataPickerConfigurationPolicy.validateRequest(
                                normalize(request.getUsage()), request.getInput());
                }

                // 与实际执行共用当前内存定义，堵住导入资格检查之后 READ 被改为 WRITE 的窗口。
                com.workflow.entity.excel.runtime.ExcelAtomicExecutionContext.requireRead(
                                definition.getOperationKind(), read(definition.getExecutionPolicyDocument(), "数据源执行策略"));
                Map<String, Object> config = read(
                                definition.getConfigDocument(), "数据源配置");
                Map<String, Object> input = request == null || request.getInput() == null
                                ? Map.of()
                                : request.getInput();
                Map<String, Object> inputSchema = read(
                                definition.getOperationInputSchemaDocument(),
                                "接口输入Schema");
                Map<String, Object> outputSchema = read(
                                definition.getOperationOutputSchemaDocument(),
                                "接口输出Schema");
                definitionValidator.validateSchemaDefinition(
                                inputSchema,
                                "数据源输入Schema");
                definitionValidator.validateSchemaDefinition(
                                outputSchema,
                                "数据源输出Schema");
                definitionValidator.validateSchemaValue(
                                inputSchema,
                                input,
                                "数据源输入");
                Map<String, Object> policy = read(
                                definition.getExecutionPolicyDocument(), "数据源执行策略");
                int cacheSeconds = integer(policy.get("cacheSeconds"), 0);
                // 不启用缓存时不序列化完整输入/权限上下文，也不维护在途缓存键。
                String cacheKey = cacheSeconds > 0 ? cacheKey(definition, input, authorization, request) : null;
                try (ExecutionDeadline invocationDeadline = ExecutionDeadline.afterMillis(
                                Math.max(1, Math.min(120_000, integer(policy.get("timeoutMs"), 3000))));
                                var invocationScope = invocationDeadline.attach()) {
                        if (cacheKey == null) {
                                return loadAuthorized(definition, request, authorization, config, input, outputSchema, policy);
                        }
                        UiExtensionResultCache.Hit cached = cache.get(cacheKey);
                        if (cached != null) return cached.value();
                        return cache.coalesce(cacheKey, () -> {
                                // 另一个调用可能在当前线程等待加载资格期间刚刚写入缓存。
                                UiExtensionResultCache.Hit ready = cache.get(cacheKey);
                                if (ready != null) return ready.value();
                                Object result = loadAuthorized(definition, request, authorization, config, input, outputSchema, policy);
                                cacheResult(cacheKey, result, cacheSeconds);
                                return result;
                        });
                } catch (Exception exception) {
                        if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
                        RuntimeException failure = executionFailure(exception);
                        if (isNonRecoverable(failure)) {
                                throw failure;
                        }
                        Object fallback = handleFailure(policy, failure);
                        definitionValidator.validateSchemaValue(
                                        outputSchema,
                                        fallback,
                                        "数据源输出");
                        return fallback;
                }
        }

        /** 无法用有界 JSON 文档估重的结果不驻留缓存，缓存策略不能让已成功的 Provider 调用失败。 */
        private void cacheResult(String key, Object result, int seconds) {
                try {
                        String document = codec.write(result, "接口缓存结果");
                        long weight = 256L + (document == null ? 0 : 4L * document.length());
                        cache.put(key, result, seconds, weight);
                } catch (IllegalArgumentException unsupported) {
                        log.debug("接口结果超出可缓存文档范围，跳过缓存");
                }
        }

        /** 实际加载与同键请求合并分开，成功且符合 Schema 的结果才允许进入缓存。 */
        private Object loadAuthorized(UiExtensionDefinition definition, UiExtensionExecuteRequest request,
                        UiDataSourceExecutionAuthorization authorization, Map<String, Object> config,
                        Map<String, Object> input, Map<String, Object> outputSchema, Map<String, Object> policy) throws Exception {
                int timeoutMs = Math.max(1, Math.min(120_000, integer(policy.get("timeoutMs"), 3000)));
                // 预算在入队前创建；取消 FutureTask 会中断正在运行的线程，过期排队任务不会执行。
                var trustedOrigin = UiEventOriginContext.current();
                boolean atomicExcel = com.workflow.entity.excel.runtime.ExcelAtomicExecutionContext.active();
                try (ExecutionDeadline deadline = ExecutionDeadline.afterMillis(timeoutMs)) {
                        FutureTask<Object> work = new FutureTask<>(() -> {
                                // Provider 在池线程执行，显式传递受信来源与导入限制，并在退出时清理。
                                try (var scope = deadline.attach();
                                                var excelScope = com.workflow.entity.excel.runtime.ExcelAtomicExecutionContext.openIf(atomicExcel);
                                                var originScope = trustedOrigin == null ? null
                                                                : UiEventOriginContext.open(trustedOrigin.request(), trustedOrigin.chain())) {
                                        deadline.check();
                                        UserContext.setCurrentUser(authorization.user().getId(), authorization.user().getUsername());
                                        try {
                                                Object result = executeInternal(definition, request, config, input, authorization);
                                                deadline.check();
                                                return result;
                                        } finally {
                                                UserContext.clear();
                                        }
                                }
                        });
                        taskExecutor.execute(work);
                        try {
                                Object result = work.get(deadline.remainingMillis(), TimeUnit.MILLISECONDS);
                                deadline.check();
                                definitionValidator.validateSchemaValue(outputSchema, result, "数据源输出");
                                return result;
                        } catch (TimeoutException | InterruptedException | ExecutionDeadline.ExceededException failure) {
                                work.cancel(true);
                                deadline.cancel();
                                // FutureTask 取消后仍可能留在队列，主动移除以立即归还排队容量。
                                if (taskExecutor instanceof org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor pool) {
                                        pool.getThreadPoolExecutor().remove(work);
                                }
                                throw failure;
                        }
                }
        }

        /**
         * 执行内部，并将结果传给后续步骤。
         *
         * @param definition 定义，作为 {@code normalize} 的输入影响后续处理
         * @param request 本次请求，后续经校验后用于执行内部
         * @param config 配置内容，决定后续内部的处理规则
         * @param input 待执行内部的原始输入，结果供调用方继续使用
         * @param authorization 授权，作为 {@code invocationContextFactory.create} 的输入影响后续处理
         * @return 执行后的内部结果，供调用方继续处理
         * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
         */
        private Object executeInternal(
                        UiExtensionDefinition definition,
                        UiExtensionExecuteRequest request,
                        Map<String, Object> config,
                        Map<String, Object> input,
                        UiDataSourceExecutionAuthorization authorization) {
                String sourceType = normalize(definition.getSourceType());
                if ("STATIC_OPTIONS".equals(sourceType)) {
                        return config.getOrDefault("options", List.of());
                }
                if ("DICTIONARY".equals(sourceType)) {
                        String dictCode = text(config.get("dictCode"));
                        return flattenDictionary(dictItemService.getItemTreeByDictCode(dictCode));
                }
                UiInvocationContext context = invocationContextFactory.create(
                                definition,
                                authorization,
                                request);
                if ("RUNTIME_CONTEXT".equals(sourceType)) {
                        return context;
                }
                if ("STRUCTURED_COMPUTE".equals(sourceType)) {
                        return compute(config, input);
                }
                if ("REGISTERED_PROVIDER".equals(sourceType)) {
                        boolean dataScopeAllowed = authorization.dataScopePlan().allowed();
                        UiDataSourceProvider provider = dataScopeAllowed || isEntityStatusFieldOptions(definition, authorization)
                                        ? dataSourceProvider(definition, definition.getProviderVersion() != null) : null;
                        // 只有平台状态目录实现可在记录范围拒绝时运行，接口配置改绑其他 Provider 仍按记录范围拒绝。
                        if (!dataScopeAllowed && !(provider instanceof EntityStatusOptionsProvider)) {
                                throw new BusinessForbiddenException(
                                                "UI_DATA_SOURCE_DATA_SCOPE_DENIED",
                                                "当前用户的数据权限计划拒绝执行该 Provider");
                        }
                        return provider.execute(
                                context,
                                authorization.dataScopePlan(),
                                config,
                                input,
                                ExecutionDeadline.current());
                }
                throw new IllegalArgumentException("不支持的数据源类型: " + sourceType);
        }

        /** 标识经表单绑定校验的内置状态选项调用，供元数据授权和实际 Provider 校验共用。 */
        private boolean isEntityStatusFieldOptions(
                        UiExtensionDefinition definition, UiDataSourceExecutionAuthorization authorization) {
                return EntityStatusOptionsProvider.EXTENSION_ID.equals(definition.getId())
                                && "REGISTERED_PROVIDER".equals(normalize(definition.getSourceType()))
                                && "FORM".equals(authorization.configType())
                                && UiDataSourceUsages.FIELD_OPTIONS.equals(authorization.usage());
        }

        /**
         * 计算界面接口扩展；结果供后续判断或展示使用。
         *
         * @param config 配置内容，决定后续界面接口扩展的处理规则
         * @param input 待计算界面接口扩展的原始输入，结果供调用方继续使用
         * @return 计算后的界面接口扩展结果，供调用方继续处理
         * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
         */
        private Object compute(
                        Map<String, Object> config,
                        Map<String, Object> input) {
                String operation = normalize(text(config.get("operation")));
                List<Object> values = config.get("inputs") instanceof List<?> paths
                                ? paths.stream().map(path -> resolvePath(input, String.valueOf(path))).toList()
                                : new ArrayList<>(input.values());
                return switch (operation) {
                        case "COALESCE" -> values.stream().filter(value -> value != null).findFirst().orElse(null);
                        case "CONCAT" -> values.stream().map(value -> value == null ? "" : String.valueOf(value))
                                        .collect(java.util.stream.Collectors.joining(
                                                        text(config.getOrDefault("separator", ""))));
                        case "SUM" -> values.stream()
                                        .filter(Number.class::isInstance)
                                        .map(Number.class::cast)
                                        .mapToDouble(Number::doubleValue)
                                        .sum();
                        case "IF_EQUALS" -> Objects.equals(
                                        values.isEmpty() ? null : values.get(0),
                                        config.get("equals"))
                                                        ? config.get("then")
                                                        : config.get("else");
                        default -> throw new IllegalArgumentException(
                                        "不支持的结构化计算操作: " + operation);
                };
        }

        /**
         * 校验一条完整接口扩展。接口上下文、读写类型和 Schema 均直接位于
         * 扩展本身，不再校验或展开操作数组。
         *
         * @param request 本次请求，后续经校验后用于校验请求
         */
        private void validateRequest(
                        UiExtensionDefinitionSaveRequest request) {
                if (request == null
                                || !"INTERFACE".equals(normalize(
                                                request.getExtensionType()))
                                || !StringUtils.hasText(request.getExtensionKey())
                                || !StringUtils.hasText(request.getDisplayName())) {
                        throw new IllegalArgumentException(
                                        "接口扩展类型、编码和名称不能为空");
                }
                if (!EXTENSION_KEY.matcher(
                                request.getExtensionKey().trim()).matches()) {
                        throw new IllegalArgumentException(
                                        "接口扩展编码不合法，必须以字母开头且最多 255 个字符");
                }
                String sourceType = normalize(
                                request.getImplementationType());
                if (!SOURCE_TYPES.contains(sourceType)) {
                        throw new IllegalArgumentException(
                                        "不支持的接口实现类型: " + sourceType);
                }
                String scopeType = normalize(
                                StringUtils.hasText(request.getScopeType())
                                                ? request.getScopeType()
                                                : "GLOBAL");
                if (!SCOPE_TYPES.contains(scopeType)) {
                        throw new IllegalArgumentException(
                                        "不支持的接口作用域: " + scopeType);
                }
                List<String> scopeEntityIds = "ENTITY".equals(scopeType)
                                ? requestedScopeEntityIds(request) : List.of();
                if ("ENTITY".equals(scopeType) && scopeEntityIds.isEmpty()) {
                        throw new IllegalArgumentException("选择实体范围必须至少选择一个实体");
                }
                definitionValidator.validateNoForbiddenKeys(
                                request.getImplementationConfig(),
                                "implementationConfig");
                definitionValidator.validateExecutionPolicy(
                                request.getExecutionPolicy());
                definitionValidator.validateSchemaDefinition(
                                request.getInputSchema() == null
                                                ? Map.of() : request.getInputSchema(),
                                "接口输入Schema");
                definitionValidator.validateSchemaDefinition(
                                request.getOutputSchema() == null
                                                ? Map.of() : request.getOutputSchema(),
                                "接口输出Schema");
                String kind = normalize(request.getInterfaceKind());
                if (!Set.of("READ", "WRITE").contains(kind)) {
                        throw new IllegalArgumentException(
                                        "接口类型仅支持 READ/WRITE");
                }
                String contextType = normalize(
                                request.getInterfaceContextType());
                if (!CONTEXT_TYPES.contains(contextType)) {
                        throw new IllegalArgumentException(
                                        "接口必须声明 FORM/LIST/ENTITY 上下文");
                }
                // 业务上下文只决定调用方式，全部实体和选择实体都支持 FORM/LIST/ENTITY。
                if ("REGISTERED_PROVIDER".equals(sourceType)
                                && !StringUtils.hasText(request.getProviderCode())) {
                        throw new IllegalArgumentException("Provider 编码不能为空");
                }
                String status = StringUtils.hasText(request.getStatus())
                                ? normalize(request.getStatus()) : "ACTIVE";
                if (!Set.of("ACTIVE", "DISABLED").contains(status)) {
                        throw new IllegalArgumentException("接口扩展状态不合法");
                }
                // 逐个校验配置权限，不能仅验证首个实体后保存未经授权的其他实体。
                scopeEntityIds.forEach(entityAccessPolicy::requireDynamicById);
        }

        /** 新请求优先使用多选列表；只有未提供列表时才接受旧 ENTITY 的单 ID。 */
        private List<String> requestedScopeEntityIds(UiExtensionDefinitionSaveRequest request) {
                List<String> ids = request.getScopeEntityIds();
                if (ids == null && StringUtils.hasText(request.getScopeId())) {
                        ids = List.of(request.getScopeId());
                }
                return UiExtensionDefinition.normalizeScopeEntityIds(ids);
        }

        /**
         * 解析操作定义；输出作为后续校验或处理的输入。
         *
         * @param definition 定义，供本方法解析操作定义时使用
         * @param operationCode 操作编码，后续用于解析操作定义时定位或关联目标
         * @return 解析后的操作定义结果，供调用方继续处理
         * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
         */
        private UiExtensionDefinition resolveOperationDefinition(
                        UiExtensionDefinition definition,
                        String operationCode) {
                if (StringUtils.hasText(operationCode)
                                && StringUtils.hasText(
                                                definition.getProviderOperationCode())
                                && !Objects.equals(
                                                operationCode.trim(),
                                                definition.getProviderOperationCode())) {
                        throw new IllegalArgumentException(
                                        "历史接口操作与扩展不匹配: "
                                                        + operationCode);
                }
                return definition;
        }

        /**
         * 处理失败，并将结果传给后续步骤。
         *
         * @param policy 策略内容，决定后续失败的处理规则
         * @param exception 异常，供本方法处理失败时使用
         * @return 处理后的失败结果，供调用方继续处理
         */
        private Object handleFailure(
                        Map<String, Object> policy,
                        RuntimeException exception) {
                String failure = String.valueOf(
                                policy.getOrDefault("failurePolicy", "FAIL")).toUpperCase(Locale.ROOT);
                if ("EMPTY".equals(failure)) {
                        return List.of();
                }
                if ("NULL".equals(failure)) {
                        return null;
                }
                throw exception;
        }

        /**
         * 生成缓存键文本，供后续匹配或展示。
         *
         * @param definition 定义，作为 {@code key.put} 的输入影响后续处理
         * @param input 待处理缓存键的原始输入，结果供调用方继续使用
         * @param authorization 授权，作为 {@code key.put} 的输入影响后续处理
         * @param request 本次请求，后续经校验后用于处理缓存键
         * @return 处理后的缓存键文本，供调用方比较或展示
         */
        private String cacheKey(
                        UiExtensionDefinition definition,
                        Map<String, Object> input,
                        UiDataSourceExecutionAuthorization authorization,
                        UiExtensionExecuteRequest request) {
                Map<String, Object> key = new LinkedHashMap<>();
                key.put("serviceId", definition.getId());
                key.put("revision", definition.getRevision());
                key.put("providerVersion", definition.getProviderVersion());
                key.put("providerArtifactDigest",
                                definition.getProviderArtifactDigest());
                key.put("operationCode", definition.getOperationCode());
                // revision 只能说明草稿版本，钉版宿主还可能在同一服务/修订下
                // 固定不同操作或不同完整定义；独立指纹防止跨操作/跨制品串缓存。
                key.put("operationDefinitionFingerprint",
                                operationDefinitionFingerprint(definition));
                key.put("usage", authorization.usage());
                key.put("configType", authorization.configType());
                key.put("configId", authorization.configId());
                key.put("releaseId", authorization.releaseId());
                key.put("releaseVersion", authorization.releaseVersion());
                key.put("entityCode", authorization.entityCode());
                key.put("listKey", authorization.listKey());
                key.put("userId", authorization.user().getId());
                key.put("tenantId", authorization.user().getOrgId());
                // FORM_BUTTON_CLICK 的强类型 Provider 上下文还包含服务端完成鉴权后
                // 注入的表单/记录/待办坐标。它们不一定出现在 input/requestContext，
                // 必须独立参与缓存键，避免不同审批任务或记录复用上一上下文的结果。
                key.put("serverRecordId",
                                request == null ? null
                                                : request.getServerRecordId());
                key.put("serverFormMode",
                                request == null ? null
                                                : request.getServerFormMode());
                key.put("serverTaskId",
                                request == null ? null
                                                : request.getServerTaskId());
                key.put("serverProcessInstanceId",
                                request == null ? null
                                                : request.getServerProcessInstanceId());
                key.put("input", input);
                key.put("context", authorization.requestContext());
                key.put(
                                "dataScopePlan",
                                dataScopeFingerprint(
                                                authorization.dataScopePlan()));
                return sha256(codec.canonicalize(
                                codec.write(key, "数据源缓存键"),
                                "数据源缓存键"));
        }

        /**
         * 生成操作定义指纹文本，供后续匹配或展示。
         *
         * @param definition 定义，作为 {@code value.put} 的输入影响后续处理
         * @return 处理后的操作定义指纹文本，供调用方比较或展示
         */
        private String operationDefinitionFingerprint(
                        UiExtensionDefinition definition) {
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("serviceId", definition.getId());
                value.put("sourceCode", definition.getSourceCode());
                value.put("sourceType", definition.getSourceType());
                value.put("providerCode", definition.getProviderCode());
                value.put("providerVersion", definition.getProviderVersion());
                value.put("providerArtifactDigest",
                                definition.getProviderArtifactDigest());
                value.put("scopeType", definition.getScopeType());
                value.put("scopeId", definition.getScopeId());
                value.put("scopeEntityIds", definition.getScopeEntityIds());
                value.put("revision", definition.getRevision());
                value.put("operationCode", definition.getOperationCode());
                value.put("operationContextType",
                                definition.getOperationContextType());
                value.put("operationKind", definition.getOperationKind());
                value.put("configDocument", definition.getConfigDocument());
                value.put("executionPolicyDocument",
                                definition.getExecutionPolicyDocument());
                value.put("inputSchemaDocument",
                                definition.getOperationInputSchemaDocument());
                value.put("outputSchemaDocument",
                                definition.getOperationOutputSchemaDocument());
                return sha256(codec.canonicalize(
                                codec.write(value, "数据源操作定义缓存指纹"),
                                "数据源操作定义缓存指纹"));
        }

        /**
         * 整理数据作用域指纹数据，供调用方遍历或继续处理。
         *
         * @param plan 执行方案，后续决定操作步骤和校验约束
         * @return 数据作用域指纹键值结果，供调用方继续处理
         */
        private Map<String, Object> dataScopeFingerprint(
                        DataScopePlan plan) {
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("allowed", plan.allowed());
                value.put("sqlFragment", plan.sqlFragment());
                value.put("parameters", plan.parameters());
                value.put("requiredJoins", plan.requiredJoins());
                value.put("matchedPolicies", plan.matchedPolicies());
                value.put("releaseVersion", plan.releaseVersion());
                return value;
        }

        /**
         * 构造执行失败异常，供调用方区分失败原因。
         *
         * @param exception 异常，作为 {@code IllegalStateException} 的输入影响后续处理
         * @return 处理后的执行失败结果，供调用方继续处理
         */
        private RuntimeException executionFailure(
                        Exception exception) {
                if (exception instanceof java.util.concurrent.TimeoutException) {
                        return new IllegalStateException(
                                        "数据源执行超时",
                                        exception);
                }
                if (exception instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                        return new IllegalStateException(
                                        "数据源执行被中断",
                                        exception);
                }
                Throwable current = exception;
                while ((current instanceof java.util.concurrent.CompletionException
                                || current instanceof java.util.concurrent.ExecutionException)
                                && current.getCause() != null) {
                        current = current.getCause();
                }
                return current instanceof RuntimeException runtime
                                ? runtime
                                : new IllegalStateException(
                                                "数据源执行失败",
                                                current);
        }

        /**
         * 判断是否非{@code recoverable}；判断结果决定调用方的后续分支。
         *
         * @param exception 异常，供本方法判断是否非{@code recoverable}时使用
         * @return 非{@code recoverable}条件成立时为 true，否则为 false
         */
        private boolean isNonRecoverable(
                        RuntimeException exception) {
                return exception instanceof UiExtensionDefinitionValidator.ValidationException
                                || exception instanceof BusinessForbiddenException
                                || exception instanceof BusinessConflictException
                                || exception instanceof SecurityException;
        }

        /**
         * 校验并获取使用场景；不满足约束时阻止后续处理。
         *
         * @param usage 使用场景，作为 {@code normalize} 的输入影响后续处理
         * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
         */
        private void requireUsage(String usage) {
                if (!supportsUsage(normalize(usage))) {
                        throw new IllegalArgumentException("不支持的数据源使用位置: " + usage);
                }
        }

        /** 候选接口目录与运行时共用此校验；调用方传入已归一化的位置编码。 */
        static boolean supportsUsage(String normalizedUsage) {
                return USAGES.contains(normalizedUsage);
        }

        /**
         * 校验并获取操作请求；不满足约束时阻止后续处理。
         *
         * @param request 本次请求，后续经校验后用于校验并获取操作请求
         * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
         */
        private void requireOperationRequest(
                        UiExtensionExecuteRequest request) {
                if (request == null) {
                        throw new IllegalArgumentException(
                                        "接口执行请求不能为空");
                }
        }

        /**
         * 校验并获取操作上下文；不满足约束时阻止后续处理。
         *
         * @param definition 定义，作为 {@code normalize} 的输入影响后续处理
         * @param ownerType 归属方类型标识，决定后续操作上下文采用的处理分支
         */
        private void requireOperationContext(
                        UiExtensionDefinition definition,
                        String ownerType) {
                String expected = normalize(definition.getOperationContextType());
                String actual = normalize(ownerType);
                if (!Objects.equals(expected, actual)) {
                        throw new BusinessForbiddenException(
                                        "UI_INTERFACE_CONTEXT_MISMATCH",
                                        "接口上下文与绑定对象类型不一致");
                }
        }

        /**
         * 校验并获取修订版本；不满足约束时阻止后续处理。
         *
         * @param expected 预期，供本方法校验并获取修订版本时使用
         * @param current 当前，作为 {@code RevisionConflictException} 的输入影响后续处理
         */
        private void requireRevision(
                        Integer expected,
                        UiExtensionDefinition current) {
                if (expected == null || !expected.equals(current.getRevision())) {
                        throw new RevisionConflictException("数据源已被其他人修改", current);
                }
        }

        /**
         * 整理{@code flatten}{@code dictionary}数据，供调用方遍历或继续处理。
         *
         * @param items 条目，供本方法处理{@code flatten}{@code dictionary}时使用
         * @return 界面接口扩展集合，供调用方遍历或展示
         */
        private List<Map<String, Object>> flattenDictionary(List<SysDictItem> items) {
                List<Map<String, Object>> result = new ArrayList<>();
                for (SysDictItem item : items == null ? List.<SysDictItem>of() : items) {
                        Map<String, Object> option = new LinkedHashMap<>();
                        option.put("label", item.getItemLabel());
                        option.put("value", item.getItemValue());
                        option.put("disabled", !SysDictItem.Status.ENABLED.getValue().equals(item.getStatus()));
                        option.put("children", flattenDictionary(item.getChildren()));
                        result.add(option);
                }
                return result;
        }

        /**
         * 将输入映射的键规范为字符串，供后续序列化和字段读取。
         *
         * @param source 待处理字符串映射的原始输入，结果供调用方继续使用
         * @return 字符串映射键值结果，供调用方继续处理
         */
        private Map<String, Object> stringMap(Map<?, ?> source) {
                Map<String, Object> result = new LinkedHashMap<>();
                source.forEach((key, value) -> result.put(String.valueOf(key), value));
                return result;
        }

        /**
         * 解析路径；输出作为后续校验或处理的输入。
         *
         * @param source 待解析路径的原始输入，结果供调用方继续使用
         * @param path 路径，供本方法解析路径时使用
         * @return 解析后的路径结果，供调用方继续处理
         */
        private Object resolvePath(Map<String, Object> source, String path) {
                Object current = source;
                for (String part : path.split("\\.")) {
                        if (!(current instanceof Map<?, ?> map)) {
                                return null;
                        }
                        current = map.get(part);
                }
                return current;
        }

        /**
         * 写入界面接口扩展；后续读取或执行将使用更新后的状态。
         *
         * @param value 待写入界面接口扩展的原始输入，结果供调用方继续使用
         * @param label 标签，后续用于写入界面接口扩展时匹配或展示
         * @return 写入后的界面接口扩展文本，供调用方比较或展示
         */
        private String write(Map<String, Object> value, String label) {
                return value == null || value.isEmpty() ? null : codec.write(value, label);
        }

        /**
         * 读取界面接口扩展；查询结果供调用方展示或继续处理。
         *
         * @param value 待读取界面接口扩展的原始输入，结果供调用方继续使用
         * @param label 标签，后续用于读取界面接口扩展时匹配或展示
         * @return 界面接口扩展键值结果，供调用方继续处理
         */
        private Map<String, Object> read(String value, String label) {
                return StringUtils.hasText(value)
                                ? codec.readObject(value, label)
                                : new LinkedHashMap<>();
        }

        /**
         * 规范化输入值，确保后续比较和持久化使用一致格式。
         *
         * @param value 待规范化界面接口扩展的原始输入，结果供调用方继续使用
         * @return 规范化后的界面接口扩展文本，供调用方比较或展示
         */
        private String normalize(String value) {
                return StringUtils.hasText(value)
                                ? value.trim().toUpperCase(Locale.ROOT)
                                : "";
        }

        /**
         * 规范化摘要；输出作为后续校验或处理的输入。
         *
         * @param value 待规范化摘要的原始输入，结果供调用方继续使用
         * @return 规范化后的摘要文本，供调用方比较或展示
         */
        private String normalizeDigest(String value) {
                if (!StringUtils.hasText(value)) {
                        return null;
                }
                String normalized = value.trim().toLowerCase(Locale.ROOT);
                return normalized.matches("[a-f0-9]{64}")
                                ? normalized : null;
        }

        /**
         * 把空白文本转为 null，避免后续把空字符串当作有效配置。
         *
         * @param value 待处理空白截止空值的原始输入，结果供调用方继续使用
         * @return 处理后的空白截止空值文本，供调用方比较或展示
         */
        private String blankToNull(String value) {
                return StringUtils.hasText(value) ? value.trim() : null;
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
         * 将输入解析为整数，供后续范围校验或计算使用。
         *
         * @param value 待处理整数的原始输入，结果供调用方继续使用
         * @param fallback 兜底，主值不可用时供后续处理兜底
         * @return 处理后的整数结果，供调用方继续处理
         */
        private int integer(Object value, int fallback) {
                if (value instanceof Number number) {
                        return number.intValue();
                }
                try {
                        return value == null ? fallback : Integer.parseInt(String.valueOf(value));
                } catch (NumberFormatException exception) {
                        return fallback;
                }
        }

        /**
         * 计算输入内容的 SHA-256 摘要，供后续签名或幂等键使用。
         *
         * @param value 待处理{@code sha256}的原始输入，结果供调用方继续使用
         * @return 处理后的{@code sha256}文本，供调用方比较或展示
         * @throws IllegalStateException 当前业务状态不允许继续处理时抛出
         */
        private String sha256(String value) {
                try {
                        return HexFormat.of().formatHex(
                                        MessageDigest.getInstance("SHA-256")
                                                        .digest(value.getBytes(
                                                                StandardCharsets.UTF_8)));
                } catch (Exception exception) {
                        throw new IllegalStateException(
                                        "运行环境不支持 SHA-256",
                                        exception);
                }
        }

        /**
         * 判断{@code constant}时间相等条件是否成立，供调用方选择后续分支。
         *
         * @param expected 预期，作为 {@code MessageDigest.isEqual} 的输入影响后续处理
         * @param actual 实际，供本方法处理{@code constant}时间相等时使用
         * @return {@code constant}时间相等条件成立时为 true，否则为 false
         */
        private boolean constantTimeEquals(
                        String expected,
                        String actual) {
                return MessageDigest.isEqual(
                                expected.getBytes(StandardCharsets.UTF_8),
                                actual.getBytes(StandardCharsets.UTF_8));
        }

        /**
         * 可存入宿主发布快照的接口扩展钉版结果。
         *
         * @param extensionId 扩展ID，后续用于处理已发布操作快照时定位或关联目标
         * @param extensionKey 扩展键，后续用于授权校验、关联或幂等去重
         * @param extensionRevision 扩展修订版本，保存在对象中供后续校验、查询或展示
         * @param providerOperationCode 提供者操作编码，后续用于处理已发布操作快照时定位或关联目标
         * @param document 文档，保存在对象中供后续校验、查询或展示
         * @param hash 哈希，保存在对象中供后续校验、查询或展示
         */
        public record PublishedOperationSnapshot(
                        String extensionId,
                        String extensionKey,
                        Integer extensionRevision,
                        String providerOperationCode,
                        String document,
                        String hash) {
        }

        /**
         * 设计态和发布态均可使用的受控动作接口描述。
         *
         * @param extensionId 扩展ID，后续用于处理动作操作描述时定位或关联目标
         * @param extensionKey 扩展键，后续用于授权校验、关联或幂等去重
         * @param extensionRevision 扩展修订版本，保存在对象中供后续校验、查询或展示
         * @param providerOperationCode 提供者操作编码，后续用于处理动作操作描述时定位或关联目标
         * @param interfaceKind 接口类型，保存在对象中供后续校验、查询或展示
         * @param implementationType 实现类型标识，决定后续动作操作描述采用的处理分支
         * @param providerCode 提供者编码，后续用于处理动作操作描述时定位或关联目标
         * @param interfaceContextType 接口上下文类型标识，决定后续动作操作描述采用的处理分支
         */
        public record ActionOperationDescriptor(
                        String extensionId,
                        String extensionKey,
                        Integer extensionRevision,
                        String providerOperationCode,
                        String interfaceKind,
                        String implementationType,
                        String providerCode,
                        String interfaceContextType) {
        }

        /**
         * 封装缓存入口的不可变数据；各分量供后续校验、传递或结果展示使用。
         *
         * @param value 待处理缓存入口的原始输入，结果供调用方继续使用
         * @param expiresAt 过期时间，后续用于判断有效期或展示该事件的发生时间
         */

        /**
         * 封装提供者身份的不可变数据；各分量供后续校验、传递或结果展示使用。
         *
         * @param version 版本，保存在对象中供后续校验、查询或展示
         * @param artifactDigest {@code artifact}摘要，保存在对象中供后续校验、查询或展示
         */
        private record ProviderIdentity(
                        int version,
                        String artifactDigest) {
        }

}
