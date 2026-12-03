package com.workflow.process.assignment.infrastructure.flowable;

import com.workflow.process.assignment.domain.AllEnabledUserAssignment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.contracts.process.assignment.model.PersonPrincipal;
import com.workflow.contracts.process.assignment.model.PersonPrincipalType;
import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.port.process.error.assignment.PersonResolutionException;
import com.workflow.process.assignment.application.PersonResolverRuntimeService;
import com.workflow.process.assignment.application.LegacyMultiInstanceAssignmentParser;
import com.workflow.process.assignment.application.LegacyMultiInstanceAssignmentParser.LegacyAssignment;
import com.workflow.process.assignment.application.NodeAssignmentReferenceResolver;
import com.workflow.process.assignment.application.NodeAssignmentReferenceResolver.ResolvedAssignment;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessVersionHistoryMapper;
import com.workflow.process.engine.infrastructure.flowable.ConfiguredTaskPropertyReader;
import com.workflow.process.task.application.nextapproval.model.NextApproverOverride;
import com.workflow.process.task.application.nextapproval.NextApproverOverrideStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEventListener;
import org.flowable.common.engine.api.delegate.event.FlowableEntityEvent;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.bpmn.model.UserTask;
import org.flowable.task.api.Task;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 在用户任务创建时调用受控人员解析器分配办理人。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PersonResolverTaskAssignmentListener
        implements FlowableEventListener {

    private final ProcessVersionHistoryMapper processVersionMapper;
    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final TaskService taskService;
    private final PersonResolverRuntimeService resolverRuntimeService;
    private final ObjectMapper objectMapper;

    @Autowired
    private NextApproverOverrideStore nextApproverOverrideStore;

    /** 部署内节点引用解析器；required=false 仅兼容直接构造的旧测试。 */
    @Autowired(required = false)
    private NodeAssignmentReferenceResolver nodeReferenceResolver;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.workflow.process.assignment.application.EmptyAssigneePolicyService emptyAssigneePolicyService;

    /**
     * 响应事件阶段的回调，并将结果传给后续处理。
     *
     * @param event 事件，供本方法处理事件时使用
     */
    @Override
    public void onEvent(FlowableEvent event) {
        if (event.getType() == null
                || !"TASK_CREATED".equals(event.getType().name())
                || !(event instanceof FlowableEntityEvent entityEvent)
                || !(entityEvent.getEntity() instanceof Task task)) {
            return;
        }
        try {
            assign(task);
        } catch (RequiredAssignmentException exception) {
            log.error(
                    "安全关键人员分配失败，将回滚任务创建: taskId={}, nodeId={}, message={}",
                    task.getId(),
                    task.getTaskDefinitionKey(),
                    exception.getMessage(),
                    exception);
            throw exception;
        } catch (Exception exception) {
            log.error(
                    "人员解析器分配任务失败: taskId={}, nodeId={}, message={}",
                    task.getId(),
                    task.getTaskDefinitionKey(),
                    exception.getMessage(),
                    exception);
        }
    }

    /**
     * 处理{@code assign}，并将结果传给后续步骤。
     *
     * @param task 任务，作为 {@code nextApproverOverrideStore.consumeForTask} 的输入影响后续处理
     * @throws IllegalStateException 当前业务状态不允许继续处理时抛出
     * @throws Exception 下游操作失败时向调用方传递
     */
    @SuppressWarnings("unchecked")
    private void assign(Task task) throws Exception {
        if (nextApproverOverrideStore != null) {
            try {
                NextApproverOverride override =
                        nextApproverOverrideStore.consumeForTask(task);
                if (override != null) {
                    if (override.usernames().isEmpty()) {
                        throw new IllegalStateException(
                                "覆盖审批人列表为空");
                    }
                    applyResolvedUsers(task, override.usernames(), override.assignmentMode());
                    log.info(
                            "已消费下一审批人覆盖: sourceTaskId={}, taskId={}, nodeId={}, assignmentMode={}, userCount={}",
                            override.sourceTaskId(),
                            task.getId(),
                            task.getTaskDefinitionKey(),
                            override.assignmentMode(),
                            override.usernames().size());
                    return;
                }
            } catch (RuntimeException exception) {
                throw new OverrideApplicationException(
                        "应用下一审批人覆盖失败", exception);
            }
        }

        String processDefinitionId = task.getProcessDefinitionId();
        ProcessDefinition definition = repositoryService
                .createProcessDefinitionQuery()
                .processDefinitionId(processDefinitionId)
                .singleResult();
        if (definition == null) {
            log.warn(
                    "人员解析器跳过未知流程定义: taskId={}, processDefinitionId={}",
                    task.getId(),
                    processDefinitionId);
            return;
        }
        String processKey = definition.getKey();
        String processConfigId = publishedProcessConfigId(definition);
        BpmnModel bpmnModel = repositoryService.getBpmnModel(
                processDefinitionId);
        FlowElement element = bpmnModel == null
                || bpmnModel.getMainProcess() == null
                ? null
                : bpmnModel.getMainProcess().getFlowElement(
                        task.getTaskDefinitionKey(), true);
        if (!(element instanceof UserTask userTask)) {
            return;
        }
        if (userTask.hasMultiInstanceLoopCharacteristics()) {
            return;
        }
        String configDocument = ConfiguredTaskPropertyReader.read(
                userTask, "assigneeConfig");
        if (!StringUtils.hasText(configDocument)) {
            if (resolveCurrentAssignment(task).isEmpty()) {
                handleEmptyAssignment(task, bpmnModel, Map.of(), processConfigId, processKey,
                        "EMPTY_CONFIGURATION", "Task has no effective assignee configuration");
            }
            return;
        }
        Map<String, Object> assigneeConfig;
        try {
            assigneeConfig = objectMapper.readValue(
                    configDocument, Map.class);
        } catch (Exception exception) {
            if (NextApproverAssignmentRequirement.requiresFailClosed(
                    configDocument)) {
                throw new RequiredAssignmentException(
                        "安全关键节点人员配置无法解析",
                        exception);
            }
            throw exception;
        }
        int assignmentVersion;
        try {
            assignmentVersion = assignmentConfigVersion(assigneeConfig);
        } catch (IllegalArgumentException exception) {
            throw new RequiredAssignmentException(
                    "assignmentConfigVersion 必须是整数",
                    exception);
        }
        if (assigneeConfig.containsKey("assignmentConfigVersion")
                && assignmentVersion != 2) {
            throw new RequiredAssignmentException(
                    "不支持的 assignmentConfigVersion: "
                            + assignmentVersion,
                    null);
        }
        boolean visible = NextApproverAssignmentRequirement.isRequired(
                assigneeConfig);
        boolean editable = NextApproverAssignmentRequirement.isEditable(
                assigneeConfig);
        if (editable && !visible) {
            throw new RequiredAssignmentException(
                    "下一审批人可修改时必须同时允许展示",
                    null);
        }
        boolean strictAssignment = assignmentVersion == 2
                || visible
                || editable;
        boolean claim = "CLAIM".equals(assigneeConfig.get("handlingMode"));
        ResolvedAssignment resolvedAssignment;
        try {
            resolvedAssignment = nodeReferenceResolver().resolve(
                    bpmnModel, userTask, assigneeConfig);
        } catch (RuntimeException exception) {
            if (strictAssignment
                    || NodeAssignmentReferenceResolver.isNodeReference(
                    assigneeConfig)) {
                throw new RequiredAssignmentException(
                        "安全关键节点无法解析审批人节点引用",
                        exception);
            }
            throw exception;
        }
        Map<String, Object> effectiveConfig =
                new LinkedHashMap<>(resolvedAssignment.assigneeConfig());
        // 引用只复用人员来源，空办理人策略属于当前节点。不能把源节点的
        // 兜底、负责人或重试设置带过来，也不能丢失当前节点的显式覆盖。
        effectiveConfig.remove("emptyAssigneeStrategy");
        if (assigneeConfig.containsKey("emptyAssigneeStrategy")) {
            effectiveConfig.put("emptyAssigneeStrategy", assigneeConfig.get("emptyAssigneeStrategy"));
        }
        int effectiveVersion;
        try {
            effectiveVersion = assignmentConfigVersion(effectiveConfig);
        } catch (IllegalArgumentException exception) {
            throw new RequiredAssignmentException(
                    "被引用节点 assignmentConfigVersion 必须是整数",
                    exception);
        }
        if (effectiveConfig.containsKey("assignmentConfigVersion")
                && effectiveVersion != 2) {
            throw new RequiredAssignmentException(
                    "被引用节点使用不支持的 assignmentConfigVersion: "
                            + effectiveVersion,
                    null);
        }
        String type = normalizeAssignmentType(
                effectiveConfig.get("assigneeType"));

        if (AllEnabledUserAssignment.SOURCE.equals(type)) {
            if (!claim || resolvedAssignment.referenced() || visible || editable) {
                throw new RequiredAssignmentException("全部启用用户只用于本节点的共享抢占任务", null);
            }
            // 每条任务只挂一条候选范围，用户启停与新增由访问时的目录状态决定。
            try {
                clearDefaultAssignments(task.getId());
                taskService.addCandidateGroup(task.getId(), AllEnabledUserAssignment.CANDIDATE_GROUP);
            } catch (RuntimeException exception) {
                throw new RequiredAssignmentException("无法写入抢占任务的全员候选范围", exception);
            }
            return;
        }

        if (resolvedAssignment.referenced()) {
            try {
                Map<String, Object> variables = runtimeService.getVariables(
                        task.getProcessInstanceId());
                List<String> users = resolveReferencedUsers(
                        task,
                        processConfigId,
                        resolvedAssignment.sourceTask(),
                        effectiveConfig,
                        effectiveVersion,
                        variables);
                if (users.isEmpty()) {
                    handleEmptyAssignment(task, bpmnModel, effectiveConfig, processConfigId, processKey,
                            "EMPTY_RESOLUTION", "Assignee resolver returned no users");
                    return;
                }
                applyResolvedUsers(
                        task,
                        users,
                        claim ? "CLAIM" : NodeAssignmentReferenceResolver.assignmentMode(
                                userTask,
                                resolvedAssignment.sourceTask(),
                                effectiveConfig));
                log.info(
                        "按部署节点引用分配任务: taskId={}, nodeId={}, referencedNodeId={}, userCount={}",
                        task.getId(),
                        task.getTaskDefinitionKey(),
                        resolvedAssignment.sourceTask().getId(),
                        users.size());
                return;
            } catch (PersonResolutionException exception) {
                handleEmptyAssignment(
                        task,
                        bpmnModel,
                        effectiveConfig,
                        processConfigId,
                        processKey,
                        exception.reasonCode(),
                        exception.getMessage());
                return;
            } catch (RuntimeException exception) {
                throw new RequiredAssignmentException(
                        "安全关键节点无法应用被引用节点的办理人规则",
                        exception);
            }
        }
        if (!"interface".equalsIgnoreCase(type)
                && !"resolver".equalsIgnoreCase(type)) {
            // 未接入新策略的历史宽松节点保留原兼容行为；一旦节点或流程显式
            // 配置策略，就与 v2 节点共用下方运行时校验。
            if (!strictAssignment
                    && !effectiveConfig.containsKey("emptyAssigneeStrategy")
                    && !StringUtils.hasText(ConfiguredTaskPropertyReader.read(
                            bpmnModel.getMainProcess(), "emptyAssigneeDefault"))) {
                return;
            }
            // 固定人员和组同样可能停用或失去成员，必须走版本快照中的策略。
            // 安全默认仍为 BLOCK_PUBLISH；显式配置的事件和兜底不应被 v2 强校验绕过。
            try {
                List<String> users = resolveCurrentAssignment(task);
                if (users.isEmpty()) {
                    handleEmptyAssignment(task, bpmnModel, effectiveConfig, processConfigId, processKey,
                            "EMPTY_STATIC_ASSIGNMENT", "节点没有有效的实际办理人或候选人");
                } else if (claim) {
                    applyResolvedUsers(task, users, "CLAIM");
                }
            } catch (RequiredAssignmentException exception) {
                throw exception;
            } catch (RuntimeException exception) {
                throw new RequiredAssignmentException(
                        "校验节点实际办理人失败", exception);
            }
            return;
        }
        String resolverCode = firstText(
                effectiveConfig.get("resolverCode"),
                effectiveConfig.get("interfaceName"));
        try {
            if (!resolverRuntimeService.supportsConfigured(
                    resolverCode, PersonResolveUsage.ASSIGNEE)) {
                throw new IllegalArgumentException(
                        "人员接口未注册、未启用或不支持办理人用途: "
                                + resolverCode);
            }

            Map<String, Object> variables =
                    runtimeService.getVariables(
                            task.getProcessInstanceId());
            Map<String, Object> extraParams =
                    mapValue(effectiveConfig.get("extraParams"));
            List<String> users = resolverRuntimeService.resolveUsernames(
                    resolverCode,
                    new PersonResolveRequest(
                            1,
                            text(variables.get("traceId")),
                            "ASSIGNEE:" + task.getId(),
                            PersonResolveUsage.ASSIGNEE,
                            processConfigId,
                            task.getProcessDefinitionId(),
                            task.getProcessInstanceId(),
                            firstText(
                                    variables.get("businessKey"),
                                    variables.get("entityDataId")),
                            task.getTaskDefinitionKey(),
                            task.getName(),
                            task.getId(),
                            text(variables.get("entityCode")),
                            text(variables.get("entityDataId")),
                            firstText(
                                    variables.get("startUserId"),
                                    variables.get("submitterId"),
                                    variables.get("initiator")),
                            null,
                            variables,
                            mapValue(variables.get("entityData")),
                            extraParams));
            if (users.isEmpty()) {
                handleEmptyAssignment(task, bpmnModel, effectiveConfig, processConfigId, processKey,
                        "EMPTY_RESOLUTION", "Assignee resolver returned no users");
                return;
            }
            String assignmentMode = claim ? "CLAIM" : firstText(
                    effectiveConfig.get("assignmentMode"), "DIRECT");
            applyResolvedUsers(task, users, assignmentMode);
            log.info(
                    "人员解析器分配任务完成: resolverCode={}, processKey={}, processInstanceId={}, taskId={}, nodeId={}, assignmentMode={}, userCount={}",
                    resolverCode,
                    processKey,
                    task.getProcessInstanceId(),
                    task.getId(),
                    task.getTaskDefinitionKey(),
                    assignmentMode,
                    users.size());
        } catch (PersonResolutionException exception) {
            handleEmptyAssignment(
                    task,
                    bpmnModel,
                    effectiveConfig,
                    processConfigId,
                    processKey,
                    exception.reasonCode(),
                    exception.getMessage());
        } catch (RuntimeException exception) {
            if (strictAssignment) {
                throw new RequiredAssignmentException(
                        "安全关键节点无法解析默认办理人",
                        exception);
            }
            throw exception;
        }
    }

    /**
     * 生成已发布流程配置ID文本，供后续匹配或展示。
     *
     * @param definition 定义，作为 {@code findByDeploymentId} 的输入影响后续处理
     * @return 处理后的已发布流程配置ID文本，供调用方比较或展示
     */
    private String publishedProcessConfigId(
            ProcessDefinition definition) {
        if (definition == null
                || !StringUtils.hasText(definition.getDeploymentId())) {
            return null;
        }
        return processVersionMapper
                .findByDeploymentId(definition.getDeploymentId())
                .map(history -> history.getProcessConfigId())
                .orElse(null);
    }

    /**
     * 将被引用节点的 legacy/v2 静态规则或受控解析器展开为本地用户名。
     * 解析器用途由当前任务决定为 ASSIGNEE，不能继承源节点的多实例属性。
     *
     * @param currentTask 当前任务，写入当前任务信息供后续待办展示和状态同步
     * @param processConfigId 流程配置ID，后续用于解析已引用用户集合时定位或关联目标
     * @param sourceTask 来源任务，作为 {@code IllegalArgumentException} 的输入影响后续处理
     * @param config 配置内容，决定后续已引用用户集合的处理规则
     * @param assignmentVersion 分配版本，供本方法解析已引用用户集合时使用
     * @param variables 流程变量，后续传给流程引擎或规则求值器使用
     * @return 人员解析器任务分配监听器集合，供调用方遍历或展示
     */
    private List<String> resolveReferencedUsers(
            Task currentTask,
            String processConfigId,
            UserTask sourceTask,
            Map<String, Object> config,
            int assignmentVersion,
            Map<String, Object> variables) {
        LegacyAssignment legacy =
                LegacyMultiInstanceAssignmentParser.parse(config);
        if (assignmentVersion < 2
                && sourceTask.hasMultiInstanceLoopCharacteristics()
                && legacy.effective()) {
            if (legacy.resolver()) {
                return resolveReferencedResolverUsers(
                        currentTask,
                        processConfigId,
                        legacy.resolverCode(),
                        legacy.resolverExtraParams(),
                        variables);
            }
            List<PersonPrincipal> principals = new ArrayList<>();
            legacy.userKeys().forEach(value -> principals.add(
                    PersonPrincipal.user(value)));
            legacy.groupKeys().forEach(value -> principals.add(
                    new PersonPrincipal(PersonPrincipalType.GROUP, value)));
            legacy.roleKeys().forEach(value -> principals.add(
                    new PersonPrincipal(PersonPrincipalType.ROLE, value)));
            return resolverRuntimeService.resolvePrincipalUsernames(
                    principals);
        }

        String type = normalizeAssignmentType(
                config.get("assigneeType"));
        if ("resolver".equals(type)) {
            return resolveReferencedResolverUsers(
                    currentTask,
                    processConfigId,
                    firstText(
                            config.get("resolverCode"),
                            config.get("interfaceName")),
                    mapValue(config.get("extraParams")),
                    variables);
        }
        if (NodeAssignmentReferenceResolver.isNodeReference(config)) {
            throw new IllegalArgumentException(
                    "被引用节点引用链未完全解析: " + sourceTask.getId());
        }

        List<PersonPrincipal> principals = new ArrayList<>();
        if (literalSourceAssignment(sourceTask.getAssignee())) {
            principals.add(PersonPrincipal.user(
                    sourceTask.getAssignee().trim()));
        } else if (StringUtils.hasText(sourceTask.getAssignee())
                && !sourceTask.hasMultiInstanceLoopCharacteristics()) {
            throw new IllegalArgumentException(
                    "被引用节点的 BPMN assignee 是动态表达式: "
                            + sourceTask.getId());
        }
        if ("user".equals(type) || "candidate".equals(type)) {
            addPrincipals(
                    principals,
                    config.get("assigneeValue"),
                    PersonPrincipalType.USER);
            addPrincipals(
                    principals,
                    config.get("candidateUsers"),
                    PersonPrincipalType.USER);
        } else if ("group".equals(type)) {
            addPrincipals(
                    principals,
                    config.get("assigneeValue"),
                    PersonPrincipalType.GROUP);
        } else if ("role".equals(type)) {
            addPrincipals(
                    principals,
                    config.get("assigneeValue"),
                    PersonPrincipalType.ROLE);
        }
        if (sourceTask.getCandidateUsers() != null) {
            for (String value : sourceTask.getCandidateUsers()) {
                requireLiteralReferenceValue(
                        sourceTask, value, "candidateUsers");
                if (StringUtils.hasText(value)) {
                    principals.add(PersonPrincipal.user(value.trim()));
                }
            }
        }
        if (sourceTask.getCandidateGroups() != null) {
            for (String value : sourceTask.getCandidateGroups()) {
                requireLiteralReferenceValue(
                        sourceTask, value, "candidateGroups");
                if (StringUtils.hasText(value)) {
                    addGroupOrRolePrincipal(principals, value.trim());
                }
            }
        }
        addGroupOrRolePrincipals(
                principals, config.get("candidateGroups"));
        return resolverRuntimeService.resolvePrincipalUsernames(
                principals);
    }

    /**
     * 解析已引用解析器用户集合；输出作为后续校验或处理的输入。
     *
     * @param task 任务，供本方法解析已引用解析器用户集合时使用
     * @param processConfigId 流程配置ID，后续用于解析已引用解析器用户集合时定位或关联目标
     * @param resolverCode 解析器编码，后续用于解析已引用解析器用户集合时定位或关联目标
     * @param extraParams 附加参数，供本方法解析已引用解析器用户集合时使用
     * @param variables 流程变量，后续传给流程引擎或规则求值器使用
     * @return 人员解析器任务分配监听器集合，供调用方遍历或展示
     */
    private List<String> resolveReferencedResolverUsers(
            Task task,
            String processConfigId,
            String resolverCode,
            Map<String, Object> extraParams,
            Map<String, Object> variables) {
        resolverRuntimeService.requireConfigured(
                resolverCode, PersonResolveUsage.ASSIGNEE);
        return resolverRuntimeService.resolveUsernames(
                resolverCode,
                new PersonResolveRequest(
                        1,
                        text(variables.get("traceId")),
                        "ASSIGNEE:" + task.getId(),
                        PersonResolveUsage.ASSIGNEE,
                        processConfigId,
                        task.getProcessDefinitionId(),
                        task.getProcessInstanceId(),
                        firstText(
                                variables.get("businessKey"),
                                variables.get("entityDataId")),
                        task.getTaskDefinitionKey(),
                        task.getName(),
                        task.getId(),
                        text(variables.get("entityCode")),
                        text(variables.get("entityDataId")),
                        firstText(
                                variables.get("startUserId"),
                                variables.get("submitterId"),
                                variables.get("initiator")),
                        null,
                        variables,
                        mapValue(variables.get("entityData")),
                        extraParams));
    }

    /**
     * 应用已解析用户集合，并将结果传给后续步骤。
     *
     * @param task 任务，作为 {@code clearDefaultAssignments} 的输入影响后续处理
     * @param users 用户集合，供本方法应用已解析用户集合时使用
     * @param assignmentMode 分配模式标识，决定后续已解析用户集合采用的处理分支
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private void applyResolvedUsers(
            Task task,
            List<String> users,
            String assignmentMode) {
        String normalizedMode = StringUtils.hasText(assignmentMode)
                ? assignmentMode.trim().toUpperCase(Locale.ROOT)
                : "DIRECT";
        if ("CLAIM".equals(normalizedMode)) {
            // 抢占始终保留一条任务，按进入节点时解析出的有效人数决定是否直接分配。
            normalizedMode = users.size() == 1 ? "DIRECT" : "CANDIDATE";
        }
        if (!"DIRECT".equals(normalizedMode)
                && !"CANDIDATE".equals(normalizedMode)) {
            // 普通任务只有两种可验证的分配语义；未知值不能
            // 降级成 DIRECT，否则配置拼写会意外绑定第一人。
            throw new IllegalArgumentException(
                    "不支持的普通任务 assignmentMode: "
                            + assignmentMode);
        }
        clearDefaultAssignments(task.getId());
        if ("CANDIDATE".equals(normalizedMode)) {
            users.forEach(user -> taskService.addCandidateUser(
                    task.getId(), user));
            return;
        }
        taskService.setAssignee(task.getId(), users.get(0));
        users.stream().skip(1).forEach(user ->
                taskService.addCandidateUser(task.getId(), user));
    }

    /**
     * 添加{@code principals}；结果供后续流程传递或持久化。
     *
     * @param principals {@code principals}，供本方法添加{@code principals}时使用
     * @param raw 待添加{@code principals}的原始输入，结果供调用方继续使用
     * @param type 类型标识，决定后续{@code principals}采用的处理分支
     */
    private void addPrincipals(
            List<PersonPrincipal> principals,
            Object raw,
            PersonPrincipalType type) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        addCsv(values, raw);
        for (String value : values) {
            principals.add(new PersonPrincipal(type, value));
        }
    }

    /**
     * 添加分组或角色{@code principals}；结果供后续流程传递或持久化。
     *
     * @param principals {@code principals}，作为 {@code values.forEach} 的输入影响后续处理
     * @param raw 待添加分组或角色{@code principals}的原始输入，结果供调用方继续使用
     */
    private void addGroupOrRolePrincipals(
            List<PersonPrincipal> principals,
            Object raw) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        addCsv(values, raw);
        values.forEach(value -> addGroupOrRolePrincipal(
                principals, value));
    }

    /**
     * 添加分组或角色{@code principal}；结果供后续流程传递或持久化。
     *
     * @param principals {@code principals}，供本方法添加分组或角色{@code principal}时使用
     * @param value 待添加分组或角色{@code principal}的原始输入，结果供调用方继续使用
     */
    private void addGroupOrRolePrincipal(
            List<PersonPrincipal> principals,
            String value) {
        if (value.startsWith("ROLE_")) {
            principals.add(new PersonPrincipal(
                    PersonPrincipalType.ROLE, value.substring(5)));
        } else {
            principals.add(new PersonPrincipal(
                    PersonPrincipalType.GROUP, value));
        }
    }

    /**
     * 添加CSV；结果供后续流程传递或持久化。
     *
     * @param target 目标，供本方法添加CSV时使用
     * @param raw 待添加CSV的原始输入，结果供调用方继续使用
     */
    private void addCsv(Set<String> target, Object raw) {
        if (raw instanceof Iterable<?> values) {
            for (Object value : values) {
                String item = text(value);
                if (StringUtils.hasText(item)) {
                    target.add(item.trim());
                }
            }
            return;
        }
        String value = text(raw);
        if (!StringUtils.hasText(value)) {
            return;
        }
        for (String item : value.split(",")) {
            if (StringUtils.hasText(item)) {
                target.add(item.trim());
            }
        }
    }

    /**
     * 判断字面值来源分配条件是否成立，供调用方选择后续分支。
     *
     * @param value 待处理字面值来源分配的原始输入，结果供调用方继续使用
     * @return 字面值来源分配条件成立时为 true，否则为 false
     */
    private boolean literalSourceAssignment(String value) {
        return StringUtils.hasText(value)
                && !value.contains("${")
                && !value.contains("#{");
    }

    /**
     * 校验并获取字面值引用值；不满足约束时阻止后续处理。
     *
     * @param sourceTask 来源任务，作为 {@code IllegalArgumentException} 的输入影响后续处理
     * @param value 待校验并获取字面值引用值的原始输入，结果供调用方继续使用
     * @param field 字段，作为 {@code IllegalArgumentException} 的输入影响后续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private void requireLiteralReferenceValue(
            UserTask sourceTask,
            String value,
            String field) {
        if (StringUtils.hasText(value)
                && (value.contains("${") || value.contains("#{"))) {
            throw new IllegalArgumentException(
                    "被引用节点的 BPMN " + field
                            + " 是动态表达式: " + sourceTask.getId());
        }
    }

    /**
     * 规范化分配类型；输出作为后续校验或处理的输入。
     *
     * @param value 待规范化分配类型的原始输入，结果供调用方继续使用
     * @return 规范化后的分配类型文本，供调用方比较或展示
     */
    private String normalizeAssignmentType(Object value) {
        String type = text(value);
        if (!StringUtils.hasText(type)) {
            return "";
        }
        String normalized = type.trim().toLowerCase(Locale.ROOT);
        return "interface".equals(normalized)
                ? "resolver" : normalized;
    }

    /**
     * 处理节点引用解析器，并将结果传给后续步骤。
     *
     * @return 处理后的节点引用解析器结果，供调用方继续处理
     */
    private NodeAssignmentReferenceResolver nodeReferenceResolver() {
        if (nodeReferenceResolver != null) {
            return nodeReferenceResolver;
        }
        return new NodeAssignmentReferenceResolver(objectMapper);
    }

    /**
     * 覆盖人员必须替换而非叠加 BPMN 创建任务时生成的默认分配。
     *
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     */
    private void clearDefaultAssignments(String taskId) {
        taskService.setAssignee(taskId, null);
        List<IdentityLink> identityLinks =
                taskService.getIdentityLinksForTask(taskId);
        if (identityLinks == null) {
            return;
        }
        // Flowable 的实现可能返回由命令上下文管理的 live list；循环内删除
        // identity link 会同步修改该集合，因此必须先建立快照。
        for (IdentityLink identityLink : new ArrayList<>(identityLinks)) {
            if (identityLink == null
                    || !"candidate".equalsIgnoreCase(
                    identityLink.getType())) {
                continue;
            }
            if (StringUtils.hasText(identityLink.getUserId())) {
                taskService.deleteCandidateUser(
                        taskId, identityLink.getUserId());
            }
            if (StringUtils.hasText(identityLink.getGroupId())) {
                taskService.deleteCandidateGroup(
                        taskId, identityLink.getGroupId());
            }
        }
    }

    /**
     * 解析 Flowable 已创建任务的有效办理人，供空办理人策略和抢占分配使用。
     * 仅检查运行时事实，不信任配置 JSON 中尚未落到任务上的默认值。
     *
     * @param task 任务，作为 {@code resolverRuntimeService.resolvePrincipalUsernames} 的输入影响后续处理
     * @return 展开并去重后的启用用户列表
     */
    private List<String> resolveCurrentAssignment(Task task) {
        if (StringUtils.hasText(task.getAssignee())) {
            return resolverRuntimeService.resolvePrincipalUsernames(
                    List.of(PersonPrincipal.user(
                            task.getAssignee())));
        }
        List<IdentityLink> identityLinks =
                taskService.getIdentityLinksForTask(task.getId());
        if (identityLinks == null) {
            return List.of();
        }
        List<PersonPrincipal> principals = new ArrayList<>();
        for (IdentityLink identityLink : identityLinks) {
            if (identityLink == null
                    || !"candidate".equalsIgnoreCase(
                    identityLink.getType())) {
                continue;
            }
            if (StringUtils.hasText(identityLink.getUserId())) {
                principals.add(PersonPrincipal.user(
                        identityLink.getUserId()));
            }
            if (StringUtils.hasText(identityLink.getGroupId())) {
                String group = identityLink.getGroupId().trim();
                if (group.startsWith("ROLE_")) {
                    principals.add(new PersonPrincipal(
                            PersonPrincipalType.ROLE,
                            group.substring(5)));
                } else {
                    principals.add(new PersonPrincipal(
                            PersonPrincipalType.GROUP, group));
                }
            }
        }
        return resolverRuntimeService.resolvePrincipalUsernames(principals);
    }

    /**
     * 将动态值转换为键值映射，供后续字段读取和校验。
     *
     * @param value 待处理映射值的原始输入，结果供调用方继续使用
     * @return 映射值键值结果，供调用方继续处理
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object value) {
        return value instanceof Map<?, ?>
                ? (Map<String, Object>) value
                : Map.of();
    }

    /**
     * 按候选顺序取首个非空文本，供后续匹配或展示使用。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @return 处理后的首个文本文本，供调用方比较或展示
     */
    private String firstText(Object... values) {
        for (Object value : values) {
            String text = text(value);
            if (StringUtils.hasText(text)) {
                return text;
            }
        }
        return null;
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
     * 处理分配配置版本，并将结果传给后续步骤。
     *
     * @param config 配置内容，决定后续分配配置版本的处理规则
     * @return 处理后的分配配置版本结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private int assignmentConfigVersion(Map<String, Object> config) {
        Object value = config.get("assignmentConfigVersion");
        if (value == null) {
            return 1;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    "assignmentConfigVersion 必须是整数",
                    exception);
        }
    }

    /**
     * 判断是否失败异常；判断结果决定调用方的后续分支。
     *
     * @return 失败异常条件成立时为 true，否则为 false
     */
    @Override
    public boolean isFailOnException() {
        return true;
    }

    /**
     * 读取事务；查询结果供调用方展示或继续处理。
     *
     * @return 读取后的事务文本，供调用方比较或展示
     */
    @Override
    public String getOnTransaction() {
        return null;
    }

    /**
     * 判断是否{@code fire}事务生命周期事件；判断结果决定调用方的后续分支。
     *
     * @return {@code fire}事务生命周期事件条件成立时为 true，否则为 false
     */
    @Override
    public boolean isFireOnTransactionLifecycleEvent() {
        return false;
    }

    /**
     * 表示必填分配处理失败；调用方可据此区分错误并终止后续操作。
     */
    private static class RequiredAssignmentException
            extends RuntimeException {

        /**
         * 初始化必填分配异常，保存构造参数供后续方法使用。
         *
         * @param message 消息，保存在对象中供后续校验、查询或展示
         * @param cause 原因，保存在对象中供后续校验、查询或展示
         */
        private RequiredAssignmentException(
                String message,
                Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * 表示覆盖应用处理失败；调用方可据此区分错误并终止后续操作。
     */
    private static final class OverrideApplicationException
            extends RequiredAssignmentException {

        /**
         * 初始化覆盖应用异常，保存构造参数供后续方法使用。
         *
         * @param message 消息，保存在对象中供后续校验、查询或展示
         * @param cause 原因，保存在对象中供后续校验、查询或展示
         */
        private OverrideApplicationException(
                String message,
                Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Applies the version-snapshotted empty-assignee policy and keeps unresolved work visible.
     *
     * @param task 任务，作为 {@code emptyAssigneePolicyService.handleEmpty} 的输入影响后续处理
     * @param bpmnModel BPMN模型，作为 {@code emptyAssigneePolicyService.handleEmpty} 的输入影响后续处理
     * @param effectiveConfig 有效配置内容，决定后续空分配的处理规则
     * @param processConfigId 流程配置ID，后续用于处理空分配时定位或关联目标
     * @param processKey 流程键，后续用于授权校验、关联或幂等去重
     * @param reasonCode 原因编码，后续用于处理空分配时定位或关联目标
     * @param reasonMessage 原因消息，作为 {@code RequiredAssignmentException} 的输入影响后续处理
     */
    private void handleEmptyAssignment(
            org.flowable.task.api.Task task,
            org.flowable.bpmn.model.BpmnModel bpmnModel,
            Map<String, Object> effectiveConfig,
            String processConfigId,
            String processKey,
            String reasonCode,
            String reasonMessage) {
        if (emptyAssigneePolicyService == null) {
            throw new RequiredAssignmentException(reasonMessage, null);
        }
        String resolverCode = firstText(
                effectiveConfig.get("resolverCode"),
                effectiveConfig.get("interfaceName"));
        com.workflow.process.assignment.application.EmptyAssigneePolicyService.Outcome outcome =
                emptyAssigneePolicyService.handleEmpty(
                        task,
                        bpmnModel,
                        effectiveConfig,
                        new com.workflow.process.assignment.application.EmptyAssigneePolicyService.EmptyContext(
                                processConfigId,
                                processKey,
                                resolverCode,
                                mapValue(effectiveConfig.get("extraParams"))),
                        com.workflow.process.assignment.domain.AssigneeResolutionResult.empty(
                                reasonCode, reasonMessage, resolverCode));
        if (outcome.blocking()) {
            throw new RequiredAssignmentException(reasonMessage, null);
        }
        log.warn("Empty assignee policy applied: taskId={}, nodeId={}, policy={}, incidentId={}, fallbackApplied={}",
                task.getId(), task.getTaskDefinitionKey(), outcome.policy(), outcome.incidentId(), outcome.fallbackApplied());
    }
}
