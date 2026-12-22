package com.workflow.service;

import com.workflow.process.task.application.TaskActionService;
import com.workflow.process.task.application.TaskAddSignService;
import com.workflow.process.task.application.TaskIdentityAccessService;
import com.workflow.process.task.application.operation.NodeOperationCapabilityService;
import com.workflow.process.task.application.operation.NodeOperationDecisionService;
import com.workflow.process.task.application.operation.NodeOperationPolicy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.security.context.UserContext;
import com.workflow.core.error.ForbiddenException;
import com.workflow.process.task.api.request.TaskAddSignRequest;
import com.workflow.process.task.infrastructure.persistence.record.ProcessTask;
import com.workflow.process.task.infrastructure.persistence.record.ProcessTaskAddSign;
import com.workflow.process.task.infrastructure.persistence.record.ProcessTaskAddSignUser;
import com.workflow.process.audit.infrastructure.persistence.record.ProcessOperationLog;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskAddSignMapper;
import com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskAddSignUserMapper;
import com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskMapper;
import com.workflow.process.audit.infrastructure.persistence.mapper.ProcessOperationLogMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 任务加签服务测试。
 *
 * <p>被测对象：{@link TaskAddSignService}，覆盖前加签/后加签/并行加签的子任务创建与激活、
 * 并行源任务完成等待子任务、最后一个并行子任务终结源任务、加签前锁定源任务镜像等场景。
 */
@ExtendWith(MockitoExtension.class)
class TaskAddSignServiceTest {
    @Mock TaskService taskService;
    @Mock com.workflow.process.action.application.FlowActionDispatcher businessActions;
    @Mock TaskQuery taskQuery;
    @Mock Task task;
    @Mock ProcessTaskMapper processTaskMapper;
    @Mock ProcessTaskAddSignMapper addSignMapper;
    @Mock ProcessTaskAddSignUserMapper addSignUserMapper;
    @Mock ProcessOperationLogMapper operationLogMapper;
    @Mock SysUserMapper userMapper;
    @Mock NodeOperationCapabilityService nodeOperationCapabilityService;
    @Mock TaskActionService taskActionService;
    @Mock TaskIdentityAccessService taskIdentityAccessService;

    /** 被测加签服务 */
    TaskAddSignService service;

    /** 装配被测服务并预置源任务、加签记录与用户的 Mock 返回值 */
    @BeforeEach
    void setUp() {
        service = new TaskAddSignService(new com.workflow.process.action.application.FlowActionOperationDispatcher(businessActions, mock(org.flowable.engine.RuntimeService.class), mock(org.flowable.engine.HistoryService.class)),
                taskService,
                processTaskMapper,
                addSignMapper,
                addSignUserMapper,
                operationLogMapper,
                userMapper,
                new ObjectMapper(),
                nodeOperationCapabilityService,
                taskActionService,
                taskIdentityAccessService);
        UserContext.setCurrentUser("admin-id", "admin");
        lenient().when(taskService.createTaskQuery()).thenReturn(taskQuery);
        lenient().when(taskQuery.taskId(anyString())).thenReturn(taskQuery);
        lenient().when(taskQuery.singleResult()).thenReturn(task);
        lenient().when(task.getId()).thenReturn("source-task");
        lenient().when(task.getAssignee()).thenReturn("admin");
        lenient().when(task.getProcessInstanceId()).thenReturn("process-1");
        lenient().when(task.getProcessDefinitionId()).thenReturn("definition-1");
        lenient().when(task.getTaskDefinitionKey()).thenReturn("approve-node");
        lenient().when(task.getExecutionId()).thenReturn("execution-1");
        lenient().when(processTaskMapper.selectByTaskId("source-task")).thenReturn(sourceMirror());
        lenient().when(processTaskMapper.selectByTaskIdForUpdate("source-task")).thenReturn(sourceMirror());
        lenient().when(addSignMapper.insert(any(ProcessTaskAddSign.class))).thenAnswer(invocation -> {
            ProcessTaskAddSign value = invocation.getArgument(0);
            value.setId("add-sign-1");
            return 1;
        });
        lenient().when(userMapper.selectByUsername("reviewer")).thenReturn(enabledUser());
    }

    /** 清理用户上下文，避免用例间污染 */
    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test void addSignStagesRunBeforePersistenceAndAfterAllChildrenAreCreated() {
        service.addSign("source-task", request("PARALLEL"));
        var events = ArgumentCaptor.forClass(com.workflow.process.action.domain.FlowActionTriggerEvent.class);
        var order = inOrder(businessActions, addSignMapper, processTaskMapper, operationLogMapper);
        order.verify(businessActions).dispatch(argThat(event -> "TASK_ADD_SIGNING".equals(event.getTriggerTiming())));
        order.verify(addSignMapper).insert(any(ProcessTaskAddSign.class));
        order.verify(processTaskMapper).insert(any(ProcessTask.class));
        order.verify(operationLogMapper).insert(any(ProcessOperationLog.class));
        order.verify(businessActions).dispatch(argThat(event -> "TASK_ADD_SIGNED".equals(event.getTriggerTiming())));
        verify(businessActions, times(2)).dispatch(events.capture());
        assertEquals(List.of("TASK_ADD_SIGNING", "TASK_ADD_SIGNED"),
                events.getAllValues().stream().map(com.workflow.process.action.domain.FlowActionTriggerEvent::getTriggerTiming).toList());
        assertEquals(List.of("reviewer"), events.getValue().getOperationParameters().get("userIds"));
        assertEquals("PARALLEL", events.getValue().getOperationParameters().get("type"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"TASK_ADD_SIGNING"})
    void rejectingAddSignStopsBeforeCreatingRecordsOrChildren(String stage) {
        doAnswer(call -> {
            com.workflow.process.action.domain.FlowActionTriggerEvent event = call.getArgument(0);
            if (stage.equals(event.getTriggerTiming())) throw new IllegalArgumentException("业务不允许加签");
            return null;
        }).when(businessActions).dispatch(any());
        assertThrows(IllegalArgumentException.class, () -> service.addSign("source-task", request("BEFORE")));
        verify(addSignMapper, never()).insert(any(ProcessTaskAddSign.class));
        verify(processTaskMapper, never()).insert(any(ProcessTask.class));
        verifyNoInteractions(operationLogMapper);
    }

    /** 覆盖通过、驳回、继续等待和最后子任务收口的全部返回分支。 */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"BEFORE,false,0,approve", "PARALLEL,true,0,approve", "AFTER,true,0,approve",
            "AFTER,false,0,approve", "PARALLEL,true,1,approve", "PARALLEL,true,0,reject"})
    void localChildUsesApprovalStagesAndNeverFakesAnEngineCompletion(String type, boolean sourceCompleted, long pending, String action) {
        prepareTimingChild(type, sourceCompleted, pending);
        service.completeAddSignTask("child-task", action, "子任务意见");
        var events = ArgumentCaptor.forClass(com.workflow.process.action.domain.FlowActionTriggerEvent.class);
        verify(businessActions, times(2)).dispatch(events.capture());
        assertEquals(List.of("TASK_SUBMITTING", "TASK_SUBMITTED"),
                events.getAllValues().stream().map(com.workflow.process.action.domain.FlowActionTriggerEvent::getTriggerTiming).toList());
        for (var event : events.getAllValues()) {
            assertEquals("LOCAL_ADD_SIGN", event.getTaskKind()); assertEquals("child-task", event.getTaskId());
            assertEquals("source-task", event.getSourceTaskId()); assertEquals("approve-node", event.getElementId());
            assertEquals(action, event.getApprovalAction());
        }
        verify(taskService, never()).complete(anyString(), anyMap());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"TASK_SUBMITTING"})
    void localChildRejectionLeavesChildAndSourceUntouched(String stage) {
        prepareTimingChild("BEFORE", false, 0);
        doAnswer(call -> {
            com.workflow.process.action.domain.FlowActionTriggerEvent event = call.getArgument(0);
            if (stage.equals(event.getTriggerTiming())) throw new IllegalArgumentException("禁止办理子任务");
            return null;
        }).when(businessActions).dispatch(any());
        assertThrows(IllegalArgumentException.class, () -> service.completeAddSignTask("child-task", "approve", "意见"));
        verify(processTaskMapper, never()).completeTask(any(), any(), any(), any(), anyLong());
        verify(addSignUserMapper, never()).completeByGeneratedTaskId(anyString());
        verifyNoInteractions(taskActionService, operationLogMapper);
    }

    @Test void invalidChildActionDoesNotInvokeBusinessExtensions() {
        prepareTimingChild("BEFORE", false, 0);
        assertThrows(IllegalArgumentException.class, () -> service.completeAddSignTask("child-task", "transfer", "意见"));
        verifyNoInteractions(businessActions);
        verify(processTaskMapper, never()).completeTask(any(), any(), any(), any(), anyLong());
    }

    private void prepareTimingChild(String type, boolean sourceCompleted, long pending) {
        var child = new ProcessTaskAddSignUser(); child.setAddSignId("add-sign-1");
        child.setUserId("admin"); child.setStatus("TODO"); child.setGeneratedTaskId("child-task");
        var mirror = sourceMirror(); mirror.setTaskId("child-task"); mirror.setStatus(ProcessTask.STATUS_TODO);
        when(addSignUserMapper.findByGeneratedTaskId("child-task")).thenReturn(child);
        when(addSignUserMapper.findByGeneratedTaskIdForUpdate("child-task")).thenReturn(child);
        when(addSignMapper.selectByIdForUpdate("add-sign-1")).thenReturn(addSign(type, sourceCompleted));
        lenient().when(processTaskMapper.selectByTaskId("child-task")).thenReturn(mirror);
        lenient().when(addSignUserMapper.countPending("add-sign-1")).thenReturn(pending);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"AFTER,1,approve", "PARALLEL,1,approve", "PARALLEL,0,approve", "AFTER,1,reject"})
    void sourceStagingUsesUnifiedApprovalTimingsAroundPersistence(String type, long pending, String action) {
        when(addSignMapper.findOpenBySourceTaskIdForUpdate("source-task")).thenReturn(addSign(type, false));
        lenient().when(addSignUserMapper.countPending("add-sign-1")).thenReturn(pending);
        lenient().when(addSignUserMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.handleSourceCompletion("source-task", "admin", action, "意见", "办理", Map.of("amount", 12)));
        var order = inOrder(businessActions, addSignMapper, processTaskMapper);
        order.verify(businessActions).dispatch(argThat(event -> "TASK_SUBMITTING".equals(event.getTriggerTiming())));
        order.verify(addSignMapper).updateById(any(ProcessTaskAddSign.class));
        order.verify(processTaskMapper).updateById(any(ProcessTask.class));
        order.verify(businessActions).dispatch(argThat(event -> "TASK_SUBMITTED".equals(event.getTriggerTiming())
                && "ENGINE".equals(event.getTaskKind()) && event.getSubmittedFormData().equals(Map.of("amount", 12))));
        verify(businessActions, times(2)).dispatch(any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"TASK_SUBMITTING"})
    void sourceStagingRejectionPreventsSavingSubmissionAndActivatingChildren(String stage) {
        when(addSignMapper.findOpenBySourceTaskIdForUpdate("source-task")).thenReturn(addSign("AFTER", false));
        doAnswer(call -> {
            com.workflow.process.action.domain.FlowActionTriggerEvent event = call.getArgument(0);
            if (stage.equals(event.getTriggerTiming())) throw new IllegalArgumentException("暂不允许源任务提交");
            return null;
        }).when(businessActions).dispatch(any());
        assertThrows(IllegalArgumentException.class, () -> service.handleSourceCompletion(
                "source-task", "admin", "approve", "意见", "通过", Map.of("amount", 12)));
        verify(addSignMapper, never()).updateById(any(ProcessTaskAddSign.class));
        verify(processTaskMapper, never()).updateById(any(ProcessTask.class));
        verify(addSignUserMapper, never()).activateHeld(anyString());
        verifyNoInteractions(taskActionService, operationLogMapper);
    }

    /** 测试前加签创建可见子任务：验证插入的子任务状态为 TODO、节点类型为 ADD_SIGN */
    @Test
    void beforeAddSignCreatesVisibleChild() {
        service.addSign("source-task", request("BEFORE"));

        ArgumentCaptor<ProcessTask> taskCaptor = ArgumentCaptor.forClass(ProcessTask.class);
        verify(processTaskMapper).insert(taskCaptor.capture());
        assertEquals(ProcessTask.STATUS_TODO, taskCaptor.getValue().getStatus());
        assertEquals("ADD_SIGN", taskCaptor.getValue().getNodeType());
        assertEquals(60, taskCaptor.getValue().getPriority());
    }

    /** 测试后加签创建挂起子任务并在源任务提交后激活：验证子任务初始 HOLD，源任务完成时激活挂起用户 */
    @Test
    void afterAddSignCreatesHeldChildAndActivatesAfterSourceSubmission() {
        service.addSign("source-task", request("AFTER"));
        ArgumentCaptor<ProcessTask> taskCaptor = ArgumentCaptor.forClass(ProcessTask.class);
        verify(processTaskMapper).insert(taskCaptor.capture());
        assertEquals(ProcessTask.STATUS_HOLD, taskCaptor.getValue().getStatus());

        ProcessTaskAddSign open = addSign("AFTER", false);
        open.setOperatorId("integration-user");
        when(addSignMapper.findOpenBySourceTaskIdForUpdate("source-task")).thenReturn(open);
        when(addSignUserMapper.selectList(any())).thenReturn(List.of());

        assertTrue(service.handleSourceCompletion(
                "source-task", "admin", "approve", "同意", "通过", null));
        assertEquals("admin", open.getOperatorId());
        verify(addSignUserMapper).activateHeld("add-sign-1");
        verify(taskActionService, never()).completeDeferredTask(any(), any(), any(), any(), any(), any(), any());
    }

    /** 测试并行源任务提交时等待子任务完成：验证不终结延迟任务且源任务更新为 WAITING */
    @Test
    void parallelSourceSubmissionWaitsForChildren() {
        ProcessTaskAddSign open = addSign("PARALLEL", false);
        when(addSignMapper.findOpenBySourceTaskIdForUpdate("source-task")).thenReturn(open);
        when(addSignUserMapper.countPending("add-sign-1")).thenReturn(1L);

        assertTrue(service.handleSourceCompletion(
                "source-task", "admin", "approve", "同意", "通过", null));

        verify(taskActionService, never()).completeDeferredTask(any(), any(), any(), any(), any(), any(), any());
        ArgumentCaptor<ProcessTask> sourceCaptor = ArgumentCaptor.forClass(ProcessTask.class);
        verify(processTaskMapper).updateById(sourceCaptor.capture());
        assertEquals(ProcessTask.STATUS_WAITING, sourceCaptor.getValue().getStatus());
    }

    /** 测试最后一个并行子任务终结延迟的源任务：验证子任务完成后触发 completeDeferredTask */
    @Test
    void lastParallelChildFinalizesDeferredSource() {
        ProcessTaskAddSign open = addSign("PARALLEL", true);
        ProcessTaskAddSignUser child = new ProcessTaskAddSignUser();
        child.setAddSignId("add-sign-1");
        child.setUserId("admin");
        child.setGeneratedTaskId("child-task");
        child.setStatus("TODO");
        ProcessTask childMirror = sourceMirror();
        childMirror.setTaskId("child-task");
        childMirror.setStatus(ProcessTask.STATUS_TODO);
        when(addSignUserMapper.findByGeneratedTaskId("child-task")).thenReturn(child);
        when(addSignUserMapper.findByGeneratedTaskIdForUpdate("child-task")).thenReturn(child);
        when(processTaskMapper.selectByTaskId("child-task")).thenReturn(childMirror);
        when(addSignMapper.selectByIdForUpdate("add-sign-1")).thenReturn(open);
        when(addSignUserMapper.countPending("add-sign-1")).thenReturn(0L);

        service.completeAddSignTask("child-task", "approve", "同意");

        verify(taskActionService).completeDeferredTask(
                "source-task", "admin", "approve", "原任务已提交", null, "通过", null);
    }

    /** 接收人只承担待办责任；自动收口的已提交审批仍归原提交人，包含原账号已删除的情况。 */
    @Test
    void transferredWaitingSourceRestoresOriginalSubmitterBeforeAutomaticCompletion() {
        ProcessTaskAddSign open = addSign("PARALLEL", true);
        ProcessTask waitingSource = prepareTransferredWaitingSource(open);
        when(processTaskMapper.selectByTaskIdForUpdate("source-task")).thenReturn(waitingSource);
        when(processTaskMapper.updateById(any(ProcessTask.class))).thenReturn(1);

        service.completeAddSignTask("child-task", "approve", "同意");

        var order = inOrder(taskService, processTaskMapper, taskActionService);
        order.verify(taskService).setAssignee("source-task", "admin");
        order.verify(processTaskMapper).updateById(argThat((ProcessTask value) ->
                Long.valueOf(1).equals(value.getId()) && "admin".equals(value.getAssigneeId())
                        && "admin".equals(value.getAssigneeName()) && "user".equals(value.getAssigneeType())
                        && value.getStatus() == null && value.getAction() == null && value.getComment() == null));
        order.verify(taskActionService).completeDeferredTask(
                "source-task", "admin", "approve", "原任务已提交", null, "通过", null);
        assertEquals("admin", open.getOperatorId());
    }

    /** 必须重新选择下一审批人时不能把任务交回旧账号，接收人仍应能完成这次人工确认。 */
    @Test
    void transferredWaitingSourceKeepsRecipientWhenNextApproverNeedsConfirmation() {
        ProcessTaskAddSign open = addSign("PARALLEL", true);
        ProcessTask waitingSource = prepareTransferredWaitingSource(open);
        when(processTaskMapper.selectByTaskId("source-task")).thenReturn(waitingSource);
        when(taskActionService.requiresManualNextApproverForDeferredCompletion(
                "source-task", "approve", "原任务已提交", "通过", null)).thenReturn(true);

        service.completeAddSignTask("child-task", "approve", "同意");

        verify(taskService, never()).setAssignee(anyString(), anyString());
        verify(taskActionService, never()).completeDeferredTask(any(), any(), any(), any(), any(), any(), any());
        assertEquals("recipient", waitingSource.getAssigneeId());
        assertEquals("接收人", waitingSource.getAssigneeName());
        assertEquals(ProcessTask.STATUS_TODO, waitingSource.getStatus());
        assertFalse(Boolean.TRUE.equals(open.getSourceCompleted()));
        assertEquals("COMPLETED", open.getStatus());
    }

    /** 模拟原审批已提交后交接给 recipient，再由其完成最后一条加签任务的场景。 */
    private ProcessTask prepareTransferredWaitingSource(ProcessTaskAddSign open) {
        UserContext.setCurrentUser("recipient-id", "recipient");
        lenient().when(task.getAssignee()).thenReturn("recipient");
        ProcessTaskAddSignUser child = new ProcessTaskAddSignUser();
        child.setAddSignId("add-sign-1");
        child.setUserId("recipient");
        child.setGeneratedTaskId("child-task");
        child.setStatus("TODO");
        ProcessTask childMirror = sourceMirror();
        childMirror.setId(2L);
        childMirror.setTaskId("child-task");
        childMirror.setAssigneeId("recipient");
        ProcessTask waitingSource = sourceMirror();
        waitingSource.setStatus(ProcessTask.STATUS_WAITING);
        waitingSource.setAssigneeId("recipient");
        waitingSource.setAssigneeName("接收人");
        when(addSignUserMapper.findByGeneratedTaskId("child-task")).thenReturn(child);
        when(addSignUserMapper.findByGeneratedTaskIdForUpdate("child-task")).thenReturn(child);
        when(processTaskMapper.selectByTaskId("child-task")).thenReturn(childMirror);
        when(addSignMapper.selectByIdForUpdate("add-sign-1")).thenReturn(open);
        when(addSignUserMapper.countPending("add-sign-1")).thenReturn(0L);
        return waitingSource;
    }

    @Test
    void lastChildRestoresSourceWhenNextApproverNeedsConfirmation() {
        ProcessTaskAddSign open = addSign("PARALLEL", true);
        ProcessTaskAddSignUser child = new ProcessTaskAddSignUser();
        child.setAddSignId("add-sign-1");
        child.setUserId("admin");
        child.setGeneratedTaskId("child-task");
        child.setStatus("TODO");
        ProcessTask childMirror = sourceMirror();
        childMirror.setTaskId("child-task");
        childMirror.setStatus(ProcessTask.STATUS_TODO);
        ProcessTask waitingSource = sourceMirror();
        waitingSource.setStatus(ProcessTask.STATUS_WAITING);
        when(addSignUserMapper.findByGeneratedTaskId("child-task"))
                .thenReturn(child);
        when(addSignUserMapper.findByGeneratedTaskIdForUpdate("child-task"))
                .thenReturn(child);
        when(processTaskMapper.selectByTaskId("child-task"))
                .thenReturn(childMirror);
        when(processTaskMapper.selectByTaskId("source-task"))
                .thenReturn(waitingSource);
        when(addSignMapper.selectByIdForUpdate("add-sign-1"))
                .thenReturn(open);
        when(addSignUserMapper.countPending("add-sign-1"))
                .thenReturn(0L);
        when(taskActionService
                .requiresManualNextApproverForDeferredCompletion(
                        "source-task",
                        "approve",
                        "原任务已提交",
                        "通过",
                        null))
                .thenReturn(true);

        service.completeAddSignTask(
                "child-task", "approve", "同意");

        verify(taskActionService, never()).completeDeferredTask(
                any(), any(), any(), any(), any(), any(), any());
        assertEquals(ProcessTask.STATUS_TODO,
                waitingSource.getStatus());
        assertEquals("COMPLETED", open.getStatus());
        assertFalse(Boolean.TRUE.equals(open.getSourceCompleted()));
        verify(operationLogMapper).insert(
                argThat((ProcessOperationLog log) ->
                        "ADD_SIGN_NEXT_APPROVER_CONFIRMATION_REQUIRED"
                        .equals(log.getOperationType())));
    }

    /** 测试加签前先锁定源任务镜像再创建子任务：验证锁定与查询顺序，并写入操作日志 */
    @Test
    void addSignLocksSourceMirrorBeforeCreatingChildren() {
        service.addSign("source-task", request("PARALLEL"));

        var order = inOrder(processTaskMapper, addSignMapper);
        order.verify(processTaskMapper).selectByTaskIdForUpdate("source-task");
        order.verify(addSignMapper).findOpenBySourceTaskId("source-task");
        verify(operationLogMapper).insert(any(ProcessOperationLog.class));
    }

    /** 共享身份服务认可的候选组成员应能查看能力、预览并加签，不再依赖引擎用户组查询。 */
    @Test
    void candidateGroupOperatorUsesSharedAccessForOperationsPreviewAndAddSign() {
        when(task.getAssignee()).thenReturn(null);

        assertEquals(true, service.operations("source-task").get("addSign"));
        assertEquals(1, service.preview("source-task", List.of("reviewer"), "PARALLEL").get("taskCount"));
        service.addSign("source-task", request("PARALLEL"));

        verify(taskIdentityAccessService, times(3)).requireCurrentUserAccess(task);
        verify(taskQuery, never()).taskCandidateUser(anyString());
        verify(addSignMapper).insert(any(ProcessTaskAddSign.class));
    }

    /** 共享校验拒绝时，能力查询、预览与三类加签都必须在读取人员或写入记录前失败。 */
    @Test
    void deniedIdentityCannotBypassAccessThroughOperationsPreviewOrAnyAddSignType() {
        doThrow(new ForbiddenException("当前用户不是该任务的候选办理人"))
                .when(taskIdentityAccessService).requireCurrentUserAccess(task);

        assertThrows(ForbiddenException.class, () -> service.operations("source-task"));
        assertThrows(ForbiddenException.class,
                () -> service.preview("source-task", List.of("reviewer"), "PARALLEL"));
        for (String type : List.of("BEFORE", "PARALLEL", "AFTER")) {
            assertThrows(ForbiddenException.class, () -> service.addSign("source-task", request(type)));
        }

        verify(taskIdentityAccessService, times(5)).requireCurrentUserAccess(task);
        verifyNoInteractions(processTaskMapper, addSignMapper, addSignUserMapper,
                operationLogMapper, userMapper, nodeOperationCapabilityService);
    }

    /** 节点关闭加签时必须在锁定任务镜像和写入任何加签记录前失败。 */
    @Test
    void everyAddSignTypeStopsBeforePersistenceWhenNodeSwitchDenies() {
        List<NodeOperationPolicy.Operation> operations = List.of(
                NodeOperationPolicy.Operation.ADD_SIGN_BEFORE,
                NodeOperationPolicy.Operation.ADD_SIGN_PARALLEL,
                NodeOperationPolicy.Operation.ADD_SIGN_AFTER);
        for (NodeOperationPolicy.Operation operation : operations) {
            doThrow(new ForbiddenException("当前节点不允许加签"))
                    .when(nodeOperationCapabilityService)
                    .requireAllowed(
                            eq("source-task"),
                            eq(operation),
                            any(NodeOperationDecisionService.CheckContext.class));
        }

        for (String type : List.of("BEFORE", "PARALLEL", "AFTER")) {
            assertThrows(ForbiddenException.class,
                    () -> service.addSign("source-task", request(type)));
        }

        verify(processTaskMapper, never()).selectByTaskIdForUpdate(anyString());
        verify(processTaskMapper, never()).insert(any(ProcessTask.class));
        verify(addSignMapper, never()).insert(any(ProcessTaskAddSign.class));
        verify(addSignUserMapper, never()).insert(any(ProcessTaskAddSignUser.class));
        verify(operationLogMapper, never()).insert(any(ProcessOperationLog.class));
        verifyNoInteractions(businessActions);
    }

    /** 源任务被引擎删除时必须关闭编排：子任务跳过、记录置 CLOSED 并写自动关闭日志。 */
    @Test
    void deletedSourceTaskClosesOpenAddSignAndChildren() {
        ProcessTaskAddSign open = addSign("PARALLEL", false);
        ProcessTaskAddSignUser child = new ProcessTaskAddSignUser();
        child.setAddSignId("add-sign-1");
        child.setUserId("reviewer");
        child.setGeneratedTaskId("child-task");
        child.setStatus("TODO");
        ProcessTask childMirror = sourceMirror();
        childMirror.setId(2L);
        childMirror.setTaskId("child-task");
        when(addSignMapper.findOpenBySourceTaskIdForUpdate("source-task")).thenReturn(open);
        when(addSignUserMapper.selectList(any())).thenReturn(List.of(child));
        when(processTaskMapper.selectByTaskId("child-task")).thenReturn(childMirror);

        assertTrue(service.closeOrphanedByDeletedSourceTask("source-task", "源任务已被引擎删除"));

        assertEquals("CANCELLED", child.getStatus());
        verify(processTaskMapper).completeTask(eq(2L), eq(ProcessTask.STATUS_SKIP), eq("cancel"),
                eq("源任务已被引擎删除"), eq(0L));
        verify(addSignMapper).close("add-sign-1");
        verify(operationLogMapper).insert(argThat((ProcessOperationLog log) ->
                "ADD_SIGN_AUTO_CLOSED".equals(log.getOperationType())
                        && "system".equals(log.getOperatorId())
                        && !log.getNewValue().contains("discardedAction")));
        verify(taskActionService, never()).completeDeferredTask(any(), any(), any(), any(), any(), any(), any());
    }

    /** 正常收口路径已置终态的记录查不到进行中编排，监听器重复触发必须是无害空操作。 */
    @Test
    void deletedSourceTaskWithoutOpenAddSignIsNoOp() {
        when(addSignMapper.findOpenBySourceTaskIdForUpdate("source-task")).thenReturn(null);

        assertFalse(service.closeOrphanedByDeletedSourceTask("source-task", "源任务已被引擎删除"));

        verify(addSignMapper, never()).close(anyString());
        verifyNoInteractions(operationLogMapper, taskActionService);
    }

    /** 已暂存的源任务提交被孤儿收口丢弃时必须留痕，避免“已提交却无审批记录”无法排查。 */
    @Test
    void stagedSubmissionIsTracedWhenOrphanClosed() {
        ProcessTaskAddSign open = addSign("PARALLEL", true);
        when(addSignMapper.findOpenBySourceTaskIdForUpdate("source-task")).thenReturn(open);
        when(addSignUserMapper.selectList(any())).thenReturn(List.of());

        assertTrue(service.closeOrphanedByDeletedSourceTask("source-task", "源任务已被引擎删除"));

        verify(operationLogMapper).insert(argThat((ProcessOperationLog log) ->
                "ADD_SIGN_AUTO_CLOSED".equals(log.getOperationType())
                        && log.getOperationComment().contains("暂存的审批提交未生效")
                        && log.getNewValue().contains("\"discardedAction\":\"approve\"")
                        && log.getNewValue().contains("\"discardedBy\":\"admin\"")
                        && log.getNewValue().contains("\"discardedComment\":\"原任务已提交\"")));
    }

    /** 兜底对账只关闭源任务已不存在的编排，存活任务上的加签保持进行中。 */
    @Test
    void reconciliationClosesOnlyOrphanedAddSigns() {
        ProcessTaskAddSign alive = addSign("PARALLEL", false);
        alive.setId("add-sign-alive");
        alive.setSourceTaskId("alive-task");
        ProcessTaskAddSign orphan = addSign("AFTER", false);
        orphan.setId("add-sign-orphan");
        orphan.setSourceTaskId("dead-task");
        when(addSignMapper.findOpenByProcessInstanceId("process-1")).thenReturn(List.of(alive, orphan));
        when(addSignMapper.selectByIdForUpdate("add-sign-orphan")).thenReturn(orphan);
        when(addSignUserMapper.selectList(any())).thenReturn(List.of());

        assertEquals(1, service.closeOrphanedByProcessInstance("process-1", java.util.Set.of("alive-task")));

        verify(addSignMapper).close("add-sign-orphan");
        verify(addSignMapper, never()).close("add-sign-alive");
        verify(addSignMapper, never()).selectByIdForUpdate("add-sign-alive");
    }

    /** 兜底对账与并发收口竞争时，锁内重读已终态的记录必须跳过。 */
    @Test
    void reconciliationSkipsRecordsClosedConcurrently() {
        ProcessTaskAddSign orphan = addSign("PARALLEL", false);
        orphan.setSourceTaskId("dead-task");
        ProcessTaskAddSign closed = addSign("PARALLEL", false);
        closed.setStatus("COMPLETED");
        when(addSignMapper.findOpenByProcessInstanceId("process-1")).thenReturn(List.of(orphan));
        when(addSignMapper.selectByIdForUpdate("add-sign-1")).thenReturn(closed);

        assertEquals(0, service.closeOrphanedByProcessInstance("process-1", java.util.Set.of()));

        verify(addSignMapper, never()).close(anyString());
        verifyNoInteractions(operationLogMapper);
    }

    /** 构造指定加签类型的加签请求 */
    private TaskAddSignRequest request(String type) {
        TaskAddSignRequest request = new TaskAddSignRequest();
        request.setType(type);
        request.setUserIds(List.of("reviewer"));
        request.setCompletionPolicy("ALL");
        return request;
    }

    /** 构造指定类型与源任务完成状态的加签记录 */
    private ProcessTaskAddSign addSign(String type, boolean sourceCompleted) {
        ProcessTaskAddSign value = new ProcessTaskAddSign();
        value.setId("add-sign-1");
        value.setSourceTaskId("source-task");
        value.setOperationType(type);
        value.setStatus("ACTIVE");
        value.setOperatorId("admin");
        value.setSourceCompleted(sourceCompleted);
        value.setSourceAction("approve");
        value.setSourceActionLabel("通过");
        value.setSourceComment("原任务已提交");
        return value;
    }

    /** 构造源任务的本地镜像记录 */
    private ProcessTask sourceMirror() {
        ProcessTask value = new ProcessTask();
        value.setId(1L);
        value.setTaskId("source-task");
        value.setProcessInstanceId("process-1");
        value.setProcessDefinitionId("definition-1");
        value.setProcessKey("expense");
        value.setProcessName("费用流程");
        value.setNodeId("approve-node");
        value.setNodeName("经理审批");
        value.setStatus(ProcessTask.STATUS_TODO);
        value.setAssigneeId("admin");
        value.setPriority(60);
        return value;
    }

    /** 构造启用的测试用户 */
    private SysUser enabledUser() {
        SysUser value = new SysUser();
        value.setId("reviewer-id");
        value.setUsername("reviewer");
        value.setNickname("复核人");
        value.setStatus(SysUser.Status.ENABLED.getValue());
        value.setDeleted(0);
        return value;
    }
}
