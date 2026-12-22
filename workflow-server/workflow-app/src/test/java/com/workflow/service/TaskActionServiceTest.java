package com.workflow.service;

import com.workflow.process.cc.application.ProcessCcService;
import com.workflow.process.form.application.NodeFormSubmissionService;
import com.workflow.process.instance.application.ProcessEntityVariableService;
import com.workflow.process.task.application.ProcessTaskService;
import com.workflow.process.task.application.TaskActionService;
import com.workflow.process.task.application.TaskIdentityAccessService;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.authorization.role.infrastructure.persistence.mapper.SysRoleMapper;
import com.workflow.port.system.SysUserLookupPort;
import org.flowable.identitylink.api.IdentityLink;
import com.workflow.process.task.application.nextapproval.NextApproverOverrideService;
import com.workflow.process.task.application.operation.NodeOperationCapabilityService;
import com.workflow.process.task.application.operation.NodeOperationDecisionService;
import com.workflow.process.task.application.operation.NodeOperationPolicy;

import com.workflow.core.error.BusinessConflictException;
import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.admin.security.context.UserContext;
import com.workflow.port.entity.EntityProcessStatePort;
import com.workflow.process.audit.infrastructure.persistence.mapper.ProcessOperationLogMapper;
import com.workflow.process.task.infrastructure.persistence.record.ProcessTask;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.flowable.task.api.history.HistoricTaskInstanceQuery;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 任务动作服务测试。
 *
 * <p>被测对象：{@link TaskActionService}，覆盖任务完成（审批/驳回）、候选人访问与认领、
 * 并发认领冲突、流程历史回退到本地任务评论等场景。
 */
@ExtendWith(MockitoExtension.class)
class TaskActionServiceTest {

    @Mock
    private TaskService taskService;

    @Mock
    private RuntimeService runtimeService;

    @Mock
    private HistoryService historyService;

    @Mock
    private ProcessTaskService processTaskService;

    @Mock
    private RepositoryService repositoryService;

    @Mock
    private ProcessOperationLogMapper operationLogMapper;

    @Mock
    private SysUserService sysUserService;

    @Mock
    private NodeFormSubmissionService nodeFormSubmissionService;

    @Mock
    private EntityProcessStatePort entityRecordPort;

    @Mock
    private TaskQuery taskQuery;

    @Mock
    private Task task;

    @Mock
    private HistoricProcessInstanceQuery historicProcessInstanceQuery;

    @Mock
    private HistoricTaskInstanceQuery historicTaskInstanceQuery;

    @Mock
    private HistoricTaskInstance historicTask;
    @Mock
    private ProcessCcService processCcService;

    @Mock
    private NextApproverOverrideService nextApproverOverrideService;

    @Mock
    private NodeOperationCapabilityService nodeOperationCapabilityService;

    @Mock
    private ProcessEntityVariableService entityVariableService;

    /** 被测任务动作服务 */
    private TaskActionService service;

    /** 装配被测服务并设置当前用户上下文 */
    @BeforeEach
    void setUp() {
        service = new TaskActionService(new com.workflow.process.action.application.FlowActionOperationDispatcher(mock(com.workflow.process.action.application.FlowActionDispatcher.class), runtimeService, mock(org.flowable.engine.HistoryService.class)),
                taskService,
                runtimeService,
                historyService,
                processTaskService,
                repositoryService,
                operationLogMapper,
                sysUserService,
                nodeFormSubmissionService,
                entityRecordPort,
                processCcService,
                nextApproverOverrideService,
                new com.workflow.process.task.application.MultiInstanceOutcomeService(
                        runtimeService,
                        repositoryService,
                        taskService,
                        new com.fasterxml.jackson.databind.ObjectMapper()),
                nodeOperationCapabilityService,
                new TaskIdentityAccessService(taskService, mock(SysGroupMapper.class),
                        mock(SysRoleMapper.class), mock(SysUserLookupPort.class)),
                entityVariableService);
        UserContext.setCurrentUser("admin-id", "admin");
    }

    /** 清理用户上下文，避免用例间污染 */
    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    /** 首页传入业务用户 ID，但自动知会以用户名保存，未读徽标必须使用同一收件身份。 */
    @Test
    void statisticsCountsCcByUsernameWhenCalledWithUserId() {
        when(processTaskService.getDoneStatistics("admin-id"))
                .thenReturn(new com.workflow.process.task.infrastructure.persistence.record.DoneTaskAggregate());
        SysUser user = new SysUser();
        user.setId("admin-id");
        user.setUsername("admin");
        when(sysUserService.getById("admin-id")).thenReturn(user);
        HistoricProcessInstanceQuery query = mock(HistoricProcessInstanceQuery.class);
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(query);
        when(query.startedBy("admin-id")).thenReturn(query);
        when(processCcService.countUnreadCc("admin")).thenReturn(2L);

        assertEquals(2L, service.getTaskStatistics("admin-id").get("unreadCcCount"));
        verify(processCcService).countUnreadCc("admin");
        verify(processCcService, never()).countUnreadCc("admin-id");
    }

    /** 兼容其他任务统计入口直接传用户名，目录按 ID 未命中时仍使用原用户名查询。 */
    @Test
    void statisticsAcceptsUsernameForCc() {
        when(processTaskService.getDoneStatistics("admin"))
                .thenReturn(new com.workflow.process.task.infrastructure.persistence.record.DoneTaskAggregate());
        HistoricProcessInstanceQuery query = mock(HistoricProcessInstanceQuery.class);
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(query);
        when(query.startedBy("admin")).thenReturn(query);
        when(processCcService.countUnreadCc("admin")).thenReturn(1L);

        assertEquals(1L, service.getTaskStatistics("admin").get("unreadCcCount"));
        verify(processCcService).countUnreadCc("admin");
    }

    /** 首页只消费聚合结果，历史数量增长不得触发已办明细全量读取。 */
    @Test
    void statisticsUsesAggregateWithoutLoadingDoneTasks() {
        var aggregate = new com.workflow.process.task.infrastructure.persistence.record.DoneTaskAggregate();
        aggregate.setTaskCount(20_000L);
        aggregate.setDurationTotal(new java.math.BigDecimal("72000000000"));
        when(processTaskService.getDoneStatistics("admin")).thenReturn(aggregate);
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicProcessInstanceQuery);
        when(historicProcessInstanceQuery.startedBy("admin")).thenReturn(historicProcessInstanceQuery);

        var statistics = service.getTaskStatistics("admin");

        assertEquals(20_000L, statistics.get("doneCount"));
        assertEquals(1.0, statistics.get("avgProcessTime"));
        verify(processTaskService, never()).getDoneList(anyString());
        verify(processTaskService, never()).countDone(anyString());
    }

    /** 测试完成任务接受 APPROVED 状态值：验证触发 Flowable complete、本地任务完成与任务同步 */
    @Test
    void completeTaskAcceptsApprovedStatusValue() {
        mockTask("task-1", "proc-1", "admin");

        service.completeTask("task-1", "admin", "APPROVED", "同意", null, null);

        verify(taskService).complete(eq("task-1"), eq("admin"), anyMap());
        verify(processTaskService).completeTask("task-1", "approve", "同意", null);
        verify(processTaskService).syncTasksFromFlowable("proc-1");
    }

    /** 测试完成任务接受 REJECTED 状态值：验证按 reject 动作完成本地任务并同步 */
    @Test
    void completeTaskAcceptsRejectedStatusValue() {
        mockTask("task-1", "proc-1", "admin");

        service.completeTask("task-1", "admin", "REJECTED", "资料不全", null, null);

        verify(taskService).complete(eq("task-1"), eq("admin"), anyMap());
        verify(processTaskService).completeTask("task-1", "reject", "资料不全", null);
        verify(processTaskService).syncTasksFromFlowable("proc-1");
    }

    @Test
    void completeTaskRepairsMissingEntityNameBeforeFormSubmissionAndEngineAdvance() {
        mockTask("task-1", "proc-1", "admin");
        Map<String, Object> storedVariables = Map.of(
                "entityCode", "expense",
                "entityDataId", "record-1");
        Map<String, Object> missingVariables = Map.of("name", "2");
        Map<String, Object> formData = Map.of("amount", 2000);
        when(runtimeService.getVariables("proc-1")).thenReturn(storedVariables);
        when(entityVariableService.missingRecordVariables(storedVariables))
                .thenReturn(missingVariables);

        service.completeTask("task-1", "admin", "approve", "同意", null, null, formData);

        // 旧实例先补齐持久化名称，再让表单按权限处理本次提交，最后交由引擎计算网关。
        var ordered = inOrder(runtimeService, entityVariableService,
                nodeFormSubmissionService, taskService);
        ordered.verify(entityVariableService).missingRecordVariables(storedVariables);
        ordered.verify(runtimeService).setVariables("proc-1", missingVariables);
        ordered.verify(nodeFormSubmissionService).applyEditableData(eq(task), eq(formData), any(Runnable.class));
        ordered.verify(taskService).complete(eq("task-1"), eq("admin"), anyMap());
    }

    @Test
    void transferDoesNotRepairEntityVariablesOrAdvanceEngine() {
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId("task-1")).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);
        when(task.getAssignee()).thenReturn("admin");
        when(task.getProcessInstanceId()).thenReturn("proc-1");

        service.completeTask("task-1", "admin", "transfer", "转交处理", "user-2", null);

        verify(taskService).setAssignee("task-1", "user-2");
        verifyNoInteractions(entityVariableService);
        verify(runtimeService, never()).setVariables(anyString(), anyMap());
        verify(taskService, never()).complete(anyString(), anyString(), anyMap());
    }

    @Test
    void transferAliasesStopBeforeTaskLookupWhenNodeSwitchDenies() {
        doThrow(new com.workflow.core.error.ForbiddenException("当前节点不允许转办"))
                .when(nodeOperationCapabilityService)
                .requireAllowed(
                        eq("task-1"),
                        eq(NodeOperationPolicy.Operation.TRANSFER),
                        any(NodeOperationDecisionService.CheckContext.class));

        for (String action : List.of(
                "transfer",
                "TRANSFER",
                "transferred",
                " TRANSFERRED ")) {
            assertThrows(
                    com.workflow.core.error.ForbiddenException.class,
                    () -> service.completeTask(
                            "task-1",
                            "admin",
                            action,
                            "转交处理",
                            "user-2",
                            null));
        }

        verify(taskService, never()).createTaskQuery();
        verifyNoInteractions(nodeFormSubmissionService);
    }

    @Test
    void withdrawStopsBeforeDeleteWhenWithdrawSwitchDenies() {
        org.flowable.engine.runtime.ProcessInstanceQuery processQuery =
                mock(org.flowable.engine.runtime.ProcessInstanceQuery.class);
        org.flowable.engine.runtime.ProcessInstance processInstance =
                mock(org.flowable.engine.runtime.ProcessInstance.class);
        when(runtimeService.createProcessInstanceQuery()).thenReturn(processQuery);
        when(processQuery.processInstanceId("proc-1")).thenReturn(processQuery);
        when(processQuery.singleResult()).thenReturn(processInstance);
        when(processInstance.getStartUserId()).thenReturn("admin-id");
        doThrow(new com.workflow.core.error.ForbiddenException(
                "当前节点不允许撤回流程"))
                .when(nodeOperationCapabilityService)
                .requireWithdrawAllowed(eq("proc-1"), any());

        assertThrows(
                com.workflow.core.error.ForbiddenException.class,
                () -> service.withdrawProcess(
                        "proc-1",
                        "admin-id",
                        "撤回申请"));

        verify(runtimeService, never()).deleteProcessInstance(
                anyString(), anyString());
        verify(processTaskService, never())
                .deleteTasksByProcessInstance(anyString());
        verifyNoInteractions(entityRecordPort);
    }

    @Test
    void deferredSystemCompletionDoesNotRequireInteractiveNextApproverSelection() {
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId("task-1")).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);
        when(task.getId()).thenReturn("task-1");
        when(task.getAssignee()).thenReturn("admin");
        when(task.getProcessInstanceId()).thenReturn("proc-1");

        service.completeDeferredTask(
                "task-1",
                "admin",
                "approve",
                "",
                null,
                null,
                null);

        verifyNoInteractions(nextApproverOverrideService);
        verify(taskService).complete(eq("task-1"), eq("admin"), anyMap());
    }

    /** 候选人凭待办身份查看任务，打开详情不能自动认领 */
    @Test
    void candidateCanReadTaskWithoutEntityApprovalCapability() {
        mockCandidateTask("task-1");

        service.requireTaskAccess("task-1");

        verify(taskService, never()).claim(any(), any());
    }

    /** 在表单打开后任务已被接手，提交只能提示状态变化，不能抢回或保存审批数据。 */
    @Test
    void submittingTaskClaimedByAnotherUserReturnsConflictBeforeWrites() {
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId("task-1")).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);
        when(task.getAssignee()).thenReturn("bob");

        BusinessConflictException failure = assertThrows(BusinessConflictException.class,
                () -> service.completeTask("task-1", "admin", "approve", "同意", null, null));

        assertEquals("TASK_ALREADY_CLAIMED", failure.getErrorCode());
        verifyNoInteractions(nodeFormSubmissionService, processTaskService, operationLogMapper);
        verify(taskService, never()).claim(any(), any());
        verify(taskService, never()).complete(anyString(), anyString(), anyMap());
    }

    @Test
    void submittingCompletedTaskReturnsStableConflict() {
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId("task-1")).thenReturn(taskQuery);

        BusinessConflictException failure = assertThrows(BusinessConflictException.class,
                () -> service.completeTask("task-1", "admin", "approve", "同意", null, null));

        assertEquals("TASK_ALREADY_COMPLETED", failure.getErrorCode());
        verifyNoInteractions(nodeFormSubmissionService, processTaskService, operationLogMapper);
    }

    @Test
    void portClaimUsesCallerAuthorizationAndRecordsTheActualOperator() {
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId("task-1")).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);
        when(task.getId()).thenReturn("task-1");
        when(task.getProcessInstanceId()).thenReturn("proc-1");

        service.claimTaskForPort("task-1");

        verify(taskService).claim("task-1", "admin");
        verify(taskService, never()).getIdentityLinksForTask(anyString());
        verify(processTaskService).synchronizeClaimedTask("task-1", "proc-1", "admin");
        verify(operationLogMapper).insert(org.mockito.ArgumentMatchers
                .<com.workflow.process.audit.infrastructure.persistence.record.ProcessOperationLog>argThat(
                        log -> "admin-id".equals(log.getOperatorId())));
    }

    @Test
    void missingLoginIsStillAnAccessDenialInsteadOfAClaimConflict() {
        UserContext.clear();
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId("task-1")).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);

        assertThrows(com.workflow.core.error.ForbiddenException.class,
                () -> service.claimTask("task-1"));

        verifyNoInteractions(nodeFormSubmissionService, processTaskService, operationLogMapper);
    }

    /** 候选人凭待办身份完成审批：先认领并同步，再完成任务、写入操作日志 */
    @Test
    void candidateCompletionClaimsAndCompletesWithoutEntityApprovalPermission() {
        mockCandidateTask("task-1");
        when(task.getProcessInstanceId()).thenReturn("proc-1");
        when(runtimeService.getVariable("proc-1", "entityCode")).thenReturn("expense");
        when(runtimeService.getVariable("proc-1", "entityDataId")).thenReturn("record-1");
        service.completeTask("task-1", "admin", "approve", "同意", null, null);

        var ordered = inOrder(taskService, processTaskService);
        ordered.verify(taskService).claim("task-1", "admin");
        ordered.verify(processTaskService).synchronizeClaimedTask("task-1", "proc-1", "admin");
        ordered.verify(taskService).complete(eq("task-1"), eq("admin"), anyMap());
        verify(operationLogMapper).insert(any(com.workflow.process.audit.infrastructure.persistence.record.ProcessOperationLog.class));
        verify(entityRecordPort).recordActivity(
                "expense", "record-1", "CLAIM", "认领任务", "proc-1", "task-1");
    }

    /** 与管理员流转给 lisi 的场景一致：普通办理人可完成本人任务。 */
    @Test
    void assignedUserCanApproveTheirOwnTaskWithoutEntityPermissions() {
        UserContext.setCurrentUser("lisi-id", "lisi");
        mockTask("task-lisi", "proc-1", "lisi");
        when(runtimeService.getVariable("proc-1", "entityCode")).thenReturn("expense");
        when(runtimeService.getVariable("proc-1", "entityDataId")).thenReturn("record-1");

        service.completeTask("task-lisi", "lisi", "approve", "同意", null, null);

        verify(taskService, never()).claim(any(), any());
        verify(taskService).complete(eq("task-lisi"), eq("lisi"), anyMap());
        verify(processTaskService).completeTask("task-lisi", "approve", "同意", null);
        verify(nodeFormSubmissionService).applyEditableData(eq(task), org.mockito.ArgumentMatchers.isNull(), any(Runnable.class));
    }

    /** 测试并发认领时另一用户抢先认领返回冲突：验证抛出业务冲突异常且不触发同步认领 */
    @Test
    void concurrentClaimReturnsConflictWhenAnotherUserWins() {
        Task latestTask = org.mockito.Mockito.mock(Task.class);
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId("task-1")).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task, latestTask);
        mockCandidateIdentity("task-1");
        when(task.getId()).thenReturn("task-1");
        when(task.getAssignee()).thenReturn(null);
        when(latestTask.getAssignee()).thenReturn("other-user");
        org.mockito.Mockito.doThrow(new RuntimeException("already claimed"))
                .when(taskService).claim("task-1", "admin");

        BusinessConflictException exception = assertThrows(
                BusinessConflictException.class,
                () -> service.claimTask("task-1"));

        assertEquals("TASK_ALREADY_CLAIMED", exception.getErrorCode());
        verify(processTaskService, never()).synchronizeClaimedTask(any(), any(), any());
    }

    /** 测试流程历史在运行时无记录时回退到本地任务评论：验证历史项的评论与结果取自本地任务 */
    @Test
    void processHistoryFallsBackToLocalTaskComment() {
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicProcessInstanceQuery);
        when(historicProcessInstanceQuery.processInstanceId("proc-1")).thenReturn(historicProcessInstanceQuery);
        when(historicProcessInstanceQuery.singleResult()).thenReturn(null);
        when(historyService.createHistoricTaskInstanceQuery()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.processInstanceId("proc-1")).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.finished()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.orderByHistoricTaskInstanceEndTime()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.asc()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.list()).thenReturn(List.of(historicTask));
        when(historicTask.getId()).thenReturn("task-1");
        when(historicTask.getName()).thenReturn("配置校验审批");
        when(historicTask.getProcessInstanceId()).thenReturn("proc-1");
        when(taskService.getTaskComments("task-1")).thenReturn(Collections.emptyList());

        ProcessTask localTask = new ProcessTask();
        localTask.setComment("配置校验审批通过");
        localTask.setAction("approve");
        when(processTaskService.getTaskByTaskId("task-1")).thenReturn(localTask);

        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.processInstanceId("proc-1")).thenReturn(taskQuery);
        when(taskQuery.list()).thenReturn(Collections.emptyList());
        when(operationLogMapper.selectList(any())).thenReturn(Collections.emptyList());

        var history = service.getProcessHistory("proc-1");

        assertEquals(1, history.size());
        assertEquals("配置校验审批通过", history.get(0).getComment());
        assertEquals("approve", history.get(0).getResult());
    }

    /** 多实例提前结束时，MI_END 并行任务不逐条作为取消记录，而是聚合成一条自动关闭汇总。 */
    @Test
    void processHistoryAggregatesMiEndTasksIntoAutoClosedSummary() {
        HistoricTaskInstance approved = mock(HistoricTaskInstance.class);
        when(approved.getId()).thenReturn("t1");
        when(approved.getName()).thenReturn("会签");
        when(approved.getTaskDefinitionKey()).thenReturn("review");
        when(approved.getProcessInstanceId()).thenReturn("proc-1");
        when(approved.getAssignee()).thenReturn("u1");
        when(approved.getEndTime()).thenReturn(new java.util.Date(3000));
        HistoricTaskInstance closed1 = mock(HistoricTaskInstance.class);
        when(closed1.getName()).thenReturn("会签");
        when(closed1.getTaskDefinitionKey()).thenReturn("review");
        when(closed1.getProcessInstanceId()).thenReturn("proc-1");
        when(closed1.getEndTime()).thenReturn(new java.util.Date(3000));
        when(closed1.getStartTime()).thenReturn(new java.util.Date(2000));
        when(closed1.getDeleteReason()).thenReturn("MI_END");
        HistoricTaskInstance closed2 = mock(HistoricTaskInstance.class);
        // 汇总显示名取组内首条记录的名称，本组首条是 closed1，故 closed2 的名称无需 stub。
        when(closed2.getTaskDefinitionKey()).thenReturn("review");
        when(closed2.getEndTime()).thenReturn(new java.util.Date(3000));
        when(closed2.getStartTime()).thenReturn(new java.util.Date(2000));
        when(closed2.getDeleteReason()).thenReturn("MI_END");

        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicProcessInstanceQuery);
        when(historicProcessInstanceQuery.processInstanceId("proc-1")).thenReturn(historicProcessInstanceQuery);
        when(historicProcessInstanceQuery.singleResult()).thenReturn(null);
        when(historyService.createHistoricTaskInstanceQuery()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.processInstanceId("proc-1")).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.finished()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.orderByHistoricTaskInstanceEndTime()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.asc()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.list()).thenReturn(List.of(approved, closed1, closed2));
        when(taskService.getTaskComments("t1")).thenReturn(Collections.emptyList());
        when(processTaskService.getTaskByTaskId("t1")).thenReturn(null);
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.processInstanceId("proc-1")).thenReturn(taskQuery);
        when(taskQuery.list()).thenReturn(Collections.emptyList());
        when(operationLogMapper.selectList(any())).thenReturn(Collections.emptyList());

        var history = service.getProcessHistory("proc-1");

        assertEquals(2, history.size());
        assertEquals("t1", history.get(0).getTaskId());
        var summary = history.get(1);
        assertEquals("会签", summary.getTaskName());
        assertEquals("auto_closed", summary.getResult());
        assertEquals(Boolean.TRUE, summary.getAutoClosed());
        assertEquals(2, summary.getAutoClosedCount());
        assertEquals("其余 2 个并行任务自动取消（节点已完成）", summary.getComment());
    }

    /** 两个不同节点恰好同名时，MI_END 汇总按任务定义键分组，不能合并成一条。 */
    @Test
    void processHistorySeparatesAutoClosedSummariesByDefinitionKey() {
        HistoricTaskInstance approvedA = mock(HistoricTaskInstance.class);
        when(approvedA.getId()).thenReturn("t1");
        when(approvedA.getName()).thenReturn("审批");
        when(approvedA.getTaskDefinitionKey()).thenReturn("node-a");
        when(approvedA.getProcessInstanceId()).thenReturn("proc-1");
        when(approvedA.getAssignee()).thenReturn("u1");
        when(approvedA.getEndTime()).thenReturn(new java.util.Date(3000));
        HistoricTaskInstance closedA = mock(HistoricTaskInstance.class);
        when(closedA.getName()).thenReturn("审批");
        when(closedA.getTaskDefinitionKey()).thenReturn("node-a");
        when(closedA.getProcessInstanceId()).thenReturn("proc-1");
        when(closedA.getEndTime()).thenReturn(new java.util.Date(3000));
        when(closedA.getStartTime()).thenReturn(new java.util.Date(2000));
        when(closedA.getDeleteReason()).thenReturn("MI_END");
        HistoricTaskInstance closedB = mock(HistoricTaskInstance.class);
        when(closedB.getName()).thenReturn("审批");
        when(closedB.getTaskDefinitionKey()).thenReturn("node-b");
        when(closedB.getProcessInstanceId()).thenReturn("proc-1");
        when(closedB.getEndTime()).thenReturn(new java.util.Date(3100));
        when(closedB.getStartTime()).thenReturn(new java.util.Date(2100));
        when(closedB.getDeleteReason()).thenReturn("MI_END");

        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicProcessInstanceQuery);
        when(historicProcessInstanceQuery.processInstanceId("proc-1")).thenReturn(historicProcessInstanceQuery);
        when(historicProcessInstanceQuery.singleResult()).thenReturn(null);
        when(historyService.createHistoricTaskInstanceQuery()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.processInstanceId("proc-1")).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.finished()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.orderByHistoricTaskInstanceEndTime()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.asc()).thenReturn(historicTaskInstanceQuery);
        when(historicTaskInstanceQuery.list()).thenReturn(List.of(approvedA, closedA, closedB));
        when(taskService.getTaskComments("t1")).thenReturn(Collections.emptyList());
        when(processTaskService.getTaskByTaskId("t1")).thenReturn(null);
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.processInstanceId("proc-1")).thenReturn(taskQuery);
        when(taskQuery.list()).thenReturn(Collections.emptyList());
        when(operationLogMapper.selectList(any())).thenReturn(Collections.emptyList());

        var history = service.getProcessHistory("proc-1");

        var summaries = history.stream()
                .filter(item -> "auto_closed".equals(item.getResult()))
                .toList();
        assertEquals(2, summaries.size(), "同名不同键的两个节点应各自有一条汇总");
        assertEquals("其余 1 个并行任务自动取消（节点已完成）", summaries.get(0).getComment());
        assertEquals("1 个并行任务自动取消（节点已结束）", summaries.get(1).getComment());
    }

    @Test
    void countersignRejectDoesNotVetoWhenRemainingVotesCanMeetRate() {
        mockTask("task-1", "proc-1", "admin");
        stubMultiInstanceTask("joint-review", "countersign", 50, false);
        stubInstanceProgress(4, 0, 0);

        service.completeTask("task-1", "admin", "reject", "不同意", null, null);

        verify(runtimeService, never()).setVariable(
                eq("proc-1"),
                eq("_wf_mi_rejected_joint_review"),
                any());
        verify(taskService).complete(eq("task-1"), eq("admin"), anyMap());
        verify(processTaskService).completeTask("task-1", "reject", "不同意", null);
    }

    @Test
    void countersignRejectFailsNodeWhenRemainingVotesCannotMeetRate() {
        mockTask("task-1", "proc-1", "admin");
        stubMultiInstanceTask("joint-review", "countersign", 100, false);
        stubInstanceProgress(3, 0, 0);

        service.completeTask("task-1", "admin", "reject", "不同意", null, null);

        org.mockito.ArgumentCaptor<java.util.Map<String, Object>> vars =
                org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
        verify(taskService).complete(eq("task-1"), eq("admin"), vars.capture());
        assertEquals("reject", vars.getValue().get("approved"));
        verify(runtimeService, never()).setVariable(
                eq("proc-1"),
                eq("_wf_mi_rejected_joint_review"),
                any());
    }

    @Test
    void countersignApproveIncrementsNodeScopedCount() {
        mockTask("task-1", "proc-1", "admin");
        stubMultiInstanceTask("joint-review");
        when(runtimeService.getVariable(eq("proc-1"), anyString()))
                .thenAnswer(invocation -> {
                    String name = invocation.getArgument(1);
                    return "_wf_mi_approved_count_joint_review".equals(name)
                            ? 1
                            : null;
                });

        service.completeTask("task-1", "admin", "approve", "同意", null, null);

        verify(runtimeService).setVariable(
                "proc-1", "_wf_mi_approved_count_joint_review", 2);
        verify(taskService).complete(eq("task-1"), eq("admin"), anyMap());
    }

    @Test
    void customActionDoesNotIncrementApprovedCount() {
        mockTask("task-1", "proc-1", "admin");
        stubMultiInstanceTask("joint-review");

        service.completeTask("task-1", "admin", "needMeeting", "开会", null, null);

        verify(runtimeService, never()).setVariable(
                eq("proc-1"),
                eq("_wf_mi_approved_count_joint_review"),
                any());
        verify(runtimeService, never()).setVariable(
                eq("proc-1"),
                eq("_wf_mi_rejected_joint_review"),
                any());
    }

    private void stubMultiInstanceTask(String nodeId) {
        stubMultiInstanceTask(nodeId, "countersign", 100, false);
    }

    private void stubMultiInstanceTask(
            String nodeId,
            String decision,
            int rate,
            boolean needAll) {
        when(task.getTaskDefinitionKey()).thenReturn(nodeId);
        when(task.getProcessDefinitionId()).thenReturn("def-1");
        org.flowable.bpmn.model.UserTask userTask =
                new org.flowable.bpmn.model.UserTask();
        userTask.setId(nodeId);
        userTask.setLoopCharacteristics(
                new org.flowable.bpmn.model.MultiInstanceLoopCharacteristics());
        org.flowable.bpmn.model.ExtensionElement assignee =
                new org.flowable.bpmn.model.ExtensionElement();
        assignee.setName("property");
        org.flowable.bpmn.model.ExtensionAttribute name =
                new org.flowable.bpmn.model.ExtensionAttribute();
        name.setName("name");
        name.setValue("assigneeConfig");
        org.flowable.bpmn.model.ExtensionAttribute value =
                new org.flowable.bpmn.model.ExtensionAttribute();
        value.setName("value");
        value.setValue("{\"multiInstanceDecision\":\"" + decision
                + "\",\"multiInstanceCompletionRate\":" + rate
                + ",\"multiInstanceNeedAllApprovers\":" + needAll + "}");
        assignee.addAttribute(name);
        assignee.addAttribute(value);
        userTask.addExtensionElement(assignee);
        org.flowable.bpmn.model.Process process =
                new org.flowable.bpmn.model.Process();
        process.addFlowElement(userTask);
        org.flowable.bpmn.model.BpmnModel model =
                new org.flowable.bpmn.model.BpmnModel();
        model.addProcess(process);
        when(repositoryService.getBpmnModel("def-1")).thenReturn(model);
    }

    private void stubInstanceProgress(int instances, int completed, int approved) {
        when(taskService.getVariableLocal("task-1", "nrOfInstances"))
                .thenReturn(instances);
        when(taskService.getVariableLocal("task-1", "nrOfCompletedInstances"))
                .thenReturn(completed);
        when(runtimeService.getVariable(eq("proc-1"), anyString()))
                .thenAnswer(invocation -> {
                    String name = invocation.getArgument(1);
                    if ("_wf_mi_approved_count_joint_review".equals(name)) {
                        return approved;
                    }
                    return null;
                });
    }

    private void mockCandidateIdentity(String taskId) {
        IdentityLink link = mock(IdentityLink.class);
        when(link.getType()).thenReturn("candidate");
        when(link.getUserId()).thenReturn("admin-id");
        when(taskService.getIdentityLinksForTask(taskId)).thenReturn(List.of(link));
    }

    /** Mock 一个已分配给指定处理人的任务查询链 */
    private void mockTask(String taskId, String processInstanceId, String assignee) {
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId(taskId)).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);
        when(task.getId()).thenReturn(taskId);
        when(task.getAssignee()).thenReturn(assignee);
        when(task.getProcessInstanceId()).thenReturn(processInstanceId);
    }

    /** Mock 一个候选任务，使用真实 candidate identity link 驱动统一身份校验。 */
    private void mockCandidateTask(String taskId) {
        when(taskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId(taskId)).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);
        mockCandidateIdentity(taskId);
        when(task.getId()).thenReturn(taskId);
        when(task.getAssignee()).thenReturn(null);
    }
}
