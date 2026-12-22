package com.workflow.process.definition.application;

import com.workflow.process.definition.infrastructure.flowable.ProcessFlowableDeploymentService;

import com.workflow.core.logging.LogValue;
import com.workflow.core.error.RevisionConflictException;
import com.workflow.core.error.BusinessConflictException;
import com.workflow.process.definition.api.request.ProcessPublishRequest;
import com.workflow.process.definition.api.response.ProcessPublishPreviewDTO;
import com.workflow.process.definition.api.request.ProcessDefinitionQueryDTO;
import com.workflow.process.definition.api.response.ProcessDefinitionDTO;
import com.workflow.process.definition.api.response.ProcessVersionHistoryDTO;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessDefinitionConfigMapper;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessVersionHistoryMapper;
import com.workflow.process.definition.infrastructure.persistence.record.ProcessDefinitionConfig;
import com.workflow.process.definition.infrastructure.persistence.record.ProcessVersionHistory;
import com.workflow.process.task.application.operation.NodeHistoryReturnPolicy;

import com.workflow.port.migration.model.ConfigMigrationPublishRequest;
import com.workflow.port.entity.EntityCodeCatalogPort;
import com.workflow.process.definition.application.port.FlowActionDesignPort;
import com.workflow.port.platform.model.audit.AuditAction;
import com.workflow.port.platform.model.audit.AuditModule;
import com.workflow.port.platform.model.audit.AuditRiskLevel;
import com.workflow.port.platform.audit.annotation.SystemAudit;
import com.workflow.port.migration.ConfigMigrationAssetPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.flowable.engine.repository.Deployment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.workflow.core.result.PageRequest;
import com.workflow.core.result.PageResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.stream.Collectors;

/**
 * 流程定义服务。
 *
 * <p>负责流程定义的增删改查、分页查询、发布（部署到 Flowable 并记录版本历史）、
 * 回滚、禁用及版本管理等核心能力。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessDefinitionService {
    
    private final ProcessDefinitionConfigMapper processMapper;
    private final ProcessVersionHistoryMapper versionHistoryMapper;
    private final ProcessFlowableDeploymentService flowableDeploymentService;
    private final ProcessPublishHistoryService publishHistoryService;
    private final ProcessDefinitionNodeSyncService nodeSyncService;
    private final ProcessBpmnPublishSanitizer bpmnPublishSanitizer;
    private final FlowActionDesignPort flowActionDesignPort;
    private final ConfigMigrationAssetPort migrationAssetHandler;
    private final ProcessDefinitionPreflightService preflightService;
    /** 绑定实体目录，用于让流程删除与实体绑定共用同一行锁门闩。 */
    private final EntityCodeCatalogPort entityCodeCatalogPort;
    private final NodeHistoryReturnPolicy historyReturnPolicy;
    
    /**
     * 分页查询流程定义（支持按状态、分类、关键词筛选）。
     *
     * @param query 查询条件（含分页与筛选参数）
     * @return 流程定义分页结果
     */
    @Transactional(readOnly = true)
    public PageResult<ProcessDefinitionDTO> findPage(ProcessDefinitionQueryDTO query) {
        Page<ProcessDefinitionConfig> page = new Page<>(
                query.getPageNum() != null && query.getPageNum() > 0 ? query.getPageNum() : 1,
                query.getPageSize() != null && query.getPageSize() > 0 ? query.getPageSize() : 10
        );

        LambdaQueryWrapper<ProcessDefinitionConfig> wrapper = Wrappers.<ProcessDefinitionConfig>lambdaQuery();
        wrapper.eq(ProcessDefinitionConfig::getDeleted, 0)
               .orderByDesc(ProcessDefinitionConfig::getUpdatedAt);

        if (StringUtils.isNotBlank(query.getStatus())) {
            wrapper.eq(ProcessDefinitionConfig::getStatus, query.getStatus());
        }
        if (StringUtils.isNotBlank(query.getCategory())) {
            wrapper.eq(ProcessDefinitionConfig::getCategory, query.getCategory());
        }
        if (StringUtils.isNotBlank(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            wrapper.and(w -> w.like(ProcessDefinitionConfig::getProcessName, keyword)
                    .or()
                    .like(ProcessDefinitionConfig::getProcessKey, keyword));
        }

        Page<ProcessDefinitionConfig> resultPage = processMapper.selectPage(page, wrapper);
        List<ProcessDefinitionDTO> records = resultPage.getRecords().stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
        return new PageResult<>(records, resultPage.getTotal(), resultPage.getCurrent(), resultPage.getSize());
    }
    
    /**
     * 分页查询已发布流程，供子流程选择器按关键字搜索与翻页。
     * 关键字匹配流程名称或流程标识，过滤、排序与计数全部在数据库完成。
     *
     * @param keyword 关键字，可为空；不区分大小写按字面包含匹配流程名称或标识
     * @param excludeProcessId 需要排除的当前流程 ID，可为空
     * @param pageNum 页码，空或小于 1 时取 1
     * @param pageSize 每页大小，限制在 1 到 100 之间，默认 20
     * @return 当前页流程定义与总数
     */
    @Transactional(readOnly = true)
    public PageResult<ProcessDefinitionDTO> findPublishedPage(
            String keyword, String excludeProcessId, Integer pageNum, Integer pageSize) {
        PageRequest request = PageRequest.normalize(pageNum, pageSize, 20, 100);
        Page<ProcessDefinitionConfig> queryPage = new Page<>(request.pageNumber(), request.pageSize(), true);
        Page<ProcessDefinitionConfig> resultPage = processMapper.findPublishedPage(
                queryPage, trimToNull(excludeProcessId), keywordPattern(keyword));
        return toPageResult(resultPage, request);
    }

    /**
     * 分页查询可用于绑定的流程：未绑定流程加上当前已绑定流程。
     * 当前流程通过数据库查询条件纳入并排序到首条，避免全量读取后再在内存插入。
     *
     * @param currentProcessId 当前绑定流程 ID，可为空
     * @param keyword 关键字，可为空；按流程名称或标识不区分大小写包含匹配
     * @param pageNum 页码，空或小于 1 时取 1
     * @param pageSize 每页大小，限制在 1 到 100 之间，默认 20
     * @return 当前页可绑定流程定义与总数
     */
    @Transactional(readOnly = true)
    public PageResult<ProcessDefinitionDTO> findBindablePage(
            String currentProcessId, String keyword, Integer pageNum, Integer pageSize) {
        PageRequest request = PageRequest.normalize(pageNum, pageSize, 20, 100);
        Page<ProcessDefinitionConfig> queryPage = new Page<>(request.pageNumber(), request.pageSize(), true);
        Page<ProcessDefinitionConfig> resultPage = processMapper.findBindablePage(
                queryPage, trimToNull(currentProcessId), keywordPattern(keyword));
        return toPageResult(resultPage, request);
    }

    /**
     * 将 Mapper 分页结果转换为 API 分页结果，并保留归一化后的页码与页大小。
     */
    private PageResult<ProcessDefinitionDTO> toPageResult(
            Page<ProcessDefinitionConfig> resultPage, PageRequest request) {
        List<ProcessDefinitionConfig> configs = resultPage == null || resultPage.getRecords() == null
                ? new ArrayList<>()
                : resultPage.getRecords();
        List<ProcessDefinitionDTO> records = configs.stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
        long total = resultPage == null ? 0L : resultPage.getTotal();
        return new PageResult<>(records, total, request.pageNumber(), request.pageSize());
    }

    /**
     * 归一化关键字为 SQL LIKE 模式：转小写并把通配符转义为 ESCAPE '!' 形式。
     * 保持“按字面包含、不区分大小写”的选择器语义，避免用户输入的 % 或 _ 变成通配符。
     */
    private static String keywordPattern(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return null;
        }
        String normalized = keyword.trim().toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + normalized + "%";
    }

    /** 去掉首尾空白，空串按未提供处理，避免生成无意义的排除或排序条件。 */
    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
    
    /**
     * 根据流程定义ID查询详情。
     *
     * @param id 流程定义ID
     * @return 流程定义详情
     * @throws RuntimeException 流程不存在时抛出
     */
    @Transactional(readOnly = true)
    public ProcessDefinitionDTO findById(String id) {
        ProcessDefinitionConfig config = processMapper.selectById(id);
        if (config == null) {
            throw new RuntimeException("Process not found: " + id);
        }
        return convertToDTO(config);
    }
    
    /**
     * 根据流程标识查询详情。
     *
     * @param processKey 流程标识
     * @return 流程定义详情
     * @throws RuntimeException 流程不存在时抛出
     */
    @Transactional(readOnly = true)
    public ProcessDefinitionDTO findByProcessKey(String processKey) {
        ProcessDefinitionConfig config = processMapper.findByProcessKey(processKey)
                .orElseThrow(() -> new RuntimeException("Process not found: " + processKey));
        return convertToDTO(config);
    }
    
    /**
     * 查询流程的所有历史版本，并批量附带各发布版本的动作数量。
     *
     * @param processId 流程ID，后续用于查询{@code versions}流程ID时定位或关联目标
     * @return 流程版本历史集合，供调用方遍历或展示
     */
    @Transactional(readOnly = true)
    public List<ProcessVersionHistoryDTO> findVersionsByProcessId(String processId) {
        List<ProcessVersionHistory> versions = versionHistoryMapper.findByProcessConfigId(processId);
        if (versions.isEmpty()) {
            return List.of();
        }
        Map<String, Long> actionCounts = flowActionDesignPort.countPublishedActionsByVersionIds(
                versions.stream().map(ProcessVersionHistory::getId).collect(Collectors.toList()));
        return versions.stream()
                .map(version -> convertVersionToDTO(version, actionCounts.getOrDefault(version.getId(), 0L)))
                .collect(Collectors.toList());
    }
    
    /**
     * 查询指定版本的流程历史记录
     *
     * @param versionId 版本ID，后续用于查询版本ID时定位或关联目标
     * @return 符合条件的流程版本历史结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public ProcessVersionHistoryDTO findVersionById(String versionId) {
        ProcessVersionHistory version = versionHistoryMapper.selectById(versionId);
        if (version == null) {
            throw new RuntimeException("Version not found: " + versionId);
        }
        Map<String, Long> actionCounts = flowActionDesignPort.countPublishedActionsByVersionIds(List.of(versionId));
        return convertVersionToDTO(version, actionCounts.getOrDefault(versionId, 0L));
    }
    
    /**
     * 新建流程定义（初始版本为0，状态为草稿），并在入库前清除节点异步属性。
     *
     * @param dto 流程定义数据
     * @return 创建后的流程定义
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.CREATE,
            operation = "创建流程定义",
            risk = AuditRiskLevel.HIGH,
            targetType = "PROCESS_DEFINITION",
            captureArguments = true,
            captureResult = true)
    public ProcessDefinitionDTO save(ProcessDefinitionDTO dto) {
        return saveWithReturnDefault(dto, true);
    }

    /** 配置包迁移复用来源 BPMN 的默认策略。缺少标记的旧包按关闭创建。 */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.CREATE,
            operation = "创建流程定义",
            risk = AuditRiskLevel.HIGH,
            targetType = "PROCESS_DEFINITION",
            captureArguments = true,
            captureResult = true)
    public ProcessDefinitionDTO saveImportedDefinition(ProcessDefinitionDTO dto) {
        return saveWithReturnDefault(dto, ProcessReturnPolicyBpmn.hasAutomaticDefault(dto.getBpmnXml()));
    }

    private ProcessDefinitionDTO saveWithReturnDefault(ProcessDefinitionDTO dto, boolean automaticReturn) {
        ProcessDefinitionConfig config = convertToEntity(dto);
        config.setBpmnXml(ProcessReturnPolicyBpmn.withDefault(
                ProcessBpmnSynchronousExecutionNormalizer.normalize(config.getBpmnXml()), automaticReturn));
        // 流程级默认待办优先级随设计 XML 保存，发布时再展开到未显式配置的节点。
        config.setBpmnXml(ProcessDefaultTaskPriorityBpmn.withDefault(config.getBpmnXml(), dto.getDefaultTaskPriority()));
        ProcessNodeCodes.read(config.getBpmnXml());
        config.setVersion(0); // 初始版本为0，表示从未发布
        config.setStatus(ProcessDefinitionConfig.ProcessStatus.DRAFT);
        config.setDraftRevision(1L);
        config.setPublishedRevision(0L);
        config.setBasePublishedVersion(0);
        config.setDraftHash(ProcessDraftHashSupport.hash(config));
        processMapper.insert(config);
        return convertToDTO(config);
    }
    
    /**
     * 更新流程定义信息及BPMN XML，并同步节点配置与节点表单绑定。
     * BPMN XML 在计算草稿哈希和入库前会强制归一化为同步执行。
     *
     * @param id  流程定义ID
     * @param dto 更新的流程定义数据
     * @return 更新后的流程定义
     * @throws RuntimeException         流程不存在时抛出
     * @throws IllegalArgumentException 未携带 expectedRevision 时抛出
     * @throws RevisionConflictException 草稿已被其他请求修改时抛出，并携带服务端最新草稿
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.UPDATE,
            operation = "更新流程定义",
            risk = AuditRiskLevel.HIGH,
            targetType = "PROCESS_DEFINITION",
            targetIdArg = 0,
            captureArguments = true,
            captureResult = true)
    public ProcessDefinitionDTO update(String id, ProcessDefinitionDTO dto) {
        ProcessDefinitionConfig existing = processMapper.selectById(id);
        if (existing == null) {
            throw new RuntimeException("Process not found: " + id);
        }

        Long expectedRevision = dto.getExpectedRevision();
        if (expectedRevision == null || expectedRevision < 1) {
            throw new IllegalArgumentException("expectedRevision 不能为空且必须大于 0");
        }

        long currentRevision = revisionOf(existing);
        if (expectedRevision != currentRevision) {
            throw draftConflict(existing);
        }

        String normalizedBpmnXml = ProcessReturnPolicyBpmn.preserveDefault(existing.getBpmnXml(),
                ProcessBpmnSynchronousExecutionNormalizer.normalize(
                        dto.getBpmnXml()));
        normalizedBpmnXml = ProcessDefaultTaskPriorityBpmn.withDefault(
                normalizedBpmnXml, dto.getDefaultTaskPriority());
        ProcessNodeCodes.read(normalizedBpmnXml);
        String nextDraftHash = ProcessDraftHashSupport.hash(
                existing.getProcessKey(),
                dto.getProcessName(),
                dto.getDescription(),
                dto.getCategory(),
                normalizedBpmnXml);

        // 完全相同的整包重试直接返回当前草稿，避免网络重试制造无意义 revision。
        if (dto.getNodes() == null && nextDraftHash.equals(draftHashOf(existing))) {
            return convertToDTO(existing);
        }

        int updated = processMapper.updateDraftCas(
                id,
                expectedRevision,
                dto.getProcessName(),
                dto.getDescription(),
                dto.getCategory(),
                normalizedBpmnXml,
                nextDraftHash);
        if (updated != 1) {
            ProcessDefinitionConfig current = processMapper.selectById(id);
            if (current == null) {
                throw new RuntimeException("Process not found: " + id);
            }
            throw draftConflict(current);
        }

        // CAS 成功后才更新内存对象和关联节点；后续同步失败会回滚同一事务内的草稿更新。
        existing.setProcessName(dto.getProcessName());
        existing.setDescription(dto.getDescription());
        existing.setCategory(dto.getCategory());
        existing.setBpmnXml(normalizedBpmnXml);
        existing.setDraftRevision(expectedRevision + 1);
        existing.setDraftHash(nextDraftHash);
        
        // 更新节点配置
        if (dto.getNodes() != null) {
            nodeSyncService.syncDraftNodes(id, dto.getNodes());
        }
        
        // 同步 BPMN XML 中的节点表单配置到 process_node_form 表
        if (normalizedBpmnXml != null && !normalizedBpmnXml.isEmpty()) {
            nodeSyncService.syncBpmnNodeBindings(id, normalizedBpmnXml);
        }
        
        return convertToDTO(existing);
    }
    
    /**
     * 逻辑删除流程定义（置为已禁用并标记删除）。
     *
     * @param id 流程定义ID
     * @throws RuntimeException 流程不存在时抛出
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.DELETE,
            operation = "删除流程定义",
            risk = AuditRiskLevel.CRITICAL,
            required = true,
            targetType = "PROCESS_DEFINITION",
            targetIdArg = 0)
    public void delete(String id) {
        ProcessDefinitionConfig config = processMapper.selectByIdForUpdate(id);
        if (config == null) {
            throw new RuntimeException("Process not found: " + id);
        }
        String boundEntityCode = entityCodeCatalogPort
                .findEntityCodeByProcessDefinitionId(config.getId());
        if (org.springframework.util.StringUtils.hasText(
                boundEntityCode)) {
            throw new BusinessConflictException(
                    "PROCESS_ENTITY_BINDING_IN_USE",
                    "流程已绑定实体 " + boundEntityCode
                            + "，请先按实体绑定策略处理关联");
        }
        
        // 逻辑删除流程定义
        config.setDeleted(1);
        config.setStatus(ProcessDefinitionConfig.ProcessStatus.DISABLED);
        config.setUpdatedAt(java.time.LocalDateTime.now());
        processMapper.updateById(config);
        
        log.info("Logic deleted process {}", LogValue.safe(id));
    }
    
    /**
     * 发布流程 - 每次发布创建一个新版本
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param versionDescription 版本描述，作为 {@code request.setVersionDescription} 的输入影响后续处理
     * @return 发布后的流程定义结果，供调用方继续处理
     */
    @Transactional
    public ProcessDefinitionDTO publish(String id, String versionDescription) {
        ConfigMigrationPublishRequest request = new ConfigMigrationPublishRequest();
        request.setVersionDescription(versionDescription);
        return publish(id, request);
    }

    /**
     * 发布流程定义（带完整发布请求）。
     *
     * <p>校验动作配置 -> 生成新版本号 -> 强制同步并净化BPMN -> 部署到Flowable ->
     * 记录版本历史 -> 解析保存节点配置 -> 更新主配置状态为已发布。</p>
     *
     * @param id      流程定义ID
     * @param request 发布请求（含版本说明等）
     * @return 发布后的流程定义
     * @throws RuntimeException 流程不存在或缺少BPMN XML时抛出
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.PUBLISH,
            operation = "发布流程定义",
            risk = AuditRiskLevel.CRITICAL,
            required = true,
            targetType = "PROCESS_DEFINITION",
            targetIdArg = 0,
            captureArguments = true,
            captureResult = true)
    public ProcessDefinitionDTO publish(String id, ConfigMigrationPublishRequest request) {
        ProcessDefinitionConfig config =
                processMapper.selectByIdForUpdate(id);
        if (config == null) {
            throw new RuntimeException("Process not found: " + id);
        }
        return publishLocked(config, request);
    }

    /**
     * 发布经过预检的流程定义。
     *
     * <p>在流程配置行锁内重新执行预检，并同时验证 revision、draftHash 和 previewToken，
     * 确保正式部署的内容就是管理员预览确认的内容。</p>
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param request 本次请求，后续经校验后用于发布流程定义
     * @return 发布后的流程定义结果，供调用方继续处理
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.PUBLISH,
            operation = "发布已预检流程定义",
            risk = AuditRiskLevel.CRITICAL,
            required = true,
            targetType = "PROCESS_DEFINITION",
            targetIdArg = 0,
            captureArguments = true,
            captureResult = true)
    public ProcessDefinitionDTO publish(String id, ProcessPublishRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("PROCESS_PUBLISH_PREVIEW_REQUIRED: 发布请求不能为空");
        }
        ProcessDefinitionConfig config = processMapper.selectByIdForUpdate(id);
        if (config == null) {
            throw new RuntimeException("Process not found: " + id);
        }
        long currentRevision = revisionOf(config);
        String currentHash = draftHashOf(config);
        if (request.getExpectedRevision() == null
                || request.getExpectedRevision() != currentRevision
                || request.getExpectedDraftHash() == null
                || !MessageDigest.isEqual(
                        request.getExpectedDraftHash().getBytes(StandardCharsets.UTF_8),
                        currentHash.getBytes(StandardCharsets.UTF_8))) {
            throw draftConflict(config);
        }

        ProcessPublishPreviewDTO preview = preflightService.preview(config);
        if (!preview.publishable()) {
            throw new IllegalArgumentException(
                    "PROCESS_PUBLISH_BLOCKED: 发布预检存在 " + preview.blockerCount() + " 个阻断项");
        }
        if (request.getPreviewToken() == null || !MessageDigest.isEqual(
                request.getPreviewToken().getBytes(StandardCharsets.UTF_8),
                preview.previewToken().getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessConflictException(
                    "PROCESS_PUBLISH_PREVIEW_STALE", "流程草稿或依赖已变化，请重新执行发布预检");
        }

        ConfigMigrationPublishRequest migrationRequest = new ConfigMigrationPublishRequest();
        migrationRequest.setVersionDescription(request.getVersionDescription());
        migrationRequest.setMarkForExport(request.getMarkForExport());
        migrationRequest.setMigrationTag(request.getMigrationTag());
        return publishLocked(config, migrationRequest);
    }

    /**
     * 记录并发分支写不同业务状态的告警日志。
     *
     * <p>发布预检已把该类冲突降级为提示，正式部署不再拦截；此处不改变发布结果，
     * 只保证不经过预检的发布入口（如迁移发布）仍能在日志里留下证据。</p>
     *
     * @param processId 流程配置 ID
     * @param bpmnXml 实际部署的 BPMN XML
     */
    private void warnEntityStateWriteConflicts(String processId, String bpmnXml) {
        try {
            for (EntityTransitionStateValidator.SplitWrite conflict
                    : EntityTransitionStateValidator.inspect(bpmnXml)) {
                log.warn("流程发布存在连线状态并发写入: processId={}, element={}, message={}",
                        processId, conflict.elementId(), EntityStateWriteIssueText.message(conflict));
            }
        } catch (RuntimeException exception) {
            log.warn("流程发布连线状态检查失败，已跳过日志留痕: processId={}, reason={}",
                    processId, exception.getMessage());
        }
    }

    /**
     * 在调用方已经锁定流程配置后执行实际部署。
     *
     * @param config 配置内容，决定后续已锁定的处理规则
     * @param request 本次请求，后续经校验后用于发布已锁定
     * @return 发布后的已锁定结果，供调用方继续处理
     */
    private ProcessDefinitionDTO publishLocked(
            ProcessDefinitionConfig config,
            ConfigMigrationPublishRequest request) {
        String id = config.getId();
        
        if (config.getBpmnXml() == null || config.getBpmnXml().isEmpty()) {
            throw new RuntimeException("BPMN XML is required for publishing");
        }

        // 校验流程动作配置合法性
        flowActionDesignPort.validateForPublish(id);
        
        int newVersion = publishHistoryService.nextVersion(id);
        
        // 将 processKey 写入 XML 的 process id 属性，确保 Flowable 使用正确的 key
        String designBpmnXml =
                ProcessBpmnSynchronousExecutionNormalizer.normalize(
                        config.getBpmnXml());
        if (designBpmnXml.contains("slaConfig")) {
            designBpmnXml = bpmnPublishSanitizer.materializeLegacySlaActions(designBpmnXml);
        }
        ProcessNodeCodes.read(designBpmnXml);
        // 发布时回写归一化后的设计 XML，避免存量异步属性进入版本历史或后续回滚。
        config.setBpmnXml(designBpmnXml);
        
        nodeSyncService.syncStatusMappingsFromBpmn(id, config.getProcessKey(), designBpmnXml);
        
        String runtimeBpmnXml = bpmnPublishSanitizer.sanitize(
                designBpmnXml,
                config.getProcessKey(),
                config.getId());
        // 状态并发写入已降级为预检提示，但迁移发布等入口可能不经过预检，这里补一条日志留痕，
        // 便于事后确认“某次发布是否带着状态竞争上线”，不改变任何发布行为。
        warnEntityStateWriteConflicts(id, runtimeBpmnXml);

        // 清理历史版本中平台注入的顺序流动作监听器；运行时已由统一事件监听器接管
        runtimeBpmnXml = flowActionDesignPort.prepareBpmnForPublish(id, runtimeBpmnXml);

        // 只替换部署扩展。设计稿与历史设计快照保留节点显式设置，供下次编辑和版本还原。
        if (runtimeBpmnXml != null && (runtimeBpmnXml.contains(NodeHistoryReturnPolicy.PROPERTY)
                || runtimeBpmnXml.contains(NodeHistoryReturnPolicy.DEFAULT_PROPERTY)
                || runtimeBpmnXml.contains(NodeHistoryReturnPolicy.SNAPSHOT_PROPERTY))) {
            var previous = config.getVersion() == null || config.getVersion() < 1 ? null
                    : versionHistoryMapper.findByProcessConfigIdAndVersion(id, config.getVersion())
                            .map(ProcessVersionHistory::getDeploymentId)
                            .map(deploymentId -> flowableDeploymentService.readProcess(deploymentId, config.getProcessKey()))
                            .orElse(null);
            String targets = historyReturnPolicy.compile(runtimeBpmnXml, config.getProcessKey(), previous);
            runtimeBpmnXml = ProcessReturnPolicyBpmn.withPublishedSnapshot(runtimeBpmnXml, config.getProcessKey(), targets);
        }

        nodeSyncService.syncBpmnNodeBindings(id, designBpmnXml);

        ProcessPublishHistoryService.PublishedNodeForms publishedNodeForms =
                publishHistoryService.prepareNodeFormsSnapshot(id);
        
        Deployment deployment = flowableDeploymentService.deploy(config, runtimeBpmnXml, newVersion);
        
        ConfigMigrationPublishRequest publishRequest = request == null
                ? new ConfigMigrationPublishRequest() : request;
        ProcessVersionHistory history = publishHistoryService.recordPublish(
                config,
                designBpmnXml,
                deployment.getId(),
                newVersion,
                publishRequest.getVersionDescription(),
                publishedNodeForms);
        
        nodeSyncService.parseAndSaveNodeConfigs(id, designBpmnXml);
        // 更新主流程配置
        config.setStatus(ProcessDefinitionConfig.ProcessStatus.PUBLISHED);
        config.setVersion(newVersion);
        config.setDraftHash(draftHashOf(config));
        config.setPublishedDraftHash(config.getDraftHash());
        config.setPublishedRevision(revisionOf(config));
        config.setBasePublishedVersion(newVersion);
        processMapper.updateById(config);
        migrationAssetHandler.recordProcess(config.getId(), history.getId(), publishRequest);
        
        // 重新查询确保获取最新值
        ProcessDefinitionConfig updatedConfig = processMapper.selectById(id);
        return convertToDTO(updatedConfig);
    }
    
    /**
     * 回滚到指定版本 - 创建新版本而不是直接覆盖
     *
     * @param processId 流程ID，后续用于处理回滚截止版本时定位或关联目标
     * @param versionId 版本ID，后续用于处理回滚截止版本时定位或关联目标
     * @param reason 原因，供本方法处理回滚截止版本时使用
     * @return 处理后的回滚截止版本结果，供调用方继续处理
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.ROLLBACK,
            operation = "回滚流程版本",
            risk = AuditRiskLevel.CRITICAL,
            required = true,
            targetType = "PROCESS_DEFINITION",
            targetIdArg = 0,
            captureArguments = true,
            captureResult = true)
    public ProcessDefinitionDTO rollbackToVersion(String processId, String versionId, String reason) {
        ProcessDefinitionConfig config = processMapper.selectByIdForUpdate(processId);
        if (config == null) {
            throw new RuntimeException("Process not found: " + processId);
        }
        
        ProcessVersionHistory targetVersion = versionHistoryMapper.selectById(versionId);
        if (targetVersion == null) {
            throw new RuntimeException("Version not found: " + versionId);
        }
        
        // 使用目标版本的XML作为新版本的起点
        config.setBpmnXml(ProcessReturnPolicyBpmn.preserveDefault(config.getBpmnXml(),
                ProcessBpmnSynchronousExecutionNormalizer.normalize(
                        targetVersion.getBpmnXml())));
        config.setStatus(ProcessDefinitionConfig.ProcessStatus.DRAFT);
        config.setDraftRevision(revisionOf(config) + 1);
        config.setDraftHash(ProcessDraftHashSupport.hash(config));
        processMapper.updateById(config);
        
        log.info("Process {} rolled back to version {} for reason: {}", 
                LogValue.safe(processId), targetVersion.getVersion(), LogValue.safe(reason));
        
        return convertToDTO(config);
    }
    
    /**
     * 禁用流程定义（禁用后不能发起新实例）。
     *
     * @param id 流程定义ID
     * @return 禁用后的流程定义
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.DISABLE,
            operation = "停用流程定义",
            risk = AuditRiskLevel.CRITICAL,
            required = true,
            targetType = "PROCESS_DEFINITION",
            targetIdArg = 0,
            captureResult = true)
    public ProcessDefinitionDTO disable(String id) {
        ProcessDefinitionConfig config = processMapper.selectById(id);
        if (config == null) {
            throw new RuntimeException("Process not found: " + id);
        }
        config.setStatus(ProcessDefinitionConfig.ProcessStatus.DISABLED);
        processMapper.updateById(config);
        return convertToDTO(config);
    }
    
    /**
     * 逻辑删除指定版本（同时逻辑删除版本关联的流程动作）。
     *
     * @param versionId 版本历史记录ID
     * @throws RuntimeException 版本不存在时抛出
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.DELETE,
            operation = "删除流程版本",
            risk = AuditRiskLevel.CRITICAL,
            required = true,
            targetType = "PROCESS_VERSION",
            targetIdArg = 0)
    public void deleteVersion(String versionId) {
        ProcessVersionHistory version = versionHistoryMapper.selectById(versionId);
        if (version == null) {
            throw new RuntimeException("Version not found: " + versionId);
        }
        
        // 逻辑删除版本关联的流程动作
        flowActionDesignPort.deleteActionsByVersionId(versionId);
        
        // 逻辑删除版本记录
        version.setDeleted(1);
        versionHistoryMapper.updateById(version);
        
        log.info("Logic deleted version {}", LogValue.safe(versionId));
    }
    
    // Convert methods
    /**
     * 将流程定义配置实体转换为DTO
     *
     * @param config 配置内容，决定后续截止DTO的处理规则
     * @return 转换后的截止DTO结果，供调用方继续处理
     */
    private ProcessDefinitionDTO convertToDTO(ProcessDefinitionConfig config) {
        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setId(config.getId());
        dto.setProcessKey(config.getProcessKey());
        dto.setProcessName(config.getProcessName());
        dto.setDescription(config.getDescription());
        dto.setCategory(config.getCategory());
        dto.setDefaultTaskPriority(ProcessDefaultTaskPriorityBpmn.readDefault(config.getBpmnXml()));
        dto.setVersion(config.getVersion());
        dto.setStatus(config.getStatus());
        dto.setBpmnXml(config.getBpmnXml());
        dto.setRevision(revisionOf(config));
        dto.setDraftHash(draftHashOf(config));
        dto.setPublishedRevision(publishedRevisionOf(config));
        dto.setBasePublishedVersion(basePublishedVersionOf(config));
        dto.setHasUnpublishedChanges(
                revisionOf(config) > publishedRevisionOf(config));
        dto.setCreatedAt(config.getCreatedAt());
        dto.setUpdatedAt(config.getUpdatedAt());
        dto.setCreatedBy(config.getCreatedBy());
        
        return dto;
    }
    
    /**
     * 将版本历史实体与发布动作数量转换为 DTO，供版本列表和详情使用。
     *
     * @param version 发布版本历史记录
     * @param actionCount 该版本未删除的已发布动作数量，无动作时为零
     * @return 包含版本快照及动作数量的 DTO
     */
    private ProcessVersionHistoryDTO convertVersionToDTO(ProcessVersionHistory version, long actionCount) {
        ProcessVersionHistoryDTO dto = new ProcessVersionHistoryDTO();
        dto.setId(version.getId());
        dto.setProcessConfigId(version.getProcessConfigId());
        dto.setProcessKey(version.getProcessKey());
        dto.setProcessName(version.getProcessName());
        dto.setVersion(version.getVersion());
        dto.setVersionDescription(version.getVersionDescription());
        dto.setActionCount(actionCount);
        dto.setBpmnXml(version.getBpmnXml());
        dto.setPublishedAt(version.getPublishedAt());
        dto.setPublishedBy(version.getPublishedBy());
        dto.setDeploymentId(version.getDeploymentId());
        dto.setStatus(version.getStatus());
        return dto;
    }
    
    /**
     * 将流程定义DTO转换为配置实体
     *
     * @param dto DTO，作为 {@code config.setId} 的输入影响后续处理
     * @return 转换后的截止实体结果，供调用方继续处理
     */
    private ProcessDefinitionConfig convertToEntity(ProcessDefinitionDTO dto) {
        ProcessDefinitionConfig config = new ProcessDefinitionConfig();
        config.setId(dto.getId());
        config.setProcessKey(dto.getProcessKey());
        config.setProcessName(dto.getProcessName());
        config.setDescription(dto.getDescription());
        config.setCategory(dto.getCategory());
        config.setVersion(dto.getVersion());
        config.setStatus(dto.getStatus());
        config.setBpmnXml(dto.getBpmnXml());
        config.setCreatedBy(dto.getCreatedBy());
        return config;
    }

    /**
     * 返回兼容存量数据的当前草稿修订号。
     *
     * @param config 配置内容，决定后续修订版本的处理规则
     * @return 处理后的修订版本结果，供调用方继续处理
     */
    private long revisionOf(ProcessDefinitionConfig config) {
        return config.getDraftRevision() == null || config.getDraftRevision() < 1
                ? 1L : config.getDraftRevision();
    }

    /**
     * 返回兼容存量数据的最近发布修订号。
     *
     * @param config 配置内容，决定后续已发布修订版本的处理规则
     * @return 处理后的已发布修订版本结果，供调用方继续处理
     */
    private long publishedRevisionOf(ProcessDefinitionConfig config) {
        if (config.getPublishedRevision() != null) {
            return Math.max(config.getPublishedRevision(), 0L);
        }
        return config.getVersion() != null && config.getVersion() > 0
                ? revisionOf(config) : 0L;
    }

    /**
     * 返回当前草稿哈希；存量空值在读取时按同一算法计算。
     *
     * @param config 配置内容，决定后续草稿哈希的处理规则
     * @return 处理后的草稿哈希文本，供调用方比较或展示
     */
    private String draftHashOf(ProcessDefinitionConfig config) {
        return config.getDraftHash() == null || config.getDraftHash().isBlank()
                ? ProcessDraftHashSupport.hash(config)
                : config.getDraftHash();
    }

    /**
     * 返回当前草稿所基于的发布版本。
     *
     * @param config 配置内容，决定后续基础已发布版本的处理规则
     * @return 处理后的基础已发布版本结果，供调用方继续处理
     */
    private int basePublishedVersionOf(ProcessDefinitionConfig config) {
        if (config.getBasePublishedVersion() != null) {
            return Math.max(config.getBasePublishedVersion(), 0);
        }
        return config.getVersion() == null ? 0 : Math.max(config.getVersion(), 0);
    }

    /**
     * 构造包含服务端最新草稿的统一 409 冲突。
     *
     * @param current 当前，作为 {@code RevisionConflictException} 的输入影响后续处理
     * @return 处理后的草稿冲突结果，供调用方继续处理
     */
    private RevisionConflictException draftConflict(ProcessDefinitionConfig current) {
        return new RevisionConflictException(
                "流程草稿已被其他人或其他标签页修改，请先比较最新版本",
                convertToDTO(current));
    }
    
    /**
     * 测试节点解析（开发测试用）
     *
     * @param processConfigId 流程配置ID，后续用于处理测试{@code parse}节点集合时定位或关联目标
     */
    public void testParseNodes(String processConfigId) {
        ProcessDefinitionConfig config = processMapper.selectById(processConfigId);
        if (config == null) {
            throw new RuntimeException("Process not found");
        }
        String bpmnXml = config.getBpmnXml();
        log.info("测试解析流程 {}, BPMN XML长度: {}", LogValue.safe(processConfigId), bpmnXml.length());
        nodeSyncService.parseAndSaveNodeConfigs(processConfigId, bpmnXml);
    }
}
