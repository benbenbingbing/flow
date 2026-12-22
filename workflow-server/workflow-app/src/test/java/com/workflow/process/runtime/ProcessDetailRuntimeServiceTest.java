package com.workflow.process.runtime;

import com.workflow.process.instance.application.ProcessDetailRuntimeService;

import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessDefinitionConfigMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.process.instance.api.response.ProcessDetailVO;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstanceQuery;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.repository.ProcessDefinitionQuery;
import org.flowable.engine.runtime.Execution;
import org.flowable.engine.runtime.ExecutionQuery;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.runtime.ProcessInstanceQuery;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.flowable.task.api.history.HistoricTaskInstanceQuery;
import org.flowable.variable.api.history.HistoricVariableInstanceQuery;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 流程详情运行时服务单元测试。
 *
 * <p>被测对象为 {@link ProcessDetailRuntimeService}，验证运行中流程的详情构建：
 * 含状态、流程名、当前节点、历史任务列表与节点处理人映射。</p>
 */
class ProcessDetailRuntimeServiceTest {

    /**
     * 查询运行中流程详情应包含运行状态、流程名、当前节点与历史记录。
     *
     * <p>场景：mock 运行实例、流程定义、活动执行、已完成与活动任务，
     * 断言详情含状态 RUNNING、流程名、当前节点 task-1，
     * 历史含"流程发起"与"审批"两条记录，处理人映射含管理员。</p>
     */
    @Test
    void getProcessDetailBuildsRunningDetailAndHistory() {
        Fixture fixture = new Fixture();
        ProcessDetailRuntimeService service = fixture.service();
        fixture.runningInstance();
        fixture.processDefinition();
        fixture.activeExecution();
        fixture.finishedTask();
        fixture.activeTask();
        when(fixture.sysUserService.getNicknameByUsername("admin")).thenReturn("管理员");
        when(fixture.sysUserService.getDisplayName("admin")).thenReturn("管理员");

        ProcessDetailVO detail = service.getProcessDetail("pi-1");

        assertEquals("pi-1", detail.getInstanceId());
        assertEquals("RUNNING", detail.getStatus());
        assertEquals("expense_flow", detail.getProcessName());
        assertEquals("task-1", detail.getCurrentNodeId());
        assertEquals("task-1", detail.getCurrentNode());
        assertNotNull(detail.getHistory());
        assertEquals("流程发起", detail.getHistory().get(0).getTaskName());
        assertEquals("审批", detail.getHistory().get(1).getTaskName());
        assertEquals("管理员", detail.getHistory().get(1).getAssigneeName());
        assertEquals("processing", detail.getNodeAssigneeMap().get("task-1").getStatus());
    }

    @Test
    void cancelledTaskAndWithdrawalAuditRemainSeparateFromCompletedHistory() {
        Fixture fixture = new Fixture();
        ProcessDetailRuntimeService service = fixture.service();
        var logs = mock(com.workflow.process.audit.infrastructure.persistence.mapper.ProcessOperationLogMapper.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "operationLogMapper", logs);
        var historic = mock(HistoricProcessInstance.class);
        when(historic.getEndTime()).thenReturn(new Date(3000));
        when(historic.getDeleteReason()).thenReturn(
                com.workflow.process.status.application.ProcessEndReason.encode("WITHDRAWN", "修正金额"));
        var completed = mock(HistoricTaskInstance.class);
        when(completed.getName()).thenReturn("审批");
        when(completed.getEndTime()).thenReturn(new Date(3000));
        var cancelled = mock(HistoricTaskInstance.class);
        when(cancelled.getName()).thenReturn("审批");
        when(cancelled.getEndTime()).thenReturn(new Date(3000));
        when(cancelled.getDeleteReason()).thenReturn(
                com.workflow.process.status.application.ProcessEndReason.encode("WITHDRAWN", "修正金额"));
        @SuppressWarnings("unchecked")
        List<ProcessDetailVO.HistoryVO> result = org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                service, "buildHistory", "pi-1", historic, List.of(completed, cancelled));
        assertEquals(List.of("发起", "完成", "已取消", "撤回"), result.stream().map(ProcessDetailVO.HistoryVO::getAction).toList());
        assertEquals("修正金额", result.get(3).getComment());
    }

    /** 详情审批历史把同一节点同一次关闭的 MI_END 并行任务聚合成一条汇总。 */
    @Test
    void miEndTasksAggregateIntoOneAutoClosedSummaryInDetailHistory() {
        Fixture fixture = new Fixture();
        ProcessDetailRuntimeService service = fixture.service();
        var approved = mock(HistoricTaskInstance.class);
        when(approved.getName()).thenReturn("会签");
        when(approved.getId()).thenReturn("t1");
        when(approved.getAssignee()).thenReturn("admin");
        when(approved.getTaskDefinitionKey()).thenReturn("review");
        when(approved.getStartTime()).thenReturn(new Date(2000));
        when(approved.getEndTime()).thenReturn(new Date(3000));
        when(approved.getDurationInMillis()).thenReturn(1000L);
        var closed1 = mock(HistoricTaskInstance.class);
        when(closed1.getName()).thenReturn("会签");
        when(closed1.getId()).thenReturn("t2");
        when(closed1.getTaskDefinitionKey()).thenReturn("review");
        when(closed1.getStartTime()).thenReturn(new Date(2000));
        when(closed1.getEndTime()).thenReturn(new Date(3000));
        when(closed1.getDeleteReason()).thenReturn("MI_END");
        var closed2 = mock(HistoricTaskInstance.class);
        when(closed2.getName()).thenReturn("会签");
        when(closed2.getId()).thenReturn("t3");
        when(closed2.getTaskDefinitionKey()).thenReturn("review");
        when(closed2.getStartTime()).thenReturn(new Date(2000));
        when(closed2.getEndTime()).thenReturn(new Date(3000));
        when(closed2.getDeleteReason()).thenReturn("MI_END");

        @SuppressWarnings("unchecked")
        List<ProcessDetailVO.HistoryVO> result = org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                service, "buildHistory", "pi-1", null, List.of(approved, closed1, closed2));

        assertEquals(List.of("完成", "自动关闭"), result.stream().map(ProcessDetailVO.HistoryVO::getAction).toList());
        var summary = result.get(1);
        assertEquals(Boolean.TRUE, summary.getAutoClosed());
        assertEquals(2, summary.getAutoClosedCount());
        assertEquals("其余 2 个并行任务自动取消（节点已完成）", summary.getComment());
        assertEquals("会签", summary.getTaskName());
    }

    /** 详情已完成节点计算忽略 MI_END，真实撤回取消仍保留。 */
    @Test
    void completedNodesIgnoreMiEndButKeepRealCancellation() {
        Fixture fixture = new Fixture();
        ProcessDetailRuntimeService service = fixture.service();
        var review = mock(org.flowable.engine.history.HistoricActivityInstance.class);
        when(review.getActivityId()).thenReturn("review");
        when(review.getActivityType()).thenReturn("userTask");
        when(review.getEndTime()).thenReturn(new Date(3000));
        when(review.getDeleteReason()).thenReturn("MI_END");
        var stopped = mock(org.flowable.engine.history.HistoricActivityInstance.class);
        when(stopped.getActivityId()).thenReturn("stopped");
        when(stopped.getActivityType()).thenReturn("userTask");
        when(stopped.getEndTime()).thenReturn(new Date(3000));
        when(stopped.getDeleteReason()).thenReturn(
                com.workflow.process.status.application.ProcessEndReason.encode("WITHDRAWN", "撤回"));
        when(fixture.activityQuery.list()).thenReturn(List.of(review, stopped));

        var detail = new ProcessDetailVO();
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                service, "loadCompletedNodes", detail, "pi-1");

        assertEquals(List.of("review"), detail.getCompletedNodes());
    }

    /** 节点处理人映射跳过 MI_END 任务，避免自动关闭人员覆盖真实审批人。 */
    @Test
    void nodeAssigneeMapSkipsMiEndTasksSoRealApproverIsPreserved() {
        Fixture fixture = new Fixture();
        ProcessDetailRuntimeService service = fixture.service();
        when(fixture.sysUserService.getDisplayName("admin")).thenReturn("管理员");
        when(fixture.sysUserService.getDisplayName("u2")).thenReturn("刘立恒");
        var approved = mock(HistoricTaskInstance.class);
        when(approved.getTaskDefinitionKey()).thenReturn("review");
        when(approved.getAssignee()).thenReturn("admin");
        when(approved.getEndTime()).thenReturn(new Date(3000));
        var closed = mock(HistoricTaskInstance.class);
        when(closed.getTaskDefinitionKey()).thenReturn("review");
        when(closed.getAssignee()).thenReturn("u2");
        when(closed.getEndTime()).thenReturn(new Date(3001));
        when(closed.getDeleteReason()).thenReturn("MI_END");

        @SuppressWarnings("unchecked")
        var assignees = (java.util.Map<String, ProcessDetailVO.AssigneeVO>)
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                        service, "buildNodeAssigneeMap", "pi-1", null, List.of(approved, closed));

        assertEquals("admin", assignees.get("review").getAssigneeId());
        assertEquals("completed", assignees.get("review").getStatus());
    }

    /** 测试夹具：封装 mock 依赖、查询桩与场景构造方法 */
    private static class Fixture {
        final RuntimeService runtimeService = mock(RuntimeService.class);
        final HistoryService historyService = mock(HistoryService.class);
        final RepositoryService repositoryService = mock(RepositoryService.class);
        final TaskService taskService = mock(TaskService.class);
        final ProcessDefinitionConfigMapper processConfigMapper = mock(ProcessDefinitionConfigMapper.class);
        final SysUserService sysUserService = mock(SysUserService.class);
        final SysGroupMapper sysGroupMapper = mock(SysGroupMapper.class);

        final ProcessInstanceQuery processInstanceQuery = mock(ProcessInstanceQuery.class);
        final HistoricProcessInstanceQuery historicProcessQuery = mock(HistoricProcessInstanceQuery.class);
        final ProcessDefinitionQuery processDefinitionQuery = mock(ProcessDefinitionQuery.class);
        final ExecutionQuery executionQuery = mock(ExecutionQuery.class);
        final HistoricActivityInstanceQuery activityQuery = mock(HistoricActivityInstanceQuery.class);
        final HistoricTaskInstanceQuery historicTaskQuery = mock(HistoricTaskInstanceQuery.class);
        final HistoricVariableInstanceQuery variableQuery = mock(HistoricVariableInstanceQuery.class);
        final TaskQuery taskQuery = mock(TaskQuery.class);

        /** 构造夹具，设置各查询链路的 mock 返回值 */
        Fixture() {
            when(runtimeService.createProcessInstanceQuery()).thenReturn(processInstanceQuery);
            when(processInstanceQuery.processInstanceId("pi-1")).thenReturn(processInstanceQuery);
            when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicProcessQuery);
            when(historicProcessQuery.processInstanceId("pi-1")).thenReturn(historicProcessQuery);
            when(repositoryService.createProcessDefinitionQuery()).thenReturn(processDefinitionQuery);
            when(processDefinitionQuery.processDefinitionId("pd-1")).thenReturn(processDefinitionQuery);
            when(runtimeService.createExecutionQuery()).thenReturn(executionQuery);
            when(executionQuery.processInstanceId("pi-1")).thenReturn(executionQuery);
            when(historyService.createHistoricActivityInstanceQuery()).thenReturn(activityQuery);
            when(activityQuery.processInstanceId("pi-1")).thenReturn(activityQuery);
            when(activityQuery.orderByHistoricActivityInstanceStartTime()).thenReturn(activityQuery);
            when(activityQuery.asc()).thenReturn(activityQuery);
            when(activityQuery.list()).thenReturn(List.of());
            when(historyService.createHistoricTaskInstanceQuery()).thenReturn(historicTaskQuery);
            when(historicTaskQuery.processInstanceId("pi-1")).thenReturn(historicTaskQuery);
            when(historicTaskQuery.finished()).thenReturn(historicTaskQuery);
            when(historicTaskQuery.orderByHistoricTaskInstanceEndTime()).thenReturn(historicTaskQuery);
            when(historicTaskQuery.asc()).thenReturn(historicTaskQuery);
            when(historyService.createHistoricVariableInstanceQuery()).thenReturn(variableQuery);
            when(variableQuery.taskId("hist-task-1")).thenReturn(variableQuery);
            when(variableQuery.executionId("exec-1")).thenReturn(variableQuery);
            when(variableQuery.list()).thenReturn(List.of());
            when(taskService.createTaskQuery()).thenReturn(taskQuery);
            when(taskQuery.processInstanceId("pi-1")).thenReturn(taskQuery);
        }

        /** 设置运行中流程实例桩数据，含流程定义 ID 与发起人 */
        void runningInstance() {
            ProcessInstance processInstance = mock(ProcessInstance.class);
            when(processInstance.getProcessDefinitionId()).thenReturn("pd-1");
            when(processInstanceQuery.singleResult()).thenReturn(processInstance);

            HistoricProcessInstance historicInstance = mock(HistoricProcessInstance.class);
            when(historicInstance.getProcessDefinitionId()).thenReturn("pd-1");
            when(historicInstance.getStartUserId()).thenReturn("starter");
            when(historicInstance.getStartTime()).thenReturn(new Date(1000));
            when(historicInstance.getBusinessKey()).thenReturn("data-1");
            when(historicProcessQuery.singleResult()).thenReturn(historicInstance);
        }

        /** 设置流程定义桩数据，含流程 Key 与名称 */
        void processDefinition() {
            ProcessDefinition processDefinition = mock(ProcessDefinition.class);
            when(processDefinition.getName()).thenReturn("expense_flow");
            when(processDefinition.getKey()).thenReturn("expense_flow");
            when(processDefinitionQuery.singleResult()).thenReturn(processDefinition);
        }

        /** 设置活动执行桩数据，活动 ID 为 task-1 */
        void activeExecution() {
            Execution execution = mock(Execution.class);
            when(execution.getActivityId()).thenReturn("task-1");
            when(executionQuery.list()).thenReturn(List.of(execution));
        }

        /** 设置已完成的历史任务桩数据，含审批名称、处理人与时间区间 */
        void finishedTask() {
            HistoricTaskInstance task = mock(HistoricTaskInstance.class);
            when(task.getId()).thenReturn("hist-task-1");
            when(task.getName()).thenReturn("审批");
            when(task.getAssignee()).thenReturn("admin");
            when(task.getTaskDefinitionKey()).thenReturn("task-1");
            when(task.getExecutionId()).thenReturn("exec-1");
            when(task.getStartTime()).thenReturn(new Date(2000));
            when(task.getEndTime()).thenReturn(new Date(3000));
            when(task.getDurationInMillis()).thenReturn(1000L);
            when(historicTaskQuery.list()).thenReturn(List.of(task));
        }

        /** 设置当前活动任务桩数据，含任务定义 Key 与处理人 */
        void activeTask() {
            Task task = mock(Task.class);
            when(task.getId()).thenReturn("task-1-runtime");
            when(task.getTaskDefinitionKey()).thenReturn("task-1");
            when(task.getAssignee()).thenReturn("admin");
            when(task.getCreateTime()).thenReturn(new Date(4000));
            when(taskQuery.list()).thenReturn(List.of(task));
        }

        /** 组装并返回被测服务实例 */
        ProcessDetailRuntimeService service() {
            return new ProcessDetailRuntimeService(
                    runtimeService, historyService, repositoryService, taskService,
                    processConfigMapper, sysUserService, sysGroupMapper,
                    new com.workflow.process.instance.application.PublishedBpmnReader(repositoryService, org.mockito.Mockito.mock(com.workflow.process.publish.application.ProcessPublishedSnapshotService.class)));
        }
    }
}
