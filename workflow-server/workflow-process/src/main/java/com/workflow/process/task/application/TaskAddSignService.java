package com.workflow.process.task.application;

import com.workflow.port.process.model.task.AddSignType;
import com.workflow.port.process.model.task.TaskInterventionModels.AddSignPreview;
import com.workflow.port.process.model.task.TaskInterventionModels.AddSignUser;

import com.workflow.process.action.application.FlowActionOperationDispatcher;
import static com.workflow.contracts.process.action.model.FlowActionTriggerTiming.*;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.error.ForbiddenException;
import com.workflow.admin.security.context.UserContext;
import com.workflow.port.platform.model.audit.AuditAction;
import com.workflow.port.platform.model.audit.AuditModule;
import com.workflow.port.platform.model.audit.AuditRiskLevel;
import com.workflow.port.platform.audit.annotation.SystemAudit;
import com.workflow.process.task.api.request.TaskAddSignRequest;
import com.workflow.process.task.application.operation.NodeOperationCapabilityService;
import com.workflow.process.task.application.operation.NodeOperationDecisionService;
import com.workflow.process.task.application.operation.NodeOperationPolicy;
import com.workflow.process.task.infrastructure.persistence.record.ProcessTask;
import com.workflow.process.task.infrastructure.persistence.record.ProcessTaskAddSign;
import com.workflow.process.task.infrastructure.persistence.record.ProcessTaskAddSignUser;
import com.workflow.process.audit.infrastructure.persistence.record.ProcessOperationLog;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.process.audit.infrastructure.persistence.mapper.ProcessOperationLogMapper;
import com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskAddSignMapper;
import com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskAddSignUserMapper;
import com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 任务加签服务。
 *
 * <p>支持三种加签模式：并行（PARALLEL）、前加签（BEFORE）、后加签（AFTER）。
 * 通过本地任务镜像 + 加签记录表管理加签子任务的生命周期，并在加签完成后延迟提交原任务。
 * 提供加签预览、新增、撤销、加签任务办理与原任务提交处理等能力。</p>
 */
@Service
@RequiredArgsConstructor
public class TaskAddSignService {
    /** 业务动作必须在实际步骤处分发，所有调用方式共用，不能只装饰 HTTP 入口。 */
    private final FlowActionOperationDispatcher operationActions;

    /** 支持的加签类型 */
    private static final List<String> TYPES = List.of("PARALLEL", "BEFORE", "AFTER");

    private final TaskService taskService;
    private final ProcessTaskMapper processTaskMapper;
    private final ProcessTaskAddSignMapper addSignMapper;
    private final ProcessTaskAddSignUserMapper addSignUserMapper;
    private final ProcessOperationLogMapper operationLogMapper;
    private final SysUserMapper userMapper;
    private final ObjectMapper objectMapper;
    /** 加签必须在写入记录或创建镜像任务前通过节点开关校验。 */
    private final NodeOperationCapabilityService nodeOperationCapabilityService;
    /** 任务动作服务（用于加签完成后延迟提交原任务），延迟加载避免循环依赖 */
    @Lazy
    private final TaskActionService taskActionService;
    /** 与认领和审批共用身份校验，避免业务用户组候选人被引擎身份库误判。 */
    private final TaskIdentityAccessService taskIdentityAccessService;

    /**
     * 查询任务当前可执行的操作集合及进行中的加签信息。
     *
     * @param taskId 任务ID
     * @return 操作集合（含审批、转办、加签是否可用及加签类型）
     */
    @Transactional(readOnly = true)
    public Map<String, Object> operations(String taskId) {
        return operations(taskId, true);
    }

    /** 查询调用方已授权的任务在加签及重提状态下开放的动作。 */
    @Transactional(readOnly = true)
    public Map<String, Object> operationsForPort(String taskId) {
        return operations(taskId, false);
    }

    private Map<String, Object> operations(String taskId, boolean checkAccess) {
        Task task = requireSourceTask(taskId);
        if (checkAccess) requireTaskOperator(task);
        if (task.isSuspended()) return Map.of("approve", false, "reject", false);
        ProcessTaskAddSign current = findOpenBySourceTask(taskId);
        boolean historyResubmit = isHistoryResubmission(taskId);
        return Map.of(
                "approve", true,
                "reject", true,
                "transfer", current == null && !historyResubmit,
                "addSign", current == null && !historyResubmit,
                "manualCc", true,
                "addSignTypes", TYPES,
                "activeAddSign", current == null ? Map.of() : addSignView(current));
    }

    /**
     * 加签预览：解析加签人员并返回去重、禁用、无效等校验结果。
     *
     * @param taskId            任务ID
     * @param requestedUserIds  加签人员标识列表
     * @param requestedType     加签类型
     * @return 预览结果（含人员、重复/禁用/无效列表及结构说明）
     */
    @Transactional(readOnly = true)
    public Map<String, Object> preview(String taskId, List<String> requestedUserIds, String requestedType) {
        AddSignPreview preview = previewForCaller(taskId, requestedUserIds, requestedType);
        return Map.of(
                "users", preview.users().stream().map(user -> Map.of(
                        "id", user.id(), "username", user.username(), "name", user.displayName())).toList(),
                "duplicates", preview.duplicates(), "disabled", preview.disabled(), "invalid", preview.invalid(),
                "taskCount", preview.taskCount(), "type", preview.type().name(), "structure", preview.structure());
    }

    /** 页面预检校验办理身份，并复用人员解析。 */
    @Transactional(readOnly = true)
    public AddSignPreview previewForCaller(String taskId, List<String> requestedUserIds, String requestedType) {
        return preview(taskId, requestedUserIds, requestedType, true);
    }

    /** Port 调用方确认源任务的访问范围，预检复用原人员和任务状态规则。 */
    @Transactional(readOnly = true)
    public AddSignPreview previewForPort(String taskId, List<String> requestedUserIds, String requestedType) {
        return preview(taskId, requestedUserIds, requestedType, false);
    }

    private AddSignPreview preview(String taskId, List<String> requestedUserIds, String requestedType, boolean checkAccess) {
        Task task = requireSourceTask(taskId);
        if (checkAccess) requireTaskOperator(task);
        requireTaskSupportsAddSign(taskId);
        String type = normalizeType(requestedType);
        Resolution resolution = resolveUsers(requestedUserIds, task.getAssignee());
        return new AddSignPreview(AddSignType.valueOf(type), resolution.users().stream()
                .map(user -> new AddSignUser(user.getId(), user.getUsername(), displayName(user))).toList(),
                resolution.duplicates(), resolution.disabled(), resolution.invalid(), resolution.users().size(),
                structureSummary(type));
    }

    /**
     * 新增加签。
     *
     * <p>创建加签记录，为每个加签人生成镜像任务（后加签时先挂起），并记录操作日志。</p>
     *
     * @param taskId  任务ID
     * @param request 加签请求
     * @return 加签结果（含加签ID、生成的任务ID及结构说明）
     * @throws IllegalArgumentException 完成策略不支持或无可用加签人员时抛出
     * @throws IllegalStateException    任务镜像不存在或已存在进行中加签时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.ADD_SIGN,
            operation = "发起任务加签",
            risk = AuditRiskLevel.HIGH,
            targetType = "PROCESS_TASK",
            targetIdArg = 0,
            captureResult = true)
    public Map<String, Object> addSign(String taskId, TaskAddSignRequest request) {
        return addSign(taskId, request, null);
    }

    /** 调用方授权源任务后，仍执行加签开关、人员规则、审计和事务锁。 */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(module = AuditModule.PROCESS, action = AuditAction.ADD_SIGN, operation = "发起任务加签",
            risk = AuditRiskLevel.HIGH, targetType = "PROCESS_TASK", targetIdArg = 0, captureResult = true)
    public Map<String, Object> addSignForPort(String taskId, TaskAddSignRequest request, String operatorId) {
        return addSign(taskId, request, Objects.requireNonNull(operatorId));
    }

    private Map<String, Object> addSign(String taskId, TaskAddSignRequest request, String authorizedOperator) {
        Task sourceTask = requireSourceTask(taskId);
        String operator = authorizedOperator == null ? requireTaskOperator(sourceTask) : authorizedOperator;
        requireTaskSupportsAddSign(taskId);
        String type = normalizeType(request.getType());
        requireAddSignAllowed(taskId, request, type, authorizedOperator);
        if (!"ALL".equalsIgnoreCase(request.getCompletionPolicy())) {
            throw new IllegalArgumentException("当前加签完成策略仅支持全部完成");
        }
        ProcessTask sourceMirror = processTaskMapper.selectByTaskIdForUpdate(taskId);
        if (sourceMirror == null) {
            throw new IllegalStateException("任务镜像不存在，请先同步流程任务");
        }
        if (!ProcessTask.STATUS_TODO.equals(sourceMirror.getStatus())) {
            throw new IllegalStateException("当前任务已结束，无法加签");
        }
        if (findOpenBySourceTask(taskId) != null) {
            throw new IllegalStateException("当前任务已存在进行中的加签");
        }

        Resolution resolution = resolveUsers(request.getUserIds(), sourceTask.getAssignee());
        if (resolution.users().isEmpty()) {
            throw new IllegalArgumentException("没有可用的加签人员");
        }

        var parameters = new LinkedHashMap<String, Object>();
        parameters.put("type", type);
        parameters.put("userIds", resolution.users().stream().map(SysUser::getUsername).toList());
        parameters.put("comment", request.getComment());
        var operation = operationActions.task(sourceTask, taskId, "ADD_SIGN", operator, Map.of(), parameters);
        operationActions.fire(operation, TASK_ADD_SIGNING);

        ProcessTaskAddSign addSign = new ProcessTaskAddSign();
        addSign.setProcessInstanceId(sourceTask.getProcessInstanceId());
        addSign.setSourceTaskId(taskId);
        addSign.setNodeId(sourceTask.getTaskDefinitionKey());
        addSign.setOperationType(type);
        addSign.setOperatorId(operator);
        addSign.setComment(request.getComment());
        addSign.setStatus("ACTIVE");
        addSign.setEngineExecutionId(sourceTask.getExecutionId());
        addSign.setSourceCompleted(false);
        addSign.setCreateTime(LocalDateTime.now());
        addSignMapper.insert(addSign);

        boolean held = "AFTER".equals(type);
        List<String> generatedTaskIds = new ArrayList<>();
        int sortOrder = 0;
        for (SysUser user : resolution.users()) {
            String generatedTaskId = "addsign-" + UUID.randomUUID();
            processTaskMapper.insert(copyAsAddSignTask(sourceMirror, generatedTaskId, user, held));

            ProcessTaskAddSignUser addSignUser = new ProcessTaskAddSignUser();
            addSignUser.setAddSignId(addSign.getId());
            addSignUser.setUserId(user.getUsername());
            addSignUser.setUserNameSnapshot(displayName(user));
            addSignUser.setGeneratedTaskId(generatedTaskId);
            addSignUser.setStatus(held ? "HOLD" : "TODO");
            addSignUser.setSortOrder(sortOrder++);
            addSignUserMapper.insert(addSignUser);
            generatedTaskIds.add(generatedTaskId);
        }
        writeOperationLog(
                addSign,
                taskId,
                "ADD_SIGN",
                operator,
                request.getComment(),
                Map.of(
                        "type", type,
                        "users", resolution.users().stream().map(SysUser::getUsername).toList(),
                        "generatedTaskIds", generatedTaskIds));
        operationActions.fire(operation, TASK_ADD_SIGNED);

        return Map.of(
                "addSignId", addSign.getId(),
                "type", type,
                "generatedTaskIds", generatedTaskIds,
                "users", resolution.users().stream().map(this::userView).toList(),
                "summary", structureSummary(type));
    }

    /** 重提待办保留给发起人，避免加签把任务变成无法由发起人独立重提的编排。 */
    private void requireTaskSupportsAddSign(String taskId) {
        if (isHistoryResubmission(taskId)) throw new IllegalArgumentException("发起人重提待办不允许加签");
    }

    private boolean isHistoryResubmission(String taskId) {
        return Boolean.TRUE.equals(taskService.getVariableLocal(taskId, TaskHistoryReturnService.RESUBMIT_MARKER));
    }

    /**
     * 在任何加签持久化副作用前统一校验新开关及存量矩阵。
     *
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @param request 本次请求，后续经校验后用于校验并获取添加签名允许
     * @param type 类型标识，决定后续添加签名允许采用的处理分支
     */
    private void requireAddSignAllowed(
            String taskId,
            TaskAddSignRequest request,
            String type,
            String authorizedOperator) {
        NodeOperationPolicy.Operation operation = switch (type) {
            case "BEFORE" -> NodeOperationPolicy.Operation.ADD_SIGN_BEFORE;
            case "AFTER" -> NodeOperationPolicy.Operation.ADD_SIGN_AFTER;
            default -> NodeOperationPolicy.Operation.ADD_SIGN_PARALLEL;
        };
        var context = NodeOperationDecisionService.CheckContext.ofTarget(
                        request.getComment(),
                        request.getUserIds() == null
                                ? Set.of()
                                : new java.util.LinkedHashSet<>(request.getUserIds()),
                        null,
                        type,
                        Map.of("completionPolicy",
                                request.getCompletionPolicy() == null
                                        ? ""
                                        : request.getCompletionPolicy()));
        nodeOperationCapabilityService.requireAllowed(taskId, operation, authorizedOperator == null
                ? context : context.authorizedByCaller(authorizedOperator));
    }

    /**
     * 判断指定任务是否为加签生成的子任务。
     *
     * @param taskId 任务ID
     * @return true 表示是加签子任务
     */
    @Transactional(readOnly = true)
    public boolean isAddSignTask(String taskId) {
        return addSignUserMapper.findByGeneratedTaskId(taskId) != null;
    }

    /**
     * 若为加签子任务则校验当前办理人并返回 true；非加签子任务返回 false。
     *
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @return 添加签名任务访问条件成立时为 true，否则为 false
     */
    @Transactional(readOnly = true)
    public boolean requireAddSignTaskAccess(String taskId) {
        ProcessTaskAddSignUser task =
                addSignUserMapper.findByGeneratedTaskId(taskId);
        if (task == null) {
            return false;
        }
        if (!task.getUserId().equals(currentUsername())) {
            throw new ForbiddenException("当前用户不是该加签任务办理人");
        }
        return true;
    }

    /**
     * 判断指定 Flowable 原任务是否正处于加签编排中。
     *
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @return 添加签名来源任务条件成立时为 true，否则为 false
     */
    @Transactional(readOnly = true)
    public boolean isAddSignSourceTask(String taskId) {
        return findOpenBySourceTask(taskId) != null;
    }

    /** 干预持有源待办锁时读取最新加签状态，避免使用锁前的事务快照。 */
    public boolean hasOpenAddSignForUpdate(String taskId) {
        return findOpenBySourceTaskForUpdate(taskId) != null;
    }

    /**
     * 处理原任务的提交（在加签场景下拦截原任务办理）。
     *
     * <p>暂存原任务提交动作：驳回则直接结束加签并提交；后加签则激活挂起的子任务；
     * 否则等待所有加签子任务完成后再提交原任务。</p>
     *
     * @param taskId      原任务ID
     * @param userId     操作人
     * @param action     操作类型
     * @param comment    审批意见
     * @param actionLabel 操作显示文本
     * @param formData   表单数据
     * @return true 表示已作为加签场景处理，false 表示非加签原任务
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean handleSourceCompletion(
            String taskId,
            String userId,
            String action,
            String comment,
            String actionLabel,
            Map<String, Object> formData) {
        return handleSourceCompletion(taskId, userId, action, comment, actionLabel, formData, true);
    }

    /** 已授权源任务的提交，沿用加签暂存、子任务激活和收口规则。 */
    @Transactional(rollbackFor = Exception.class)
    public boolean handleSourceCompletionForPort(String taskId, String operatorId, String action,
            String comment, String actionLabel, Map<String, Object> formData) {
        return handleSourceCompletion(taskId, operatorId, action, comment, actionLabel, formData, false);
    }

    private boolean handleSourceCompletion(String taskId, String userId, String action,
            String comment, String actionLabel, Map<String, Object> formData, boolean checkAccess) {
        ProcessTaskAddSign addSign = findOpenBySourceTaskForUpdate(taskId);
        if (addSign == null) {
            return false;
        }
        Task sourceTask = requireSourceTask(taskId);
        if (checkAccess) requireTaskOperator(sourceTask);
        String type = addSign.getOperationType();
        String normalizedAction = normalizeAction(action);

        if ("transfer".equals(normalizedAction)) {
            throw new IllegalStateException("加签期间不能转办，请先撤销加签");
        }
        if ("BEFORE".equals(type)) {
            throw new IllegalStateException("前加签尚未全部完成，原任务暂不能提交");
        }

        var parameters = new LinkedHashMap<String, Object>();
        parameters.put("type", type);
        parameters.put("action", normalizedAction);
        parameters.put("comment", comment);
        var operation = operationActions.task(sourceTask, taskId, "SUBMIT", userId, formData, parameters);
        operation.setApprovalAction(normalizedAction);
        // 加签源任务和本地子任务均属于本次审批提交，通过任务上下文区分，不另设执行时机。
        operationActions.fire(operation, TASK_SUBMITTING);

        // 发起加签与提交源任务可能是不同操作人，收口历史必须归属于实际提交人。
        addSign.setOperatorId(userId);
        saveSourceSubmission(addSign, normalizedAction, comment, actionLabel, formData);
        markSourceWaiting(taskId, normalizedAction, comment, actionLabel);

        if ("reject".equals(normalizedAction)) {
            finishRemainingChildren(addSign.getId(), "源任务已驳回");
            finalizeSource(addSign);
            operationActions.fire(operation, TASK_SUBMITTED);
            return true;
        }
        if ("AFTER".equals(type)) {
            activateHeldChildren(addSign.getId());
            operationActions.fire(operation, TASK_SUBMITTED);
            return true;
        }
        if (addSignUserMapper.countPending(addSign.getId()) == 0) {
            finalizeSource(addSign);
        } else {
            addSign.setStatus("ACTIVE");
            addSignMapper.updateById(addSign);
        }
        operationActions.fire(operation, TASK_SUBMITTED);
        return true;
    }

    /**
     * 办理加签子任务（仅支持通过/驳回）。
     *
     * <p>完成本地镜像任务 -> 更新加签用户任务状态 -> 记录操作日志。
     * 驳回则结束其余加签任务并提交原任务（驳回）；全部通过则按加签类型推进（前加签完成、后加签等待/提交原任务）。</p>
     *
     * @param taskId  加签子任务ID
     * @param action  操作类型（approve/reject）
     * @param comment 审批意见
     * @throws IllegalArgumentException 加签任务不存在或状态异常时抛出
     * @throws ForbiddenException       当前用户非加签任务办理人时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.APPROVE,
            operation = "办理加签任务",
            risk = AuditRiskLevel.MEDIUM,
            targetType = "PROCESS_TASK",
            targetIdArg = 0)
    public void completeAddSignTask(String taskId, String action, String comment) {
        completeAddSignTask(taskId, action, comment, null);
    }

    /** 已授权子任务的办理，在锁内重验任务状态并记录实际操作人。 */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(module = AuditModule.PROCESS, action = AuditAction.APPROVE, operation = "办理加签任务",
            risk = AuditRiskLevel.MEDIUM, targetType = "PROCESS_TASK", targetIdArg = 0)
    public void completeAddSignTaskForPort(String taskId, String action, String comment, String operatorId) {
        completeAddSignTask(taskId, action, comment, Objects.requireNonNull(operatorId));
    }

    private void completeAddSignTask(String taskId, String action, String comment, String authorizedOperator) {
        ProcessTaskAddSignUser taskLookup = addSignUserMapper.findByGeneratedTaskId(taskId);
        if (taskLookup == null) {
            throw new IllegalArgumentException("加签任务不存在或尚未激活/已处理");
        }
        ProcessTaskAddSign addSign = addSignMapper.selectByIdForUpdate(taskLookup.getAddSignId());
        ProcessTaskAddSignUser userTask = addSignUserMapper.findByGeneratedTaskIdForUpdate(taskId);
        if (addSign == null || userTask == null || !"TODO".equals(userTask.getStatus())
                || authorizedOperator != null && !"ACTIVE".equals(addSign.getStatus())) {
            throw new IllegalArgumentException("加签任务不存在或尚未激活/已处理");
        }
        String operator = authorizedOperator == null ? currentUsername() : authorizedOperator;
        if (authorizedOperator == null && !userTask.getUserId().equals(operator)) {
            throw new ForbiddenException("当前用户不是该加签任务办理人");
        }
        String normalizedAction = normalizeAction(action);
        if (!List.of("approve", "reject").contains(normalizedAction)) {
            throw new IllegalArgumentException("加签任务仅支持通过或驳回");
        }

        Task source = requireSourceTask(addSign.getSourceTaskId());
        var parameters = new LinkedHashMap<String, Object>();
        parameters.put("type", addSign.getOperationType());
        parameters.put("comment", comment);
        parameters.put("action", normalizedAction);
        var operation = operationActions.task(source, taskId, "SUBMIT", operator, Map.of(), parameters);
        operation.setTaskAssignee(userTask.getUserId());
        operation.setApprovalAction(normalizedAction);
        // 加签源任务和本地子任务均属于本次审批提交，通过任务上下文区分，不另设执行时机。
        operationActions.fire(operation, TASK_SUBMITTING);

        completeLocalChild(taskId, normalizedAction, comment);
        addSignUserMapper.completeByGeneratedTaskId(taskId);
        writeOperationLog(
                addSign,
                taskId,
                "reject".equals(normalizedAction) ? "ADD_SIGN_REJECT" : "ADD_SIGN_APPROVE",
                operator,
                comment,
                Map.of("generatedTaskId", taskId, "action", normalizedAction));
        if ("reject".equals(normalizedAction)) {
            saveRejectedSource(addSign, comment);
            finishRemainingChildren(addSign.getId(), "其他加签人已驳回");
            finalizeSource(addSign);
            operationActions.fire(operation, TASK_SUBMITTED);
            return;
        }
        if (addSignUserMapper.countPending(addSign.getId()) > 0) {
            operationActions.fire(operation, TASK_SUBMITTED);
            return;
        }
        if ("BEFORE".equals(addSign.getOperationType())) {
            addSign.setStatus("COMPLETED");
            addSign.setCompleteTime(LocalDateTime.now());
            addSignMapper.updateById(addSign);
            operationActions.fire(operation, TASK_SUBMITTED);
            return;
        }
        if (Boolean.TRUE.equals(addSign.getSourceCompleted())) {
            finalizeSource(addSign);
        } else {
            addSign.setStatus("WAITING_SOURCE");
            addSignMapper.updateById(addSign);
        }
        operationActions.fire(operation, TASK_SUBMITTED);
    }

    /**
     * 撤销加签。
     *
     * <p>仅加签发起人可撤销，且原任务未提交、无加签子任务被处理时才允许。</p>
     *
     * @param addSignId 加签记录ID
     * @throws IllegalArgumentException 加签记录不存在时抛出
     * @throws ForbiddenException       非加签发起人操作时抛出
     * @throws IllegalStateException    原任务已提交或已有加签任务被处理时抛出
     */
    @Transactional(rollbackFor = Exception.class)
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.CANCEL_ADD_SIGN,
            operation = "撤销任务加签",
            risk = AuditRiskLevel.HIGH,
            targetType = "PROCESS_ADD_SIGN",
            targetIdArg = 0)
    public void cancel(String addSignId) {
        cancel(addSignId, null);
    }

    /** 撤销规则保持一致，公共命令提供的原因写入原操作日志；旧调用沿用加签备注。 */
    @Transactional(rollbackFor = Exception.class)
    public void cancel(String addSignId, String reason) {
        cancel(addSignId, reason, null);
    }

    /** 调用方授权撤销，保留子任务已办理及源任务已提交的并发限制。 */
    @Transactional(rollbackFor = Exception.class)
    public void cancelForPort(String addSignId, String reason, String operatorId) {
        cancel(addSignId, reason, Objects.requireNonNull(operatorId));
    }

    private void cancel(String addSignId, String reason, String authorizedOperator) {
        ProcessTaskAddSign addSign = addSignMapper.selectByIdForUpdate(addSignId);
        if (addSign == null) {
            throw new IllegalArgumentException("加签记录不存在");
        }
        String operator = authorizedOperator == null ? currentUsername() : authorizedOperator;
        if (authorizedOperator == null && !operator.equals(addSign.getOperatorId())) {
            throw new ForbiddenException("只有加签发起人可以撤销");
        }
        if (Boolean.TRUE.equals(addSign.getSourceCompleted())) {
            throw new IllegalStateException("原任务已经提交，不能撤销加签");
        }
        List<ProcessTaskAddSignUser> users = listUsers(addSignId);
        boolean handled = users.stream().anyMatch(item -> !List.of("TODO", "HOLD").contains(item.getStatus()));
        if (handled) {
            throw new IllegalStateException("已有加签任务被处理，不能撤销");
        }
        finishRemainingChildren(addSignId, "加签已撤销");
        addSignMapper.cancel(addSignId);
        writeOperationLog(
                addSign,
                addSign.getSourceTaskId(),
                "ADD_SIGN_CANCEL",
                operator,
                StringUtils.hasText(reason) ? reason : addSign.getComment(),
                Map.of("addSignId", addSignId, "type", addSign.getOperationType()));
    }

    /**
     * 源引擎任务被删除（或签汇聚、会签提前达标/失败、干预跳转、终止撤回等）时，
     * 关闭仍以它为源任务的进行中加签。正常收口路径已先把记录置为终态，
     * 这里查不到进行中记录，天然幂等。
     *
     * @param sourceTaskId 被引擎删除的任务 ID
     * @param reason 关闭原因，写入子任务与操作日志
     * @return 是否实际关闭了一条进行中加签
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean closeOrphanedByDeletedSourceTask(String sourceTaskId, String reason) {
        ProcessTaskAddSign addSign = findOpenBySourceTaskForUpdate(sourceTaskId);
        if (addSign == null) {
            return false;
        }
        closeOrphaned(addSign, reason);
        return true;
    }

    /**
     * 兜底对账：关闭流程实例下源任务已不存在的进行中加签。
     * 删除监听器正常已同事务收口；这里覆盖历史脏数据和事件遗漏，
     * 由任务同步在每次与引擎对齐后触发。
     *
     * @param processInstanceId 流程实例 ID
     * @param aliveEngineTaskIds 引擎当前存活任务 ID 集合
     * @return 本次关闭的加签数量
     */
    @Transactional(rollbackFor = Exception.class)
    public int closeOrphanedByProcessInstance(String processInstanceId, Set<String> aliveEngineTaskIds) {
        int closed = 0;
        for (ProcessTaskAddSign candidate : addSignMapper.findOpenByProcessInstanceId(processInstanceId)) {
            if (aliveEngineTaskIds.contains(candidate.getSourceTaskId())) {
                continue;
            }
            // 加锁重读最新状态，避免与并发的正常收口或发起人撤销重复处理。
            ProcessTaskAddSign addSign = addSignMapper.selectByIdForUpdate(candidate.getId());
            if (addSign == null || !List.of("ACTIVE", "WAITING_SOURCE").contains(addSign.getStatus())) {
                continue;
            }
            closeOrphaned(addSign, "源任务已不存在");
            closed++;
        }
        return closed;
    }

    /**
     * 自动关闭孤儿加签：结束未办理的子任务、置 CLOSED 终态并写操作日志。
     * 已暂存的源任务提交永远无法再生效，必须把被丢弃的动作和提交人留痕，
     * 否则“我明明提交了却没有审批记录”无法排查。
     *
     * @param addSign 已加锁的进行中加签记录
     * @param reason 关闭原因
     */
    private void closeOrphaned(ProcessTaskAddSign addSign, String reason) {
        finishRemainingChildren(addSign.getId(), reason);
        addSignMapper.close(addSign.getId());
        boolean discardedSubmission = Boolean.TRUE.equals(addSign.getSourceCompleted());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("type", addSign.getOperationType());
        details.put("sourceTaskId", addSign.getSourceTaskId());
        details.put("reason", reason);
        if (discardedSubmission) {
            details.put("discardedAction", addSign.getSourceAction() == null ? "" : addSign.getSourceAction());
            details.put("discardedComment", addSign.getSourceComment() == null ? "" : addSign.getSourceComment());
            details.put("discardedBy", addSign.getOperatorId() == null ? "" : addSign.getOperatorId());
        }
        writeOperationLog(
                addSign,
                addSign.getSourceTaskId(),
                "ADD_SIGN_AUTO_CLOSED",
                "system",
                discardedSubmission
                        ? "源任务已删除，加签自动关闭；暂存的审批提交未生效"
                        : "源任务已删除，加签自动关闭",
                details);
    }

    /**
     * 加签全部完成或驳回后，执行原任务已暂存的输入；后台收口不再次触发审批办理前后。
     *
     * @param addSign 添加签名，作为 {@code addSignMapper.updateById} 的输入影响后续处理
     */
    private void finalizeSource(ProcessTaskAddSign addSign) {
        Task sourceTask = taskService.createTaskQuery().taskId(addSign.getSourceTaskId()).singleResult();
        if (sourceTask == null) {
            addSign.setStatus("COMPLETED");
            addSign.setCompleteTime(LocalDateTime.now());
            addSignMapper.updateById(addSign);
            return;
        }
        Map<String, Object> formData = readFormData(
                addSign.getSourceFormData());
        if (taskActionService
                .requiresManualNextApproverForDeferredCompletion(
                        addSign.getSourceTaskId(),
                        addSign.getSourceAction(),
                        addSign.getSourceComment(),
                        addSign.getSourceActionLabel(),
                        formData)) {
            restoreSourceForNextApproverConfirmation(addSign);
            return;
        }
        restoreSubmittedSourceIdentity(addSign, sourceTask);
        addSign.setStatus("COMPLETED");
        addSign.setCompleteTime(LocalDateTime.now());
        addSignMapper.updateById(addSign);
        taskActionService.completeDeferredTask(
                addSign.getSourceTaskId(),
                addSign.getOperatorId(),
                addSign.getSourceAction(),
                addSign.getSourceComment(),
                null,
                addSign.getSourceActionLabel(),
                formData);
    }

    /**
     * 自动执行已经暂存的审批时，历史必须归属于原提交人；交接接收人只负责仍需人工处理的待办。
     * 本方法仅在确认无需手选下一审批人之后调用，避免把需接收人继续确认的任务交回离职账号。
     *
     * @param addSign operatorId 为原暂存审批的提交身份，交接已提交任务时保持不变
     * @param sourceTask 当前仍存活的原任务，其办理人可能已被管理员交接
     * @throws IllegalStateException 原提交身份或本地镜像缺失，禁止留下引擎与本地历史归属不一致
     */
    private void restoreSubmittedSourceIdentity(ProcessTaskAddSign addSign, Task sourceTask) {
        String submitter = addSign.getOperatorId();
        if (!StringUtils.hasText(submitter)) {
            throw new IllegalStateException("原审批提交身份缺失，无法完成加签任务");
        }
        if (submitter.equals(sourceTask.getAssignee())) return;

        ProcessTask mirror = processTaskMapper.selectByTaskIdForUpdate(addSign.getSourceTaskId());
        if (mirror == null) throw new IllegalStateException("原审批任务镜像缺失，无法恢复历史归属");
        taskService.setAssignee(addSign.getSourceTaskId(), submitter);

        // 这里只恢复历史身份，不调用认领接口，避免将后台收口误记为接收人的新响应或改写已暂存意见。
        // 已删除的原提交人可能不再出现在普通目录中，此时用原身份文本展示，不能沿用接收人姓名。
        SysUser user = userMapper.selectByUsername(submitter);
        if (user == null) user = userMapper.selectById(submitter);
        ProcessTask identity = new ProcessTask();
        identity.setId(mirror.getId());
        identity.setAssigneeId(submitter);
        identity.setAssigneeName(user == null ? submitter : displayName(user));
        identity.setAssigneeType("user");
        if (processTaskMapper.updateById(identity) != 1) {
            throw new IllegalStateException("恢复原审批历史归属失败，请刷新后重试");
        }
    }

    /**
     * 加签已全部结束，但下一节点需要人工选择且没有默认审批人时，关闭加签编排并
     * 恢复原 Flowable 任务镜像，保留当前待办办理人从正常审批面板重新确认；已交接时由接收人继续办理。
     *
     * @param addSign 添加签名，作为 {@code processTaskMapper.selectByTaskId} 的输入影响后续处理
     */
    private void restoreSourceForNextApproverConfirmation(
            ProcessTaskAddSign addSign) {
        String action = addSign.getSourceAction();
        ProcessTask source = processTaskMapper.selectByTaskId(
                addSign.getSourceTaskId());
        if (source == null) {
            throw new IllegalStateException(
                    "无法恢复原审批任务，请刷新后重试");
        }
        source.setStatus(ProcessTask.STATUS_TODO);
        source.setAction(null);
        source.setActionLabel(null);
        source.setComment(null);
        source.setEndTime(null);
        source.setDuration(null);
        source.setUpdateTime(LocalDateTime.now());
        processTaskMapper.updateById(source);

        addSign.setStatus("COMPLETED");
        addSign.setSourceCompleted(false);
        addSign.setSourceAction(null);
        addSign.setSourceActionLabel(null);
        addSign.setSourceComment(null);
        addSign.setSourceFormData(null);
        addSign.setCompleteTime(LocalDateTime.now());
        addSignMapper.updateById(addSign);
        writeOperationLog(
                addSign,
                addSign.getSourceTaskId(),
                "ADD_SIGN_NEXT_APPROVER_CONFIRMATION_REQUIRED",
                addSign.getOperatorId(),
                "下一节点审批人需要人工确认，已恢复原待办",
                Map.of(
                        "sourceAction", action == null ? "" : action,
                        "sourceTaskRestored", true));
    }

    /**
     * 记录原任务被驳回的提交动作（加签人驳回后用于回填原任务提交）
     *
     * @param addSign 添加签名，作为 {@code addSignMapper.updateById} 的输入影响后续处理
     * @param comment 注释，作为 {@code addSign.setSourceComment} 的输入影响后续处理
     */
    private void saveRejectedSource(ProcessTaskAddSign addSign, String comment) {
        addSign.setSourceCompleted(true);
        addSign.setSourceAction("reject");
        addSign.setSourceActionLabel("加签驳回");
        addSign.setSourceComment(comment);
        addSignMapper.updateById(addSign);
    }

    /**
     * 暂存原任务的提交动作、意见与表单数据，供加签完成后延迟提交使用
     *
     * @param addSign 添加签名，作为 {@code addSignMapper.updateById} 的输入影响后续处理
     * @param action 动作标识，决定后续来源提交采用的处理分支
     * @param comment 注释，作为 {@code addSign.setSourceComment} 的输入影响后续处理
     * @param actionLabel 动作标签，后续用于保存来源提交时匹配或展示
     * @param formData 表单数据，作为 {@code addSign.setSourceFormData} 的输入影响后续处理
     */
    private void saveSourceSubmission(
            ProcessTaskAddSign addSign,
            String action,
            String comment,
            String actionLabel,
            Map<String, Object> formData) {
        addSign.setSourceCompleted(true);
        addSign.setSourceAction(action);
        addSign.setSourceComment(comment);
        addSign.setSourceActionLabel(actionLabel);
        addSign.setSourceFormData(writeFormData(formData));
        addSignMapper.updateById(addSign);
    }

    /**
     * 激活后加签中挂起的子任务（将 HOLD 状态改为待办）
     *
     * @param addSignId 添加签名ID，后续用于激活{@code held}子节点时定位或关联目标
     */
    private void activateHeldChildren(String addSignId) {
        addSignUserMapper.activateHeld(addSignId);
        for (ProcessTaskAddSignUser user : listUsers(addSignId)) {
            if ("TODO".equals(user.getStatus())) {
                ProcessTask task = processTaskMapper.selectByTaskId(user.getGeneratedTaskId());
                if (task != null && ProcessTask.STATUS_HOLD.equals(task.getStatus())) {
                    task.setStatus(ProcessTask.STATUS_TODO);
                    task.setStartTime(LocalDateTime.now());
                    task.setUpdateTime(LocalDateTime.now());
                    processTaskMapper.updateById(task);
                }
            }
        }
    }

    /**
     * 结束剩余未办理的加签子任务（撤销/驳回时将待办与挂起任务置为跳过并取消）
     *
     * @param addSignId 添加签名ID，后续用于处理{@code finish}{@code remaining}子节点时定位或关联目标
     * @param reason 原因，供本方法处理{@code finish}{@code remaining}子节点时使用
     */
    private void finishRemainingChildren(String addSignId, String reason) {
        for (ProcessTaskAddSignUser user : listUsers(addSignId)) {
            if (!List.of("TODO", "HOLD").contains(user.getStatus())) {
                continue;
            }
            ProcessTask task = processTaskMapper.selectByTaskId(user.getGeneratedTaskId());
            if (task != null && List.of(ProcessTask.STATUS_TODO, ProcessTask.STATUS_HOLD).contains(task.getStatus())) {
                processTaskMapper.completeTask(task.getId(), ProcessTask.STATUS_SKIP, "cancel", reason, 0L);
            }
            user.setStatus("CANCELLED");
            user.setCompleteTime(LocalDateTime.now());
            addSignUserMapper.updateById(user);
        }
    }

    /**
     * 完成本地加签子任务镜像（计算处理时长并标记完成）
     *
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @param action 动作标识，决定后续完成本地子级采用的处理分支
     * @param comment 注释，供本方法处理完成本地子级时使用
     */
    private void completeLocalChild(String taskId, String action, String comment) {
        ProcessTask mirror = processTaskMapper.selectByTaskId(taskId);
        if (mirror == null || !ProcessTask.STATUS_TODO.equals(mirror.getStatus())) {
            throw new IllegalArgumentException("加签待办不存在或已处理");
        }
        long duration = mirror.getStartTime() == null
                ? 0L
                : java.time.Duration.between(mirror.getStartTime(), LocalDateTime.now()).toMillis();
        processTaskMapper.completeTask(mirror.getId(), ProcessTask.STATUS_DONE, action, comment, duration);
    }

    /**
     * 将原任务镜像置为等待状态（加签完成前原任务暂存）
     *
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @param action 动作标识，决定后续来源{@code waiting}采用的处理分支
     * @param comment 注释，作为 {@code source.setComment} 的输入影响后续处理
     * @param actionLabel 动作标签，后续用于标记来源{@code waiting}时匹配或展示
     */
    private void markSourceWaiting(String taskId, String action, String comment, String actionLabel) {
        ProcessTask source = processTaskMapper.selectByTaskId(taskId);
        if (source == null) {
            return;
        }
        source.setStatus(ProcessTask.STATUS_WAITING);
        source.setAction(action);
        source.setActionLabel(actionLabel);
        source.setComment(comment);
        source.setUpdateTime(LocalDateTime.now());
        processTaskMapper.updateById(source);
    }

    /**
     * 按来源任务查询流程任务添加签名；结果供后续展示或处理。
     *
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @return 符合条件的流程任务添加签名结果，供调用方继续处理
     */
    private ProcessTaskAddSign findOpenBySourceTask(String taskId) {
        return addSignMapper.findOpenBySourceTaskId(taskId);
    }

    /**
     * 按来源任务更新查询流程任务添加签名；结果供后续展示或处理。
     *
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @return 符合条件的流程任务添加签名结果，供调用方继续处理
     */
    private ProcessTaskAddSign findOpenBySourceTaskForUpdate(String taskId) {
        return addSignMapper.findOpenBySourceTaskIdForUpdate(taskId);
    }

    /**
     * 列出用户集合；查询结果供调用方展示或继续处理。
     *
     * @param addSignId 添加签名ID，后续用于列出用户集合时定位或关联目标
     * @return 流程任务添加签名用户集合，供调用方遍历或展示
     */
    private List<ProcessTaskAddSignUser> listUsers(String addSignId) {
        return addSignUserMapper.selectList(new LambdaQueryWrapper<ProcessTaskAddSignUser>()
                .eq(ProcessTaskAddSignUser::getAddSignId, addSignId)
                .orderByAsc(ProcessTaskAddSignUser::getSortOrder));
    }

    /**
     * 校验并返回指定任务（任务不存在时抛出异常）
     *
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @return 校验并获取后的来源任务结果，供调用方继续处理
     */
    private Task requireSourceTask(String taskId) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new IllegalArgumentException("任务不存在或已处理: " + taskId);
        }
        return task;
    }

    /**
     * 校验当前用户是否为任务办理人或候选办理人，返回用户名，否则抛出禁止异常
     *
     * @param task 任务，作为 {@code taskIdentityAccessService.requireCurrentUserAccess} 的输入影响后续处理
     * @return 校验并获取后的任务操作人文本，供调用方比较或展示
     */
    private String requireTaskOperator(Task task) {
        taskIdentityAccessService.requireCurrentUserAccess(task);
        return currentUsername();
    }

    /**
     * 解析加签人员：去重、过滤禁用/无效/与原办理人重复，并返回分类结果
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param sourceAssignee 来源办理人，供本方法解析用户集合时使用
     * @return 解析后的用户集合结果，供调用方继续处理
     */
    private Resolution resolveUsers(List<String> values, String sourceAssignee) {
        LinkedHashMap<String, SysUser> users = new LinkedHashMap<>();
        List<String> duplicates = new ArrayList<>();
        List<String> disabled = new ArrayList<>();
        List<String> invalid = new ArrayList<>();
        if (values == null) {
            return new Resolution(List.of(), duplicates, disabled, invalid);
        }
        for (String value : values) {
            if (!StringUtils.hasText(value)) {
                continue;
            }
            SysUser user = userMapper.selectByUsername(value);
            if (user == null) {
                user = userMapper.selectById(value);
            }
            if (user == null || Integer.valueOf(1).equals(user.getDeleted())) {
                invalid.add(value);
                continue;
            }
            if (!SysUser.Status.ENABLED.getValue().equals(user.getStatus())) {
                disabled.add(value);
                continue;
            }
            if (user.getUsername().equals(sourceAssignee) || user.getId().equals(sourceAssignee)) {
                duplicates.add(value);
                continue;
            }
            if (users.putIfAbsent(user.getUsername(), user) != null) {
                duplicates.add(value);
            }
        }
        return new Resolution(new ArrayList<>(users.values()), duplicates, disabled, invalid);
    }

    /**
     * 根据原任务镜像复制生成加签子任务镜像（后加签时为挂起状态）
     *
     * @param source 待复制{@code as}添加签名任务的原始输入，结果供调用方继续使用
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @param user 目标用户信息，后续用于权限计算或业务规则判断
     * @param held {@code held}，作为 {@code child.setStatus} 的输入影响后续处理
     * @return 复制后的{@code as}添加签名任务结果，供调用方继续处理
     */
    private ProcessTask copyAsAddSignTask(ProcessTask source, String taskId, SysUser user, boolean held) {
        ProcessTask child = new ProcessTask();
        child.setProcessInstanceId(source.getProcessInstanceId());
        child.setProcessDefinitionId(source.getProcessDefinitionId());
        child.setProcessKey(source.getProcessKey());
        child.setProcessName(source.getProcessName());
        child.setNodeId(source.getNodeId());
        child.setNodeName(source.getNodeName() + "（加签）");
        child.setNodeType("ADD_SIGN");
        child.setTaskId(taskId);
        child.setBusinessKey(source.getBusinessKey());
        child.setEntityCode(source.getEntityCode());
        child.setEntityDataId(source.getEntityDataId());
        child.setAssigneeId(user.getUsername());
        child.setAssigneeName(displayName(user));
        child.setAssigneeType("user");
        child.setFormKey(source.getFormKey());
        // 加签子任务没有引擎创建事件，必须沿用源任务优先级，否则会落表默认 0 显示为普通。
        child.setPriority(source.getPriority());
        child.setStatus(held ? ProcessTask.STATUS_HOLD : ProcessTask.STATUS_TODO);
        child.setStartTime(held ? null : LocalDateTime.now());
        child.setCreateTime(LocalDateTime.now());
        child.setUpdateTime(LocalDateTime.now());
        child.setDeleted(0);
        // 加签没有对应的引擎创建事件；复用源任务摘要，后续业务更新会按记录同步全部子任务。
        child.setStartUserId(source.getStartUserId());
        child.setBusinessName(source.getBusinessName());
        child.setBusinessCode(source.getBusinessCode());
        child.setBusinessDataName(source.getBusinessDataName());
        child.setBusinessCurrentTaskName(source.getBusinessCurrentTaskName());
        child.setBusinessStatus(source.getBusinessStatus());
        child.setInboxSummaryReady(Boolean.TRUE.equals(source.getInboxSummaryReady()));
        child.setInboxIdentityReady(true);
        return child;
    }

    /**
     * 规范化类型；输出作为后续校验或处理的输入。
     *
     * @param type 类型标识，决定后续类型采用的处理分支
     * @return 规范化后的类型文本，供调用方比较或展示
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private String normalizeType(String type) {
        String normalized = StringUtils.hasText(type) ? type.trim().toUpperCase(Locale.ROOT) : "PARALLEL";
        if (!TYPES.contains(normalized)) {
            throw new IllegalArgumentException("不支持的加签类型: " + type);
        }
        return normalized;
    }

    /**
     * 规范化动作；输出作为后续校验或处理的输入。
     *
     * @param action 动作标识，决定后续动作采用的处理分支
     * @return 规范化后的动作文本，供调用方比较或展示
     */
    private String normalizeAction(String action) {
        if (!StringUtils.hasText(action)) {
            return "approve";
        }
        return switch (action.trim().toUpperCase(Locale.ROOT)) {
            case "APPROVE", "APPROVED" -> "approve";
            case "REJECT", "REJECTED" -> "reject";
            case "TRANSFER", "TRANSFERRED" -> "transfer";
            default -> action;
        };
    }

    /**
     * 生成{@code structure}摘要文本，供后续匹配或展示。
     *
     * @param type 类型标识，决定后续{@code structure}摘要采用的处理分支
     * @return 处理后的{@code structure}摘要文本，供调用方比较或展示
     */
    private String structureSummary(String type) {
        return switch (type) {
            case "BEFORE" -> "加签人员先处理；全部通过后原办理人继续审批";
            case "AFTER" -> "原办理人先提交；随后激活加签任务；全部完成后流程继续";
            default -> "原办理人与加签人员可并行提交；全部完成后流程继续";
        };
    }

    /**
     * 添加签名视图；结果供后续流程传递或持久化。
     *
     * @param addSign 添加签名，作为 {@code Boolean.TRUE.equals} 的输入影响后续处理
     * @return 签名视图键值结果，供调用方继续处理
     */
    private Map<String, Object> addSignView(ProcessTaskAddSign addSign) {
        return Map.of(
                "id", addSign.getId(),
                "type", addSign.getOperationType(),
                "status", addSign.getStatus(),
                "sourceCompleted", Boolean.TRUE.equals(addSign.getSourceCompleted()));
    }

    /** 审计与流程动作使用加签人员的原有展示结构。 */
    private Map<String, Object> userView(SysUser user) {
        return Map.of("id", user.getId(), "username", user.getUsername(), "name", displayName(user));
    }

    /**
     * 生成展示名称文本，供后续匹配或展示。
     *
     * @param user 目标用户信息，后续用于权限计算或业务规则判断
     * @return 处理后的展示名称文本，供调用方比较或展示
     */
    private String displayName(SysUser user) {
        return StringUtils.hasText(user.getNickname()) ? user.getNickname() + "(" + user.getUsername() + ")" : user.getUsername();
    }

    /**
     * 获取当前登录用户名，未登录时抛出禁止异常
     *
     * @return 处理后的当前用户名文本，供调用方比较或展示
     */
    private String currentUsername() {
        String username = UserContext.getUsername();
        if (!StringUtils.hasText(username)) {
            throw new ForbiddenException("用户未登录");
        }
        return username;
    }

    /**
     * 将表单数据序列化为JSON，空数据返回 null
     *
     * @param formData 表单数据，作为 {@code objectMapper.writeValueAsString} 的输入影响后续处理
     * @return 写入后的表单数据文本，供调用方比较或展示
     */
    private String writeFormData(Map<String, Object> formData) {
        if (formData == null || formData.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(formData);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("表单数据无法序列化", e);
        }
    }

    /**
     * 写入流程操作日志（记录加签相关操作及详情）
     *
     * @param addSign 添加签名，作为 {@code log.setProcessInstanceId} 的输入影响后续处理
     * @param taskId 任务 ID，用于定位目标待办并关联后续状态或操作
     * @param operationType 操作类型标识，决定后续操作日志采用的处理分支
     * @param operator 操作人，作为 {@code log.setOperatorId} 的输入影响后续处理
     * @param comment 注释，作为 {@code log.setOperationComment} 的输入影响后续处理
     * @param details 详情，作为 {@code log.setNewValue} 的输入影响后续处理
     */
    private void writeOperationLog(
            ProcessTaskAddSign addSign,
            String taskId,
            String operationType,
            String operator,
            String comment,
            Map<String, Object> details) {
        ProcessOperationLog log = new ProcessOperationLog();
        log.setProcessInstanceId(addSign.getProcessInstanceId());
        log.setTaskId(taskId);
        log.setOperationType(operationType);
        log.setOperatorId(operator);
        log.setOperatorName(operator);
        log.setOperationTime(LocalDateTime.now());
        log.setOperationComment(comment);
        log.setNewValue(writeFormData(details));
        log.setNewValueFormat("JSON");
        log.setCreatedAt(LocalDateTime.now());
        operationLogMapper.insert(log);
    }

    /**
     * 从JSON反序列化暂存的表单数据
     *
     * @param json JSON，作为 {@code objectMapper.readValue} 的输入影响后续处理
     * @return 表单数据键值结果，供调用方继续处理
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> readFormData(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("加签暂存表单数据无法解析", e);
        }
    }

    /**
     * 加签人员解析结果：可用人员、重复、禁用、无效列表
     *
     * @param users 用户集合，保存在对象中供后续校验、查询或展示
     * @param duplicates {@code duplicates}，保存在对象中供后续校验、查询或展示
     * @param disabled {@code disabled}，保存在对象中供后续校验、查询或展示
     * @param invalid 无效，后续用于处理解析时定位或关联目标
     */
    private record Resolution(List<SysUser> users, List<String> duplicates, List<String> disabled, List<String> invalid) {
    }
}
