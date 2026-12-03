package com.workflow.process.assignment.extension;

import com.workflow.port.system.SysPositionPort;

import com.workflow.process.assignment.application.InitiatorOrganizationSnapshotService;
import com.workflow.process.assignment.application.model.RelativeOrgPositionPreview;
import com.workflow.process.assignment.domain.RelativeOrgPositionConfig;
import com.workflow.process.assignment.application.RelativePositionPredecessor;
import com.workflow.port.entity.EntityCodeCatalogPort;
import com.workflow.port.entity.EntityUserFieldPort;
import com.workflow.port.entity.EntityUserFieldPort.EntityUserReferenceException;

import com.workflow.contracts.extension.ExtensionImplementationOrigin;
import com.workflow.port.system.model.identity.position.InitiatorOrganizationSnapshot;
import com.workflow.port.system.error.identity.position.OrganizationPositionDirectoryException;
import com.workflow.port.system.SysOrganizationPort;
import com.workflow.port.system.model.identity.position.OrganizationUnitSnapshot;
import com.workflow.port.system.model.identity.position.OrganizationUnitStateView;
import com.workflow.port.system.model.identity.position.PositionDirectoryResultCode;
import com.workflow.port.system.model.identity.position.PositionHolderResolution;
import com.workflow.port.system.model.identity.position.PositionHolderView;
import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveResult;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.port.process.error.assignment.PersonResolutionException;
import com.workflow.contracts.process.assignment.spi.PersonResolverProvider;
import com.workflow.contracts.process.assignment.model.PersonResolverConfigurationValidationRequest;
import com.workflow.contracts.process.assignment.spi.PersonResolverConfigurationValidationProvider;
import com.workflow.contracts.process.assignment.model.PersonResolverDescriptor;
import com.workflow.process.assignment.domain.RelativeOrgPositionConfig.Anchor;
import com.workflow.process.assignment.domain.RelativeOrgPositionConfig.LookupMode;
import com.workflow.process.assignment.domain.RelativeOrgPositionConfig.MultipleMatchPolicy;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 按发起时冻结的组织链，在节点激活时查询当前有效职务任职人。
 */
@Component("relativeOrgPositionPersonResolver")
public class RelativeOrgPositionPersonResolver
        implements PersonResolverProvider, PersonResolverConfigurationValidationProvider {

    private static final PersonResolverDescriptor DESCRIPTOR =
            new PersonResolverDescriptor(
                    RelativeOrgPositionConfig.RESOLVER_CODE,
                    "相对组织职务",
                    "按相对人员的组织链查找节点激活时的有效职务人员。",
                    1,
                    1,
                    Set.of(
                            PersonResolveUsage.ASSIGNEE,
                            PersonResolveUsage.CANDIDATE,
                            PersonResolveUsage.MULTI_INSTANCE),
                    descriptorSchema(),
                    false);

    private final SysOrganizationPort organizations;
    private final SysPositionPort positions;
    private final InitiatorOrganizationSnapshotService snapshotService;
    private final EntityUserFieldPort entityFields;
    private final EntityCodeCatalogPort entityCatalog;
    private final RelativePositionPredecessor predecessor;

    /**
     * 初始化相对组织位置人员解析器，保存构造参数供后续方法使用。
     *
     * @param organizations 读取组织状态和业务层级
     * @param positions 查询可用岗位与任职人
     * @param snapshotService 读取发起人冻结的组织链
     * @param entityFields 读取实体单选用户字段的元数据及已保存值
     * @param entityCatalog 校验字段属于本流程绑定的实体
     * @param predecessor 读取前序任务实际完成者
     */
    public RelativeOrgPositionPersonResolver(
            SysOrganizationPort organizations,
            SysPositionPort positions,
            InitiatorOrganizationSnapshotService snapshotService,
            EntityUserFieldPort entityFields,
            EntityCodeCatalogPort entityCatalog,
            RelativePositionPredecessor predecessor) {
        this.organizations = organizations;
        this.positions = positions;
        this.snapshotService = snapshotService;
        this.entityFields = entityFields;
        this.entityCatalog = entityCatalog;
        this.predecessor = predecessor;
    }

    /**
     * 处理实现来源，并将结果传给后续步骤。
     *
     * @return 处理后的实现来源结果，供调用方继续处理
     */
    @Override
    public ExtensionImplementationOrigin implementationOrigin() {
        return ExtensionImplementationOrigin.PLATFORM;
    }

    /**
     * 处理描述，并将结果传给后续步骤。
     *
     * @return 处理后的描述结果，供调用方继续处理
     */
    @Override
    public PersonResolverDescriptor descriptor() {
        return DESCRIPTOR;
    }

    /**
     * 生成解析器编码文本，供后续匹配或展示。
     *
     * @return 处理后的解析器编码文本，供调用方比较或展示
     */
    @Override
    public String resolverCode() {
        return RelativeOrgPositionConfig.RESOLVER_CODE;
    }

    /**
     * 发布阶段只验证静态职务与层级配置，不会尝试证明未来每个组织节点都有任职人。
     *
     * @param request 本次请求，后续经校验后用于校验相对组织位置人员解析器
     */
    @Override
    public void validate(
            PersonResolverConfigurationValidationRequest request) {
        RelativeOrgPositionConfig config =
                RelativeOrgPositionConfig.parse(request.extraParams());
        config.validateAssignmentMode(
                request.assignmentMode(), request.multiInstance());
        if (config.subject() == RelativeOrgPositionConfig.Subject.ENTITY_USER_FIELD
                && StringUtils.hasText(request.processConfigId())) {
            if (!config.entityCode().equals(entityCatalog.findEntityCodeByProcessDefinitionId(request.processConfigId()))) {
                throw new IllegalArgumentException("相对人员字段必须属于流程绑定的实体");
            }
            if (entityFields.requireUserReferenceField(config.entityCode(), config.fieldCode()).multiple()) {
                throw new IllegalArgumentException("相对人员必须使用单选用户字段");
            }
        }
        try {
            positions.requireEnabledPosition(config.positionCode());
        } catch (OrganizationPositionDirectoryException exception) {
            throw new IllegalArgumentException(
                    exception.errorCode().name() + ": " + exception.getMessage(),
                    exception);
        }
        if (config.hierarchy().mode() == LookupMode.BUSINESS_LEVEL
                && !organizations.isOrganizationBusinessLevelEnabled(
                config.hierarchy().businessLevelCode())) {
            throw new IllegalArgumentException(
                    "BUSINESS_LEVEL_NOT_FOUND: 业务层级不存在或已停用: "
                            + config.hierarchy().businessLevelCode());
        }
    }

    /**
     * 从部署 BPMN 确定相对人员来源，再按该人员的组织链查询节点激活时的任职人。
     *
     * @param request 本次请求，后续经校验后用于解析相对组织位置人员解析器
     * @return 解析后的相对组织位置人员解析器结果，供调用方继续处理
     */
    @Override
    public PersonResolveResult resolve(PersonResolveRequest request) {
        RelativeOrgPositionConfig config =
                RelativeOrgPositionConfig.parse(request.extraParams());
        InitiatorOrganizationSnapshot snapshot = subjectSnapshot(config, request);
        ResolvedPosition resolved = resolvePosition(config, snapshot);
        return new PersonResolveResult(
                resolved.holders().stream()
                        .map(PositionHolderView::username)
                        .map(com.workflow.contracts.process.assignment.model.PersonPrincipal::user)
                        .toList(),
                resolved.trace().warnings());
    }

    /** 发起人使用实例快照；其他来源在节点激活时读取人选及此时的组织目录。 */
    private InitiatorOrganizationSnapshot subjectSnapshot(RelativeOrgPositionConfig config, PersonResolveRequest request) {
        if (config.subject() == RelativeOrgPositionConfig.Subject.PROCESS_INITIATOR) {
            var snapshot = snapshotService.requireSnapshot(request.variables());
            validateInitiator(request, snapshot);
            return snapshot;
        }
        String user = switch (config.subject()) {
            case ENTITY_USER_FIELD -> requireFieldUser(config, request);
            case PREDECESSOR_HANDLER -> predecessor.requireHandler(request, config.sourceNodeId());
            case PROCESS_INITIATOR -> throw new IllegalStateException("发起人已使用实例快照");
        };
        try {
            return organizations.captureInitiatorSnapshot(user);
        } catch (OrganizationPositionDirectoryException exception) {
            throw new PersonResolutionException("RELATIVE_POSITION_SUBJECT_ORGANIZATION_UNAVAILABLE",
                    "相对人员的组织链不可用", Map.of("directoryReason", exception.errorCode().name()), exception);
        }
    }

    /** 使用持久化记录及字段元数据，避免表单变量或多选字段替代相对人员。 */
    private String requireFieldUser(RelativeOrgPositionConfig config, PersonResolveRequest request) {
        if (!config.entityCode().equals(request.entityCode()) || !StringUtils.hasText(request.entityDataId())) {
            throw new PersonResolutionException("ENTITY_CONTEXT_MISMATCH", "无法定位相对人员字段所属单据");
        }
        try {
            if (!entityFields.requireUserReferenceField(config.entityCode(), config.fieldCode()).multiple()) {
                List<String> users = entityFields.readUserKeys(config.entityCode(), request.entityDataId(), config.fieldCode());
                if (users.size() == 1) return users.get(0);
            }
        } catch (EntityUserReferenceException exception) {
            throw new PersonResolutionException(exception.reasonCode(), exception.getMessage(),
                    Map.of("fieldCode", config.fieldCode()), exception);
        }
        throw new PersonResolutionException("RELATIVE_POSITION_FIELD_USER_UNAVAILABLE", "相对人员字段须解析出一名用户",
                Map.of("fieldCode", config.fieldCode()));
    }

    /**
     * 使用样例用户捕获当前组织快照，并调用与运行时完全相同的层级和多人策略。
     *
     * @param sampleUserIdOrUsername {@code sample}用户ID或用户名，后续用于处理预览时匹配或展示
     * @param extraParams 附加参数，作为 {@code RelativeOrgPositionConfig.parse} 的输入影响后续处理
     * @return 处理后的预览结果，供调用方继续处理
     */
    public RelativeOrgPositionPreview preview(
            String sampleUserIdOrUsername,
            Map<String, Object> extraParams) {
        Map<String, Object> variables = new LinkedHashMap<>();
        snapshotService.captureTrustedSnapshot(
                variables, sampleUserIdOrUsername);
        InitiatorOrganizationSnapshot snapshot =
                snapshotService.requireSnapshot(variables);
        RelativeOrgPositionConfig config =
                RelativeOrgPositionConfig.parse(extraParams);
        ResolvedPosition resolved = resolvePosition(config, snapshot);
        List<OrganizationUnitSnapshot> chain = chainFromAnchor(
                snapshot, config.anchor());
        OrganizationUnitSnapshot anchor = chain.get(0);
        ResolutionTrace trace = resolved.trace();
        RelativeOrgPositionPreview.MatchedUnit matched = null;
        if (trace.matchedUnitId != null) {
            for (int depth = 0; depth < chain.size(); depth++) {
                OrganizationUnitSnapshot unit = chain.get(depth);
                if (trace.matchedUnitId.equals(unit.id())) {
                    matched = new RelativeOrgPositionPreview.MatchedUnit(
                            unit.id(), unit.name(), unit.type(), depth);
                    break;
                }
            }
        }
        return new RelativeOrgPositionPreview(
                anchor,
                trace.scannedUnits(),
                matched,
                resolved.holders(),
                "RESOLVED",
                null,
                null,
                trace.warnings(),
                trace.directoryRevision);
    }

    /**
     * 解析位置；输出作为后续校验或处理的输入。
     *
     * @param config 配置内容，决定后续位置的处理规则
     * @param snapshot 快照，作为 {@code chainFromAnchor} 的输入影响后续处理
     * @return 解析后的位置结果，供调用方继续处理
     */
    private ResolvedPosition resolvePosition(
            RelativeOrgPositionConfig config,
            InitiatorOrganizationSnapshot snapshot) {
        requireEnabledPosition(config.positionCode());

        List<OrganizationUnitSnapshot> chain = chainFromAnchor(
                snapshot, config.anchor());
        ResolutionTrace trace = new ResolutionTrace();
        List<PositionHolderView> holders = switch (
                config.hierarchy().mode()) {
            case SELF -> resolveExact(
                    config, chain, 0, trace);
            case FIXED_ANCESTOR -> resolveExact(
                    config,
                    chain,
                    config.hierarchy().ancestorHops(),
                    trace);
            case NEAREST_WITH_HOLDER -> resolveNearest(
                    config, chain, trace);
            case BUSINESS_LEVEL -> resolveBusinessLevel(
                    config, chain, trace);
        };
        List<PositionHolderView> selected = applyMultiplePolicy(
                config, holders, trace);
        return new ResolvedPosition(selected, trace);
    }

    /**
     * 校验{@code initiator}；不满足约束时阻止后续处理。
     *
     * @param request 本次请求，后续经校验后用于校验{@code initiator}
     * @param snapshot 快照，供本方法校验{@code initiator}时使用
     */
    private void validateInitiator(
            PersonResolveRequest request,
            InitiatorOrganizationSnapshot snapshot) {
        if (!StringUtils.hasText(request.initiatorId())) {
            throw failure(
                    "INITIATOR_NOT_FOUND",
                    "人员解析请求缺少流程发起人",
                    Map.of());
        }
        String initiator = request.initiatorId().trim();
        if (!initiator.equals(snapshot.userId())
                && !initiator.equals(snapshot.username())) {
            throw failure(
                    "ORG_SNAPSHOT_INVALID",
                    "组织快照所属用户与流程发起人不一致",
                    Map.of("initiator", initiator));
        }
    }

    /**
     * 校验并获取启用位置；不满足约束时阻止后续处理。
     *
     * @param positionCode 位置编码，后续用于校验并获取启用位置时定位或关联目标
     */
    private void requireEnabledPosition(String positionCode) {
        try {
            positions.requireEnabledPosition(positionCode);
        } catch (OrganizationPositionDirectoryException exception) {
            throw failure(
                    exception.errorCode().name(),
                    exception.getMessage(),
                    Map.of("positionCode", positionCode),
                    exception);
        }
    }

    /**
     * 整理链起始锚点数据，供调用方遍历或继续处理。
     *
     * @param snapshot 快照，作为 {@code List.copyOf} 的输入影响后续处理
     * @param anchor 锚点，供本方法处理链起始锚点时使用
     * @return 组织单元快照集合，供调用方遍历或展示
     */
    private List<OrganizationUnitSnapshot> chainFromAnchor(
            InitiatorOrganizationSnapshot snapshot,
            Anchor anchor) {
        String anchorId = anchor == Anchor.DEPARTMENT
                ? snapshot.departmentId() : snapshot.organizationId();
        if (!StringUtils.hasText(anchorId)) {
            String code = anchor == Anchor.DEPARTMENT
                    ? "INITIATOR_DEPARTMENT_MISSING"
                    : "INITIATOR_ORGANIZATION_MISSING";
            throw failure(code, "发起人缺少所需组织锚点", Map.of());
        }
        for (int index = 0; index < snapshot.units().size(); index++) {
            OrganizationUnitSnapshot unit = snapshot.units().get(index);
            if (anchorId.equals(unit.id())) {
                String expectedType = anchor == Anchor.DEPARTMENT
                        ? "dept" : "org";
                if (!expectedType.equalsIgnoreCase(unit.type())) {
                    throw failure(
                            "ORG_SNAPSHOT_INVALID",
                            "组织锚点类型与快照不一致",
                            Map.of("anchorUnitId", anchorId));
                }
                return List.copyOf(snapshot.units().subList(
                        index, snapshot.units().size()));
            }
        }
        throw failure(
                "ORG_SNAPSHOT_INVALID",
                "组织快照不包含所需锚点",
                Map.of("anchorUnitId", anchorId));
    }

    /**
     * 解析精确；输出作为后续校验或处理的输入。
     *
     * @param config 配置内容，决定后续精确的处理规则
     * @param chain 链，作为 {@code requireActiveUnit} 的输入影响后续处理
     * @param depth 深度，作为 {@code chain.get} 的输入影响后续处理
     * @param trace 追踪，作为 {@code failure} 的输入影响后续处理
     * @return 位置持有者视图集合，供调用方遍历或展示
     */
    private List<PositionHolderView> resolveExact(
            RelativeOrgPositionConfig config,
            List<OrganizationUnitSnapshot> chain,
            int depth,
            ResolutionTrace trace) {
        if (depth < 0 || depth >= chain.size()) {
            throw failure(
                    "HIERARCHY_EXHAUSTED",
                    "固定上溯层数已超过冻结组织链",
                    trace.details(config, null));
        }
        // FIXED_ANCESTOR 不能跳过已删除/停用的中间节点，因此逐边验证到目标为止。
        for (int currentDepth = 0;
                currentDepth <= depth;
                currentDepth++) {
            requireActiveUnit(chain.get(currentDepth), currentDepth, trace);
        }
        OrganizationUnitSnapshot unit = chain.get(depth);
        requireEligibleUnit(config, unit, depth, trace);
        return requireHolders(config, unit, depth, trace);
    }

    /**
     * 解析{@code nearest}；输出作为后续校验或处理的输入。
     *
     * @param config 配置内容，决定后续{@code nearest}的处理规则
     * @param chain 链，作为 {@code requireActiveUnit} 的输入影响后续处理
     * @param trace 追踪，作为 {@code requireActiveUnit} 的输入影响后续处理
     * @return 位置持有者视图集合，供调用方遍历或展示
     */
    private List<PositionHolderView> resolveNearest(
            RelativeOrgPositionConfig config,
            List<OrganizationUnitSnapshot> chain,
            ResolutionTrace trace) {
        int startLevel = config.hierarchy().startLevel();
        int maxHops = config.hierarchy().maxHops();
        // startLevel 只控制从哪一层开始查找任职人，不表示可以跳过锚点到
        // 起始层之间的组织存活性校验。
        for (int depth = 0;
                depth < startLevel && depth < chain.size();
                depth++) {
            requireActiveUnit(chain.get(depth), depth, trace);
        }
        for (int depth = startLevel;
                depth < chain.size() && depth <= maxHops;
                depth++) {
            OrganizationUnitSnapshot unit = chain.get(depth);
            requireActiveUnit(unit, depth, trace);
            if (!eligible(config, unit)) {
                trace.scanned(unit, depth, "UNIT_TYPE_SKIPPED");
                continue;
            }
            PositionHolderResolution resolution = query(
                    config, unit, depth, trace);
            if (resolution.resultCode()
                    == PositionDirectoryResultCode.NO_ACTIVE_HOLDER) {
                continue;
            }
            if (resolution.resolved()) {
                trace.matchedUnitId = unit.id();
                return resolution.holders();
            }
            throw directoryFailure(config, resolution, trace);
        }
        throw failure(
                "POSITION_NO_ACTIVE_HOLDER",
                "在允许的冻结组织链范围内未找到有效任职人",
                trace.details(config, null));
    }

    /**
     * 解析业务层级；输出作为后续校验或处理的输入。
     *
     * @param config 配置内容，决定后续业务层级的处理规则
     * @param chain 链，作为 {@code requireActiveUnit} 的输入影响后续处理
     * @param trace 追踪，作为 {@code requireEligibleUnit} 的输入影响后续处理
     * @return 位置持有者视图集合，供调用方遍历或展示
     */
    private List<PositionHolderView> resolveBusinessLevel(
            RelativeOrgPositionConfig config,
            List<OrganizationUnitSnapshot> chain,
            ResolutionTrace trace) {
        int maxHops = config.hierarchy().maxHops();
        List<Integer> matches = new ArrayList<>();
        for (int depth = 0;
                depth < chain.size() && depth <= maxHops;
                depth++) {
            OrganizationUnitSnapshot unit = chain.get(depth);
            if (StringUtils.hasText(unit.businessLevelCode())
                    && config.hierarchy().businessLevelCode()
                    .equalsIgnoreCase(unit.businessLevelCode())) {
                matches.add(depth);
            }
        }
        if (matches.isEmpty()) {
            throw failure(
                    "BUSINESS_LEVEL_NOT_FOUND",
                    "冻结组织链中不存在指定业务层级: "
                            + config.hierarchy().businessLevelCode(),
                    trace.details(config, null));
        }
        if (matches.size() > 1) {
            trace.warnings.add(
                    "DUPLICATE_BUSINESS_LEVEL_ON_PATH: "
                            + config.hierarchy().businessLevelCode());
        }
        int depth = matches.get(0);
        for (int currentDepth = 0;
                currentDepth <= depth;
                currentDepth++) {
            requireActiveUnit(chain.get(currentDepth), currentDepth, trace);
        }
        OrganizationUnitSnapshot unit = chain.get(depth);
        requireEligibleUnit(config, unit, depth, trace);
        return requireHolders(config, unit, depth, trace);
    }

    /**
     * 校验并获取持有者集合；不满足约束时阻止后续处理。
     *
     * @param config 配置内容，决定后续持有者集合的处理规则
     * @param unit 单元，作为 {@code query} 的输入影响后续处理
     * @param depth 深度，作为 {@code query} 的输入影响后续处理
     * @param trace 追踪，作为 {@code query} 的输入影响后续处理
     * @return 位置持有者视图集合，供调用方遍历或展示
     */
    private List<PositionHolderView> requireHolders(
            RelativeOrgPositionConfig config,
            OrganizationUnitSnapshot unit,
            int depth,
            ResolutionTrace trace) {
        PositionHolderResolution resolution = query(
                config, unit, depth, trace);
        if (resolution.resolved()) {
            trace.matchedUnitId = unit.id();
            return resolution.holders();
        }
        if (resolution.resultCode()
                == PositionDirectoryResultCode.NO_ACTIVE_HOLDER) {
            throw failure(
                    "POSITION_NO_ACTIVE_HOLDER",
                    "目标组织节点没有有效职务任职人",
                    trace.details(config, unit.id()));
        }
        throw directoryFailure(config, resolution, trace);
    }

    /**
     * 查询相对组织位置人员解析器；查询结果供调用方展示或继续处理。
     *
     * @param config 配置内容，决定后续相对组织位置人员解析器的处理规则
     * @param unit 单元，作为 {@code failure} 的输入影响后续处理
     * @param depth 深度，作为 {@code trace.scanned} 的输入影响后续处理
     * @param trace 追踪，作为 {@code failure} 的输入影响后续处理
     * @return 查询后的相对组织位置人员解析器结果，供调用方继续处理
     */
    private PositionHolderResolution query(
            RelativeOrgPositionConfig config,
            OrganizationUnitSnapshot unit,
            int depth,
            ResolutionTrace trace) {
        PositionHolderResolution resolution = positions
                .findCurrentHolders(
                        config.positionCode(), unit.id());
        if (resolution == null || resolution.resultCode() == null) {
            throw failure(
                    "ORG_SNAPSHOT_INVALID",
                    "组织职务目录返回了无效结果",
                    trace.details(config, unit.id()));
        }
        trace.directoryRevision = resolution.directoryRevision();
        trace.scanned(unit, depth, resolution.resultCode().name());
        return resolution;
    }

    /**
     * 构造目录失败异常，供调用方区分失败原因。
     *
     * @param config 配置内容，决定后续目录失败的处理规则
     * @param resolution 解析，作为 {@code failure} 的输入影响后续处理
     * @param trace 追踪，供本方法处理目录失败时使用
     * @return 处理后的目录失败结果，供调用方继续处理
     */
    private PersonResolutionException directoryFailure(
            RelativeOrgPositionConfig config,
            PositionHolderResolution resolution,
            ResolutionTrace trace) {
        String code = switch (resolution.resultCode()) {
            case POSITION_NOT_FOUND -> "POSITION_NOT_FOUND";
            case POSITION_DISABLED -> "POSITION_DISABLED";
            case ORGANIZATION_UNIT_NOT_FOUND,
                    ORGANIZATION_UNIT_DISABLED -> "ORG_SNAPSHOT_INVALID";
            case POSITION_UNIT_TYPE_MISMATCH -> "POSITION_UNIT_TYPE_MISMATCH";
            case RESOLVED, NO_ACTIVE_HOLDER -> "POSITION_NO_ACTIVE_HOLDER";
        };
        return failure(
                code,
                "组织职务目录查询失败: " + resolution.resultCode(),
                trace.details(config, resolution.organizationUnitId()));
    }

    /**
     * 应用{@code multiple}策略，并将结果传给后续步骤。
     *
     * @param config 配置内容，决定后续{@code multiple}策略的处理规则
     * @param rawHolders 原始持有者集合，供本方法应用{@code multiple}策略时使用
     * @param trace 追踪，作为 {@code failure} 的输入影响后续处理
     * @return 位置持有者视图集合，供调用方遍历或展示
     */
    private List<PositionHolderView> applyMultiplePolicy(
            RelativeOrgPositionConfig config,
            List<PositionHolderView> rawHolders,
            ResolutionTrace trace) {
        LinkedHashMap<String, PositionHolderView> unique =
                new LinkedHashMap<>();
        for (PositionHolderView holder : rawHolders) {
            if (holder != null && StringUtils.hasText(holder.username())) {
                unique.putIfAbsent(holder.username().trim(), holder);
            }
        }
        List<PositionHolderView> holders = List.copyOf(unique.values());
        if (holders.isEmpty()) {
            throw failure(
                    "POSITION_NO_ACTIVE_HOLDER",
                    "职务查询结果中没有可用用户",
                    trace.details(config, trace.matchedUnitId));
        }
        if (config.multipleMatchPolicy() == MultipleMatchPolicy.ALL) {
            return holders;
        }
        if (holders.size() == 1) {
            return List.of(holders.get(0));
        }

        throw failure(
                "AMBIGUOUS_POSITION_HOLDER",
                "DIRECT 职务审批无法确定唯一任职人",
                trace.details(config, trace.matchedUnitId));
    }

    /**
     * 判断{@code eligible}条件是否成立，供调用方选择后续分支。
     *
     * @param config 配置内容，决定后续{@code eligible}的处理规则
     * @param unit 单元，供本方法处理{@code eligible}时使用
     * @return {@code eligible}条件成立时为 true，否则为 false
     */
    private boolean eligible(
            RelativeOrgPositionConfig config,
            OrganizationUnitSnapshot unit) {
        return StringUtils.hasText(unit.type())
                && config.hierarchy().eligibleUnitTypes().contains(
                unit.type().trim().toLowerCase(Locale.ROOT));
    }

    /**
     * 校验并获取{@code eligible}单元；不满足约束时阻止后续处理。
     *
     * @param config 配置内容，决定后续{@code eligible}单元的处理规则
     * @param unit 单元，作为 {@code trace.scanned} 的输入影响后续处理
     * @param depth 深度，作为 {@code trace.scanned} 的输入影响后续处理
     * @param trace 追踪，作为 {@code failure} 的输入影响后续处理
     */
    private void requireEligibleUnit(
            RelativeOrgPositionConfig config,
            OrganizationUnitSnapshot unit,
            int depth,
            ResolutionTrace trace) {
        if (!eligible(config, unit)) {
            trace.scanned(unit, depth, "UNIT_TYPE_MISMATCH");
            throw failure(
                    "POSITION_UNIT_TYPE_MISMATCH",
                    "目标组织节点类型不在 eligibleUnitTypes 中",
                    trace.details(config, unit.id()));
        }
    }

    /**
     * 冻结链只冻结路由 ID，不冻结节点存活状态；每次跨越前都必须向目录确认
     * 该 ID 仍活跃，否则 Fail Closed 而不是沿冻结的上一层 ID 继续路由。
     *
     * @param frozenUnit {@code frozen}单元，作为 {@code organizations.requireActiveOrganizationUnit} 的输入影响后续处理
     * @param depth 深度，作为 {@code trace.scanned} 的输入影响后续处理
     * @param trace 追踪，供本方法校验并获取活动单元时使用
     */
    private void requireActiveUnit(
            OrganizationUnitSnapshot frozenUnit,
            int depth,
            ResolutionTrace trace) {
        final OrganizationUnitStateView current;
        try {
            current = organizations.requireActiveOrganizationUnit(
                    frozenUnit.id());
        } catch (OrganizationPositionDirectoryException exception) {
            throw failure(
                    "ORG_SNAPSHOT_INVALID",
                    exception.getMessage(),
                    Map.of(
                            "organizationUnitId", frozenUnit.id(),
                            "directoryReason", exception.errorCode().name()),
                    exception);
        }
        if (current == null
                || !frozenUnit.id().equals(current.id())
                || !frozenUnit.type().equalsIgnoreCase(current.type())) {
            throw failure(
                    "ORG_SNAPSHOT_INVALID",
                    "冻结组织节点与实时目录类型不一致",
                    Map.of("organizationUnitId", frozenUnit.id()));
        }
        trace.directoryRevision = current.directoryRevision();
        trace.scanned(frozenUnit, depth, "UNIT_ACTIVE");
    }

    /**
     * 构造失败异常，供调用方区分失败原因。
     *
     * @param code 编码，后续用于处理失败时定位或关联目标
     * @param message 消息，作为 {@code PersonResolutionException} 的输入影响后续处理
     * @param details 详情，作为 {@code PersonResolutionException} 的输入影响后续处理
     * @return 处理后的失败结果，供调用方继续处理
     */
    private PersonResolutionException failure(
            String code,
            String message,
            Map<String, Object> details) {
        return new PersonResolutionException(code, message, details);
    }

    /**
     * 构造失败异常，供调用方区分失败原因。
     *
     * @param code 编码，后续用于处理失败时定位或关联目标
     * @param message 消息，作为 {@code PersonResolutionException} 的输入影响后续处理
     * @param details 详情，作为 {@code PersonResolutionException} 的输入影响后续处理
     * @param cause 原因，作为 {@code PersonResolutionException} 的输入影响后续处理
     * @return 处理后的失败结果，供调用方继续处理
     */
    private PersonResolutionException failure(
            String code,
            String message,
            Map<String, Object> details,
            Throwable cause) {
        return new PersonResolutionException(code, message, details, cause);
    }

    /**
     * 整理描述结构数据，供调用方遍历或继续处理。
     *
     * @return 描述结构键值结果，供调用方继续处理
     */
    private static Map<String, Object> descriptorSchema() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("schemaVersion", RelativeOrgPositionConfig.SCHEMA_VERSION);
        schema.put("subject", java.util.Arrays.stream(RelativeOrgPositionConfig.Subject.values()).map(Enum::name).toList());
        schema.put("subjectParameters", Map.of(
                "ENTITY_USER_FIELD", List.of("entityCode", "fieldCode"),
                "PREDECESSOR_HANDLER", List.of("sourceNodeId")));
        schema.put("anchor", List.of("DEPARTMENT", "ORGANIZATION"));
        schema.put("lookupModes", List.of(
                "SELF",
                "FIXED_ANCESTOR",
                "NEAREST_WITH_HOLDER",
                "BUSINESS_LEVEL"));
        schema.put("multipleMatchPolicies", List.of(
                "ERROR", "ALL"));
        return Map.copyOf(schema);
    }

    /** 将扫描轨迹保留在结构化失败中，便于 incident 处置和试算解释。 */
    private static final class ResolutionTrace {
        private final List<RelativeOrgPositionPreview.ScannedUnit> scannedUnits =
                new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();
        private String matchedUnitId;
        private String directoryRevision;

        /**
         * 处理{@code scanned}，并将结果传给后续步骤。
         *
         * @param unit 单元，作为 {@code RelativeOrgPositionPreview.ScannedUnit} 的输入影响后续处理
         * @param depth 深度，供本方法处理{@code scanned}时使用
         * @param result 结果，供本方法处理{@code scanned}时使用
         */
        private void scanned(
                OrganizationUnitSnapshot unit,
                int depth,
                String result) {
            RelativeOrgPositionPreview.ScannedUnit value =
                    new RelativeOrgPositionPreview.ScannedUnit(
                            unit.id(), unit.name(), unit.type(), depth, result);
            // 活跃性检查与任职查询是同一层的两个阶段，试算轨迹只保留最终状态。
            for (int index = 0; index < scannedUnits.size(); index++) {
                RelativeOrgPositionPreview.ScannedUnit previous =
                        scannedUnits.get(index);
                if (previous.depth() == depth
                        && previous.id().equals(unit.id())) {
                    scannedUnits.set(index, value);
                    return;
                }
            }
            scannedUnits.add(value);
        }

        /**
         * 整理{@code scanned}{@code units}数据，供调用方遍历或继续处理。
         *
         * @return 相对组织位置预览集合，供调用方遍历或展示
         */
        private List<RelativeOrgPositionPreview.ScannedUnit> scannedUnits() {
            return List.copyOf(scannedUnits);
        }

        /**
         * 整理{@code warnings}数据，供调用方遍历或继续处理。
         *
         * @return 解析追踪集合，供调用方遍历或展示
         */
        private List<String> warnings() {
            return List.copyOf(warnings);
        }

        /**
         * 整理详情数据，供调用方遍历或继续处理。
         *
         * @param config 配置内容，决定后续详情的处理规则
         * @param unitId 单元ID，后续用于处理详情时定位或关联目标
         * @return 详情键值结果，供调用方继续处理
         */
        private Map<String, Object> details(
                RelativeOrgPositionConfig config,
                String unitId) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("positionCode", config.positionCode());
            details.put("lookupMode", config.hierarchy().mode().name());
            details.put("organizationUnitId", unitId);
            details.put(
                    "scannedUnits",
                    scannedUnits.stream()
                            .map(value -> value.depth()
                                    + ":" + value.id()
                                    + ":" + value.result())
                            .toList());
            details.put("directoryRevision", directoryRevision);
            return details;
        }
    }

    /**
     * 封装已解析位置的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param holders 持有者集合，保存在对象中供后续校验、查询或展示
     * @param trace 追踪，保存在对象中供后续校验、查询或展示
     */
    private record ResolvedPosition(
            List<PositionHolderView> holders,
            ResolutionTrace trace) {
    }
}
