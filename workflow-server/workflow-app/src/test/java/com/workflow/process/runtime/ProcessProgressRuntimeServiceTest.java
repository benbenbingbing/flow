package com.workflow.process.runtime;

import com.workflow.process.instance.application.ProcessProgressRuntimeService;
import com.workflow.port.entity.model.ui.UiRuntimePurpose;
import com.workflow.entity.definition.application.EntityStatusService;
import com.workflow.process.task.application.LocalAddSignTaskAccessService;
import com.workflow.process.task.infrastructure.persistence.record.ProcessTask;
import com.workflow.core.error.ForbiddenException;

import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.process.audit.infrastructure.persistence.mapper.ProcessOperationLogMapper;
import com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysUserGroupMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityDefinition;
import com.workflow.entity.form.infrastructure.persistence.record.EntityForm;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormField;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormNode;
import com.workflow.process.form.infrastructure.persistence.record.ProcessNodeForm;
import com.workflow.process.definition.infrastructure.persistence.record.ProcessVersionHistory;
import com.workflow.process.publish.application.ProcessPublishedSnapshotService;
import com.workflow.entity.data.api.response.EntityDataDTO;
import com.workflow.entity.data.application.EntityDataDynamicService;
import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.process.form.application.EntityFormRuntimeService;
import com.workflow.process.instance.api.response.ProcessProgressDTO;
import com.workflow.process.instance.api.response.ProcessFormRuntimeDTO;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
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

import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流程进度运行时服务单元测试。
 *
 * <p>被测对象为 {@link ProcessProgressRuntimeService}，验证运行中流程进度构建
 * (含活动节点、已完成节点、节点历史、处理人映射)以及从发布快照加载表单配置。</p>
 */
class ProcessProgressRuntimeServiceTest {

    /** 节点数量增加时历史查询次数保持固定，并保留任务、执行和流程根变量的独立作用域。 */
    @Test
    void batchesHistoryWithoutCrossingRepeatedTaskOrExecutionScopes() {
        Fixture fixture = new Fixture();
        fixture.runningInstance(); fixture.processDefinition(); fixture.activeExecution();
        fixture.activeTask(); fixture.noOperationLogs();
        List<HistoricActivityInstance> activities = new java.util.ArrayList<>();
        List<HistoricTaskInstance> tasks = new java.util.ArrayList<>();
        List<org.flowable.variable.api.history.HistoricVariableInstance> variables = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            String taskId = "history-" + i;
            var activity = fixture.activity("repeated-node", "重复审批", "userTask", "user-" + i,
                    taskId, new Date(i * 1000L), new Date((i + 1) * 1000L));
            when(activity.getExecutionId()).thenReturn("execution-" + i);
            activities.add(activity);
            var task = mock(HistoricTaskInstance.class);
            when(task.getId()).thenReturn(taskId);
            when(task.getTaskDefinitionKey()).thenReturn("repeated-node");
            when(task.getEndTime()).thenReturn(new Date((i + 1) * 1000L));
            when(task.getAssignee()).thenReturn("user-" + i);
            tasks.add(task);
            if (i != 1) {
                variables.add(variable(taskId, "execution-" + i, "action", "action-" + i));
                variables.add(variable(taskId, "execution-" + i, "actionLabel", "任务-" + i));
            }
        }
        variables.add(variable(null, "execution-1", "actionLabel", "其他执行局部值"));
        variables.add(variable(null, "pi-1", "actionLabel", "旧流程根操作名"));
        when(fixture.activityQuery.list()).thenReturn(activities);
        when(fixture.historicTaskQuery.list()).thenReturn(tasks);
        when(fixture.variableQuery.list()).thenReturn(variables);
        var local = new ProcessTask();
        local.setTaskId("history-0"); local.setAction("LOCAL_ACTION"); local.setComment("本地操作记录");
        when(fixture.processTaskMapper.selectProgressHistoryByProcessInstanceId("pi-1")).thenReturn(List.of(local));
        var progress = fixture.service().getProcessProgress("pi-1");
        assertEquals(40, progress.getNodeHistory().size());
        assertEquals("LOCAL_ACTION", progress.getNodeHistory().get(0).getAction());
        assertEquals("任务-0", progress.getNodeHistory().get(0).getActionLabel());
        assertEquals("本地操作记录", progress.getNodeHistory().get(0).getComment());
        assertEquals("旧流程根操作名", progress.getNodeHistory().get(1).getActionLabel());
        assertEquals("其他执行局部值", progress.getNodeHistory().get(1).getVariables().get("actionLabel"));
        assertEquals("任务-39", progress.getNodeHistory().get(39).getActionLabel());
        assertEquals(40, progress.getNodeAssigneesMap().get("repeated-node").size());
        assertEquals("任务-39", progress.getNodeAssigneeMap().get("repeated-node").getActionLabel());
        verify(fixture.variableQuery).list();
        verify(fixture.variableQuery, never()).taskId(any(String.class));
        verify(fixture.variableQuery, never()).executionId(any(String.class));
        verify(fixture.taskService).getProcessInstanceComments("pi-1", "comment");
        verify(fixture.taskService, never()).getTaskComments(any(String.class));
        verify(fixture.processTaskMapper).selectProgressHistoryByProcessInstanceId("pi-1");
        verify(fixture.processTaskMapper, never()).selectByTaskId(any(String.class));
        verify(fixture.sysUserService).getDisplayNameMap(org.mockito.ArgumentMatchers.argThat(ids -> ids.contains("user-39")));
        verify(fixture.sysUserService, never()).getDisplayName(any(String.class));
    }

    /** 会签提前结束时，其余并行任务的 MI_END 聚合为一条汇总，节点保持已完成而非终止。 */
    @Test
    void multiInstanceMiEndSiblingsAggregateAndDoNotMarkNodeTerminated() {
        Fixture fixture = new Fixture();
        fixture.completedInstance(); fixture.processDefinition(); fixture.emptyRuntimeHistory(); fixture.noOperationLogs();
        when(fixture.sysUserService.getDisplayNameMap(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(Map.of("u1", "杨辉", "u2", "刘立恒", "u3", "王浩"));
        Date start = new Date(2000);
        Date ended = new Date(3000);
        var approved = fixture.activity("review", "测试经理审批", "userTask", "u1", "t1", start, ended);
        var sibling1 = fixture.activity("review", "测试经理审批", "userTask", "u2", "t2", start, ended);
        when(sibling1.getDeleteReason()).thenReturn("MI_END");
        var sibling2 = fixture.activity("review", "测试经理审批", "userTask", "u3", "t3", start, ended);
        when(sibling2.getDeleteReason()).thenReturn("MI_END");
        when(fixture.activityQuery.list()).thenReturn(List.of(approved, sibling1, sibling2));

        var task1 = mock(HistoricTaskInstance.class);
        when(task1.getId()).thenReturn("t1");
        when(task1.getTaskDefinitionKey()).thenReturn("review");
        when(task1.getAssignee()).thenReturn("u1");
        when(task1.getEndTime()).thenReturn(ended);
        var task2 = mock(HistoricTaskInstance.class);
        when(task2.getId()).thenReturn("t2");
        when(task2.getTaskDefinitionKey()).thenReturn("review");
        when(task2.getAssignee()).thenReturn("u2");
        when(task2.getEndTime()).thenReturn(ended);
        when(task2.getDeleteReason()).thenReturn("MI_END");
        var task3 = mock(HistoricTaskInstance.class);
        when(task3.getId()).thenReturn("t3");
        when(task3.getTaskDefinitionKey()).thenReturn("review");
        when(task3.getAssignee()).thenReturn("u3");
        when(task3.getEndTime()).thenReturn(ended);
        when(task3.getDeleteReason()).thenReturn("MI_END");
        when(fixture.historicTaskQuery.list()).thenReturn(List.of(task1, task2, task3));
        when(fixture.processTaskMapper.selectProgressHistoryByProcessInstanceId("pi-1")).thenReturn(List.of());

        var progress = fixture.service().getProcessProgress("pi-1");

        assertEquals(List.of("review"), progress.getCompletedNodes());
        assertTrue(progress.getCancelledNodes().isEmpty());
        assertTrue(progress.getTerminatedNodes().isEmpty());
        var reviewHistory = progress.getNodeHistory().stream()
                .filter(node -> "review".equals(node.getNodeId())).toList();
        assertEquals(2, reviewHistory.size());
        assertEquals("u1", reviewHistory.get(0).getAssignee());
        assertEquals("COMPLETED", reviewHistory.get(0).getStatus());
        var summary = reviewHistory.get(1);
        assertEquals("AUTO_CLOSED", summary.getAction());
        assertEquals("自动关闭", summary.getActionLabel());
        assertEquals("COMPLETED", summary.getStatus());
        assertEquals(Boolean.TRUE, summary.getAutoClosed());
        assertEquals(2, summary.getAutoClosedCount());
        assertEquals("其余 2 个并行任务自动取消（节点已完成）", summary.getComment());
        assertEquals(1, progress.getNodeAssigneesMap().get("review").size());
        assertEquals("u1", progress.getNodeAssigneesMap().get("review").get(0).getAssigneeId());
        assertEquals("COMPLETED", progress.getNodeAssigneeMap().get("review").getStatus());
    }

    private org.flowable.variable.api.history.HistoricVariableInstance variable(String taskId, String executionId,
            String name, String value) {
        var variable = mock(org.flowable.variable.api.history.HistoricVariableInstance.class);
        when(variable.getTaskId()).thenReturn(taskId);
        when(variable.getExecutionId()).thenReturn(executionId);
        when(variable.getVariableName()).thenReturn(name);
        when(variable.getValue()).thenReturn(value);
        return variable;
    }

    /**
     * 查询运行中流程进度应包含活动节点、已完成节点与处理人映射。
     *
     * <p>场景：mock 运行实例、流程定义、历史活动与任务、活动任务，
     * 断言进度含状态 RUNNING、活动节点 task-1、已完成节点列表、节点历史与处理人。</p>
     */
    @Test
    void getProcessProgressBuildsRunningProgress() {
        Fixture fixture = new Fixture();
        ProcessProgressRuntimeService service = fixture.service();
        fixture.runningInstance();
        fixture.processDefinition();
        fixture.history();
        fixture.activeExecution();
        fixture.activeTask();
        fixture.noOperationLogs();
        when(fixture.sysUserService.getNicknameByUsername("admin")).thenReturn("管理员");
        when(fixture.sysUserService.getDisplayNameMap(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(Map.of("admin", "管理员"));

        ProcessProgressDTO progress = service.getProcessProgress("pi-1");

        assertEquals("pi-1", progress.getProcessInstanceId());
        assertEquals("RUNNING", progress.getStatus());
        assertEquals("pd-1", progress.getProcessDefinitionId());
        assertEquals(7, progress.getProcessVersion());
        assertEquals("expense_flow", progress.getProcessKey());
        assertEquals("expense_flow", progress.getProcessName());
        assertEquals(List.of("task-1"), progress.getActiveNodes());
        assertEquals(List.of("start-1", "task-0", "flow-1"), progress.getCompletedNodes());
        assertEquals(List.of("flow-1"), progress.getExecutedSequenceFlows());
        assertEquals("审批", progress.getNodeHistory().get(1).getNodeName());
        assertEquals("管理员", progress.getNodeHistory().get(1).getAssigneeName());
        assertEquals("task-1-runtime", progress.getTasks().get(0).getTaskId());
        assertEquals("管理员", progress.getNodeAssigneeMap().get("task-1").getAssigneeName());
    }

    /**
     * 已结束流程应从历史实例定位定义，并返回当时的实际版本。
     */
    @Test
    void getProcessProgressBuildsCompletedProcessVersion() {
        Fixture fixture = new Fixture();
        ProcessProgressRuntimeService service = fixture.service();
        fixture.completedInstance();
        fixture.processDefinition();
        fixture.emptyRuntimeHistory();
        fixture.noOperationLogs();

        ProcessProgressDTO progress = service.getProcessProgress("pi-1");

        assertEquals("COMPLETED", progress.getStatus());
        assertEquals("pd-1", progress.getProcessDefinitionId());
        assertEquals("expense_flow", progress.getProcessKey());
        assertEquals(7, progress.getProcessVersion());
    }

    @Test
    void cancellationUsesExecutionReasonInsteadOfCloseEndTimesAndIncludesWithdrawalHistory() {
        Fixture fixture = new Fixture();
        fixture.completedInstance(); fixture.processDefinition(); fixture.emptyRuntimeHistory(); fixture.noOperationLogs();
        var historic = fixture.historicProcessQuery.singleResult();
        String reason = com.workflow.process.status.application.ProcessEndReason.encode("WITHDRAWN", "金额错误");
        when(historic.getDeleteReason()).thenReturn(reason);
        var completed = fixture.activity("finished", "已审批", "manualTask", null, null, new Date(1000), new Date(2000));
        var cancelled = fixture.activity("cancelled", "待审批", "manualTask", null, null, new Date(1500), new Date(2000));
        when(cancelled.getDeleteReason()).thenReturn(reason);
        when(fixture.activityQuery.list()).thenReturn(List.of(completed, cancelled));
        var progress = fixture.service().getProcessProgress("pi-1");
        assertEquals("COMPLETED", progress.getStatus());
        assertEquals("WITHDRAWN", progress.getEndType());
        assertEquals(List.of("finished"), progress.getCompletedNodes());
        assertEquals(List.of("cancelled"), progress.getCancelledNodes());
        var stopped = progress.getNodeHistory().stream().filter(node -> "cancelled".equals(node.getNodeId())).findFirst().orElseThrow();
        assertEquals("CANCELLED", stopped.getStatus());
        assertEquals("CANCELLED", stopped.getAction());
        assertTrue(progress.getNodeHistory().stream().anyMatch(node -> "流程撤回".equals(node.getNodeName()) && "金额错误".equals(node.getComment())));
    }

    /**
     * 流程历史决定节点表单身份，审批页面的发布坐标必须与当前表单和令牌一致。
     *
     * <p>旧节点绑定仍保存版本 2，当前表单已使用版本 1 的新指纹；返回旧版本
     * 会使打开审批时的事件请求与当前令牌不匹配。</p>
     */
    @Test
    void getProcessProgressUsesResolvedReleaseInsteadOfHistoricalBinding() {
        Fixture fixture = new Fixture();
        ProcessProgressRuntimeService service = fixture.service();
        fixture.runningInstance();
        fixture.processDefinition();
        fixture.history();
        fixture.activeExecution();
        fixture.activeTask();
        fixture.noOperationLogs();
        fixture.entityVariables();
        fixture.entityDefinition();
        fixture.entityData();
        fixture.publishedNodeForms();

        ProcessFormRuntimeDTO progress = service.getProcessFormRuntime("pi-1", "task-1-runtime");

        assertEquals("form-1", progress.getFormConfig().getFormId());
        assertEquals("审批表单", progress.getFormConfig().getFormName());
        assertEquals("approval-form", progress.getFormConfig().getFormKey());
        assertEquals(
                "current-form-graph-hash",
                progress.getFormConfig().getConfigHash());
        assertEquals(
                "{\"AFTER_LOAD\":{\"serviceId\":\"service-1\","
                        + "\"operationCode\":\"query\"}}",
                progress.getFormConfig()
                        .getDataSourceBindingsDocument());
        assertEquals(
                "当前表单标题",
                progress.getFormConfig().getFields().get(0)
                        .get("fieldLabel"));
        assertEquals(
                "{\"fieldCode\":\"name\",\"label\":\"当前表单标题\"}",
                progress.getFormConfig().getNodes().get(0)
                        .get("propsDocument"));
        assertEquals("data-1", progress.getEntityData().get("id"));
        assertEquals("RUNNING", progress.getStatus());
        assertEquals("FINANCE_REVIEW", progress.getEntityData().get("status"));
        assertEquals("RUNNING", progress.getEntityData().get("processStatus"));
        assertEquals("财务复核中", progress.getEntityData().get("_statusText"));
        assertEquals("pi-1", progress.getEntityData().get("processInstanceId"));
        assertEquals(
                LocalDateTime.of(2026, 7, 25, 10, 30),
                progress.getEntityData().get("processStartTime"));
        assertEquals(
                "task-1-runtime",
                progress.getEntityData().get("currentTaskId"));
        assertEquals(
                "当前审批",
                progress.getEntityData().get("currentTaskName"));
        verify(fixture.snapshotService)
                .getNodeFormsContextByProcessDefinitionId(
                        "pd-1",
                        "task-1");
        verify(fixture.entityFormRuntimeService).getByBinding(any(ProcessNodeForm.class),
                argThat(context -> context.purpose() == UiRuntimePurpose.ACTIVE_TASK
                        && "task-1-runtime".equals(context.taskId())
                        && "pi-1".equals(context.processInstanceId())
                        && "data-1".equals(context.recordId())));
    }

    /**
     * 节点未绑定表单时，默认表单应返回本次实际解析的发布版本。
     */
    @Test
    void getProcessProgressUsesResolvedDefaultFormReleaseVersion() {
        Fixture fixture = new Fixture();
        ProcessProgressRuntimeService service = fixture.service();
        fixture.runningInstance();
        fixture.processDefinition();
        fixture.history();
        fixture.activeExecution();
        fixture.activeTask();
        fixture.noOperationLogs();
        fixture.entityVariables();
        fixture.entityDefinition();
        fixture.entityData();
        fixture.noPublishedNodeForms();
        fixture.resolvedDefaultForm();

        ProcessFormRuntimeDTO progress = service.getProcessFormRuntime("pi-1", null);

        assertEquals("default-form", progress.getFormConfig().getFormKey());
    }

    /** 未显式绑表单的活动任务，也必须拿到绑定该任务和业务记录的默认表单令牌。 */
    @Test
    void activeTaskDefaultFormCarriesTaskBoundReleaseContext() {
        Fixture fixture = new Fixture();
        fixture.runningInstance();
        fixture.processDefinition();
        fixture.history();
        fixture.activeExecution();
        fixture.activeTask();
        fixture.noOperationLogs();
        fixture.entityVariables();
        fixture.entityDefinition();
        fixture.entityData();
        fixture.noPublishedNodeForms();
        fixture.resolvedDefaultForm();

        ProcessFormRuntimeDTO progress = fixture.service()
                .getProcessFormRuntime("pi-1", "task-1-runtime");

        assertEquals("default-form-graph-hash",
                progress.getFormConfig().getConfigHash());
        verify(fixture.entityFormRuntimeService).getDefaultForm(
                eq("entity-1"),
                argThat(context -> context.purpose() == UiRuntimePurpose.ACTIVE_TASK
                        && "history-1".equals(context.processVersionHistoryId())
                        && "task-1".equals(context.nodeId())
                        && "task-1-runtime".equals(context.taskId())
                        && "pi-1".equals(context.processInstanceId())
                        && "expense".equals(context.entityCode())
                        && "data-1".equals(context.recordId())));
    }

    @Test
    void publishedFormResolutionFailureDoesNotFallbackToDefaultForm() {
        Fixture fixture = new Fixture();
        ProcessProgressRuntimeService service = fixture.service();
        fixture.runningInstance();
        fixture.processDefinition();
        fixture.history();
        fixture.activeExecution();
        fixture.activeTask();
        fixture.noOperationLogs();
        fixture.entityVariables();
        fixture.entityDefinition();
        fixture.entityData();
        when(fixture.snapshotService
                .getNodeFormsContextByProcessDefinitionId(
                        "pd-1",
                        "task-1"))
                .thenThrow(new IllegalStateException(
                        "热修复有效快照完整性校验失败"));

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> service.getProcessFormRuntime("pi-1", null));

        assertTrue(
                exception.getMessage().contains(
                        "加载流程发布表单失败"));
        verify(fixture.entityFormRuntimeService, never())
                .getDefaultForm("entity-1");
    }

    @Test
    void oldInstanceUsesItsPublishedBpmnForApprovalConfiguration() {
        Fixture fixture = new Fixture();
        ProcessProgressRuntimeService service = fixture.service();
        fixture.runningInstance();
        fixture.processDefinition();
        fixture.history();
        fixture.activeExecution();
        fixture.activeTask();
        fixture.noOperationLogs();
        ProcessVersionHistory oldVersion = new ProcessVersionHistory();
        oldVersion.setBpmnXml("""
                <definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                             xmlns:flowable="http://flowable.org/bpmn">
                  <bpmn:process id="expense_flow">
                    <bpmn:userTask id="task-1">
                      <bpmn:extensionElements>
                        <flowable:properties>
                          <flowable:property name="approvalConfig"
                            value="{&quot;enabled&quot;:true,&quot;commentLabel&quot;:&quot;旧版审批意见&quot;,&quot;options&quot;:[
                              {&quot;value&quot;:&quot;legacyApprove&quot;,&quot;label&quot;:&quot;旧版通过&quot;},
                              {&quot;value&quot;:&quot;reject&quot;,&quot;remarkRequired&quot;:true,
                               &quot;requiredFieldCodes&quot;:[&quot;correction&quot;,&quot;reviewAttachment&quot;]}
                            ]}" />
                        </flowable:properties>
                      </bpmn:extensionElements>
                    </bpmn:userTask>
                  </bpmn:process>
                </definitions>
                """);
        when(fixture.snapshotService
                .getVersionByProcessDefinitionId("pd-1"))
                .thenReturn(oldVersion);

        ProcessFormRuntimeDTO progress = service.getProcessFormRuntime("pi-1", null);

        assertEquals(
                "旧版审批意见",
                progress.getApprovalConfig().getCommentLabel());
        assertEquals(
                "legacyApprove",
                progress.getApprovalConfig().getOptions().get(0).getValue());
        assertEquals(Boolean.FALSE, progress.getApprovalConfig().getOptions().get(0).getRemarkRequired());
        assertTrue(progress.getApprovalConfig().getOptions().get(1).getRemarkRequired());
        assertEquals(List.of(), progress.getApprovalConfig().getOptions().get(0).getRequiredFieldCodes());
        assertEquals(List.of("correction", "reviewAttachment"),
                progress.getApprovalConfig().getOptions().get(1).getRequiredFieldCodes());
        verify(fixture.snapshotService).getVersionByProcessDefinitionId("pd-1");
    }

    @Test
    void authorizedLocalAddSignUsesSourceNodePublishedFormAndKeepsChildTaskId() {
        Fixture fixture = new Fixture();
        fixture.runningInstance();
        fixture.processDefinition();
        fixture.history();
        fixture.activeExecution();
        fixture.activeTask();
        fixture.noOperationLogs();
        fixture.entityVariables();
        fixture.entityDefinition();
        fixture.entityData();
        fixture.publishedNodeForms();
        ProcessTask child = new ProcessTask();
        child.setTaskId("addsign-1");
        child.setNodeName("加签审批");
        child.setNodeId("stale-local-node");
        child.setAssigneeId("alice");
        Task source = mock(Task.class);
        when(source.getTaskDefinitionKey()).thenReturn("task-1");
        when(fixture.localAddSignTaskAccessService.requireCurrentUserAccess("addsign-1", "pi-1"))
                .thenReturn(new LocalAddSignTaskAccessService.AuthorizedAddSignTask(child, source));

        ProcessFormRuntimeDTO progress = fixture.service().getProcessFormRuntime("pi-1", "addsign-1");

        ProcessProgressDTO.TaskInfoDTO task = progress.getTasks().stream()
                .filter(item -> "addsign-1".equals(item.getTaskId())).findFirst().orElseThrow();
        assertEquals("task-1", task.getNodeId());
        assertEquals("alice", task.getAssignee());
        assertEquals("form-1", progress.getFormConfig().getFormId());
        verify(fixture.snapshotService).getNodeFormsContextByProcessDefinitionId("pd-1", "task-1");
        verify(fixture.snapshotService, never()).getNodeFormsContextByProcessDefinitionId("pd-1", "stale-local-node");
    }

    @Test
    void inaccessibleOrCrossInstanceLocalAddSignStopsBeforeFormAndEntityLoading() {
        Fixture fixture = new Fixture();
        fixture.runningInstance();
        fixture.processDefinition();
        fixture.history();
        fixture.activeExecution();
        fixture.activeTask();
        fixture.noOperationLogs();
        when(fixture.localAddSignTaskAccessService.requireCurrentUserAccess("addsign-other", "pi-1"))
                .thenThrow(new ForbiddenException("加签任务不属于当前用户或当前实例"));

        assertThrows(ForbiddenException.class,
                () -> fixture.service().getProcessFormRuntime("pi-1", "addsign-other"));

        org.mockito.Mockito.verifyNoInteractions(fixture.entityDataDynamicService, fixture.entityFormRuntimeService);
    }

    @Test
    void requestedParallelTaskSelectsItsOwnPublishedForm() {
        Fixture f = new Fixture(); f.runningInstance(); f.processDefinition(); f.activeTask();
        f.entityVariables(); f.entityDefinition(); f.entityData(); f.publishedNodeForms();
        var first = f.taskQuery.list().get(0);
        var second = mock(Task.class);
        when(second.getId()).thenReturn("parallel-task");
        when(second.getTaskDefinitionKey()).thenReturn("parallel-node");
        when(f.taskQuery.list()).thenReturn(List.of(first, second));
        var history = new ProcessVersionHistory(); history.setId("history-1");
        var binding = new ProcessNodeForm(); binding.setFormId("second-form"); binding.setNodeId("parallel-node");
        when(f.snapshotService.getNodeFormsContextByProcessDefinitionId("pd-1", "parallel-node"))
                .thenReturn(new ProcessPublishedSnapshotService.PublishedNodeForms(history, List.of(binding)));
        var form = new EntityForm(); form.setId("second-form");
        when(f.entityFormRuntimeService.getByBinding(eq(binding), any())).thenReturn(form);
        var result = f.service().getProcessFormRuntime("pi-1", "parallel-task");
        assertEquals("second-form", result.getFormConfig().getFormId());
        verify(f.snapshotService, never()).getNodeFormsContextByProcessDefinitionId("pd-1", "task-1");
        verify(f.entityFormRuntimeService).getByBinding(eq(binding), argThat(context ->
                "parallel-task".equals(context.taskId()) && "parallel-node".equals(context.nodeId())));
    }

    @Test
    void staleOrForeignTaskIsRejectedBeforeReadingEntity() {
        Fixture f = new Fixture(); f.runningInstance(); f.processDefinition(); f.activeTask();
        assertThrows(IllegalArgumentException.class,
                () -> f.service().getProcessFormRuntime("pi-1", "task-from-another-instance"));
        org.mockito.Mockito.verifyNoInteractions(f.entityDataDynamicService, f.entityFormRuntimeService);
        verify(f.runtimeService, never()).getVariables(any(String.class), any(java.util.Collection.class));
    }

    @Test
    void firstScreenDoesNotReadTimelineCommentsOrHistoryVariables() {
        Fixture f = new Fixture(); f.runningInstance(); f.processDefinition(); f.activeTask();
        f.entityVariables(); f.entityDefinition(); f.entityData(); f.publishedNodeForms();
        var result = f.service().getProcessFormRuntime("pi-1", "task-1-runtime");
        assertEquals("form-1", result.getFormConfig().getFormId());
        verify(f.entityDataDynamicService).findById("expense", "data-1");
        org.mockito.Mockito.verifyNoInteractions(f.historyService, f.processTaskMapper, f.operationLogMapper,
                f.sysGroupMapper, f.sysUserGroupMapper);
        verify(f.runtimeService).createProcessInstanceQuery();
        verify(f.runtimeService).getVariables(eq("pi-1"), any(java.util.Collection.class));
    }

    @Test
    void diagramDoesNotLoadOrResolveEntityForms() {
        Fixture f = new Fixture(); f.runningInstance(); f.processDefinition(); f.history();
        f.activeTask(); f.activeExecution(); f.noOperationLogs();
        f.service().getProcessProgress("pi-1");
        org.mockito.Mockito.verifyNoInteractions(f.entityDataDynamicService, f.entityFormRuntimeService,
                f.entityDefinitionMapper, f.entityStatusService);
    }

    @Test
    void finishedFormUsesOnlyRootCoordinatesAndLastUserActivity() {
        Fixture f = new Fixture(); f.completedInstance(); f.processDefinition(); f.entityDefinition();
        f.entityData(); f.publishedNodeForms();
        when(f.activityQuery.activityType("userTask")).thenReturn(f.activityQuery);
        when(f.activityQuery.finished()).thenReturn(f.activityQuery);
        when(f.activityQuery.orderByHistoricActivityInstanceEndTime()).thenReturn(f.activityQuery);
        when(f.activityQuery.desc()).thenReturn(f.activityQuery);
        when(f.activityQuery.orderByHistoricActivityInstanceStartTime()).thenReturn(f.activityQuery);
        when(f.activityQuery.orderBy(any(org.flowable.common.engine.api.query.QueryProperty.class))).thenReturn(f.activityQuery);
        var last = f.activity("task-1", "最后审批", "userTask", "alice", "t", new Date(1), new Date(2));
        when(f.activityQuery.listPage(0, 1)).thenReturn(List.of(last));
        var entityCoordinate = variable(null, "pi-1", "entityCode", "expense");
        var recordCoordinate = variable(null, "pi-1", "entityDataId", "data-1");
        when(f.variableQuery.singleResult()).thenReturn(entityCoordinate, recordCoordinate);
        var result = f.service().getProcessFormRuntime("pi-1", null);
        assertEquals("COMPLETED", result.getStatus());
        assertEquals("form-1", result.getFormConfig().getFormId());
        verify(f.variableQuery, org.mockito.Mockito.times(2)).excludeLocalVariables();
        verify(f.variableQuery, never()).list();
        verify(f.activityQuery, never()).list();
    }

    /** 测试夹具：封装 mock 依赖、查询桩与场景构造方法 */
    private static class Fixture {
        final RuntimeService runtimeService = mock(RuntimeService.class);
        final HistoryService historyService = mock(HistoryService.class);
        final RepositoryService repositoryService = mock(RepositoryService.class);
        final TaskService taskService = mock(TaskService.class);
        final SysUserService sysUserService = mock(SysUserService.class);
        final EntityDataDynamicService entityDataDynamicService = mock(EntityDataDynamicService.class);
        final EntityStatusService entityStatusService = mock(EntityStatusService.class);
        final EntityFormRuntimeService entityFormRuntimeService =
                mock(EntityFormRuntimeService.class);
        final EntityDefinitionMapper entityDefinitionMapper = mock(EntityDefinitionMapper.class);
        final ProcessTaskMapper processTaskMapper = mock(ProcessTaskMapper.class);
        final SysGroupMapper sysGroupMapper = mock(SysGroupMapper.class);
        final SysUserGroupMapper sysUserGroupMapper = mock(SysUserGroupMapper.class);
        final SysUserMapper sysUserMapper = mock(SysUserMapper.class);
        final ProcessOperationLogMapper operationLogMapper = mock(ProcessOperationLogMapper.class);
        final ProcessPublishedSnapshotService snapshotService = mock(ProcessPublishedSnapshotService.class);
        final LocalAddSignTaskAccessService localAddSignTaskAccessService = mock(LocalAddSignTaskAccessService.class);

        final ProcessInstanceQuery processInstanceQuery = mock(ProcessInstanceQuery.class);
        final ProcessDefinitionQuery processDefinitionQuery = mock(ProcessDefinitionQuery.class);
        final HistoricActivityInstanceQuery activityQuery = mock(HistoricActivityInstanceQuery.class);
        final HistoricProcessInstanceQuery historicProcessQuery =
                mock(HistoricProcessInstanceQuery.class);
        final ExecutionQuery executionQuery = mock(ExecutionQuery.class);
        final TaskQuery taskQuery = mock(TaskQuery.class);
        final HistoricTaskInstanceQuery historicTaskQuery = mock(HistoricTaskInstanceQuery.class);
        final HistoricVariableInstanceQuery variableQuery = mock(HistoricVariableInstanceQuery.class);

        /** 构造夹具，设置各查询链路的 mock 返回值 */
        Fixture() {
            when(runtimeService.createProcessInstanceQuery()).thenReturn(processInstanceQuery);
            when(processInstanceQuery.processInstanceId("pi-1")).thenReturn(processInstanceQuery);
            when(repositoryService.createProcessDefinitionQuery()).thenReturn(processDefinitionQuery);
            when(processDefinitionQuery.processDefinitionId("pd-1")).thenReturn(processDefinitionQuery);
            when(historyService.createHistoricActivityInstanceQuery()).thenReturn(activityQuery);
            when(activityQuery.processInstanceId("pi-1")).thenReturn(activityQuery);
            when(activityQuery.orderByHistoricActivityInstanceStartTime()).thenReturn(activityQuery);
            when(activityQuery.asc()).thenReturn(activityQuery);
            when(historyService.createHistoricProcessInstanceQuery())
                    .thenReturn(historicProcessQuery);
            when(historicProcessQuery.processInstanceId("pi-1"))
                    .thenReturn(historicProcessQuery);
            when(runtimeService.createExecutionQuery()).thenReturn(executionQuery);
            when(executionQuery.processInstanceId("pi-1")).thenReturn(executionQuery);
            when(taskService.createTaskQuery()).thenReturn(taskQuery);
            when(taskQuery.processInstanceId("pi-1")).thenReturn(taskQuery);
            when(taskQuery.includeIdentityLinks()).thenReturn(taskQuery);
            when(historyService.createHistoricTaskInstanceQuery()).thenReturn(historicTaskQuery);
            when(historicTaskQuery.processInstanceId("pi-1")).thenReturn(historicTaskQuery);
            when(historicTaskQuery.finished()).thenReturn(historicTaskQuery);
            when(historyService.createHistoricVariableInstanceQuery()).thenReturn(variableQuery);
            when(variableQuery.taskId("hist-task-1")).thenReturn(variableQuery);
            when(variableQuery.executionId("exec-1")).thenReturn(variableQuery);
            when(variableQuery.processInstanceId("pi-1")).thenReturn(variableQuery);
            when(variableQuery.excludeLocalVariables()).thenReturn(variableQuery);
            when(variableQuery.variableName("action")).thenReturn(variableQuery);
            when(variableQuery.variableName("actionLabel")).thenReturn(variableQuery);
            when(variableQuery.variableName(any(String.class)))
                    .thenReturn(variableQuery);
            when(variableQuery.list()).thenReturn(List.of());
            when(variableQuery.singleResult()).thenReturn(null);
            when(taskService.getTaskComments("hist-task-1")).thenReturn(List.of());
            when(processTaskMapper.selectByTaskId("hist-task-1")).thenReturn(null);
        }

        /** 设置运行中流程实例桩数据 */
        void runningInstance() {
            ProcessInstance processInstance = mock(ProcessInstance.class);
            when(processInstance.getProcessDefinitionId()).thenReturn("pd-1");
            when(processInstanceQuery.singleResult()).thenReturn(processInstance);
        }

        /** 设置已结束流程实例，定义 ID 只从历史实例提供 */
        void completedInstance() {
            HistoricProcessInstance historicInstance =
                    mock(HistoricProcessInstance.class);
            when(historicInstance.getEndTime()).thenReturn(new java.util.Date());
            when(historicInstance.getProcessDefinitionId())
                    .thenReturn("pd-1");
            when(historicProcessQuery.singleResult())
                    .thenReturn(historicInstance);
        }

        /** 设置无活动、无任务的历史记录，覆盖空流程的版本诊断场景 */
        void emptyRuntimeHistory() {
            when(activityQuery.list()).thenReturn(List.of());
            when(historicTaskQuery.list()).thenReturn(List.of());
            when(taskQuery.list()).thenReturn(List.of());
        }

        /** 设置流程定义桩数据，含 Key 与名称 */
        void processDefinition() {
            ProcessDefinition processDefinition = mock(ProcessDefinition.class);
            when(processDefinition.getId()).thenReturn("pd-1");
            when(processDefinition.getKey()).thenReturn("expense_flow");
            when(processDefinition.getName()).thenReturn("expense_flow");
            when(processDefinition.getVersion()).thenReturn(7);
            when(processDefinitionQuery.singleResult()).thenReturn(processDefinition);
        }

        /** 设置历史活动与历史任务桩数据，含开始节点、审批任务与连线 */
        void history() {
            HistoricActivityInstance start = activity("start-1", "开始", "startEvent", null, null, new Date(1000), new Date(1500));
            HistoricActivityInstance task = activity("task-0", "审批", "userTask", "admin", "hist-task-1", new Date(2000), new Date(3000));
            HistoricActivityInstance flow = activity("flow-1", "连线", "sequenceFlow", null, null, new Date(1500), new Date(1600));
            when(activityQuery.list()).thenReturn(List.of(start, task, flow));

            HistoricTaskInstance historicTask = mock(HistoricTaskInstance.class);
            when(historicTask.getId()).thenReturn("hist-task-1");
            when(historicTask.getTaskDefinitionKey()).thenReturn("task-0");
            when(historicTask.getAssignee()).thenReturn("admin");
            when(historicTask.getEndTime()).thenReturn(new Date(3000));
            when(historicTaskQuery.list()).thenReturn(List.of(historicTask));
        }

        /**
         * 构造历史活动实例桩对象。
         *
         * @param id 活动 ID
         * @param name 活动名称
         * @param type 活动类型
         * @param assignee 处理人
         * @param taskId 关联任务 ID
         * @param startTime 开始时间
         * @param endTime 结束时间
         * @return 已设置属性的 mock 历史活动实例
         */
        HistoricActivityInstance activity(String id, String name, String type, String assignee,
                                          String taskId, Date startTime, Date endTime) {
            HistoricActivityInstance activity = mock(HistoricActivityInstance.class);
            when(activity.getActivityId()).thenReturn(id);
            when(activity.getActivityName()).thenReturn(name);
            when(activity.getActivityType()).thenReturn(type);
            when(activity.getAssignee()).thenReturn(assignee);
            when(activity.getTaskId()).thenReturn(taskId);
            when(activity.getExecutionId()).thenReturn("exec-1");
            when(activity.getStartTime()).thenReturn(startTime);
            when(activity.getEndTime()).thenReturn(endTime);
            when(activity.getDurationInMillis()).thenReturn(endTime != null ? endTime.getTime() - startTime.getTime() : null);
            return activity;
        }

        /** 设置活动执行桩数据，活动 ID 为 task-1 */
        void activeExecution() {
            Execution execution = mock(Execution.class);
            when(execution.getActivityId()).thenReturn("task-1");
            when(executionQuery.list()).thenReturn(List.of(execution));
        }

        /** 设置当前活动任务桩数据 */
        void activeTask() {
            Task task = mock(Task.class);
            when(task.getId()).thenReturn("task-1-runtime");
            when(task.getName()).thenReturn("当前审批");
            when(task.getTaskDefinitionKey()).thenReturn("task-1");
            when(task.getAssignee()).thenReturn("admin");
            when(task.getCreateTime()).thenReturn(new Date(4000));
            when(taskQuery.list()).thenReturn(List.of(task));
        }

        /** 设置操作日志查询返回空列表 */
        void noOperationLogs() {
            when(operationLogMapper.selectList(any())).thenReturn(List.of());
        }

        /** 设置实体相关流程变量桩数据(entityCode、entityDataId、formKey 为 null) */
        void entityVariables() {
            when(runtimeService.getVariables(eq("pi-1"), any(java.util.Collection.class)))
                    .thenReturn(Map.of("entityCode", "expense", "entityDataId", "data-1"));
        }

        /** 设置实体定义桩数据，编码为 expense */
        void entityDefinition() {
            EntityDefinition definition = new EntityDefinition();
            definition.setId("entity-1");
            definition.setEntityCode("expense");
            when(entityDefinitionMapper.findByEntityCode("expense")).thenReturn(Optional.of(definition));
        }

        /** 设置实体运行时数据 DTO 桩数据 */
        void entityData() {
            EntityDataDTO dto = new EntityDataDTO();
            dto.setId("data-1");
            dto.setStatus("FINANCE_REVIEW");
            dto.setProcessStatus("RUNNING");
            when(entityStatusService.getStatusNameMap("expense")).thenReturn(Map.of("FINANCE_REVIEW", "财务复核中"));
            dto.setCode("EXP-1");
            dto.setProcessInstanceId("pi-1");
            dto.setProcessStartTime(LocalDateTime.of(2026, 7, 25, 10, 30));
            dto.setCurrentTaskId("task-1-runtime");
            dto.setCurrentTaskName("当前审批");
            when(entityDataDynamicService.findById("expense", "data-1")).thenReturn(dto);
        }

        /** 设置发布快照节点表单与表单运行时绑定桩数据 */
        void publishedNodeForms() {
            ProcessNodeForm nodeForm = new ProcessNodeForm();
            nodeForm.setNodeId("task-1");
            nodeForm.setFormId("form-1");
            nodeForm.setFormReleaseId("release-2");
            nodeForm.setFormReleaseVersion(2);
            nodeForm.setIsReadonly(1);
            nodeForm.setSortOrder(0);
            ProcessVersionHistory history =
                    new ProcessVersionHistory();
            history.setId("history-1");
            when(snapshotService.getNodeFormsContextByProcessDefinitionId(
                    "pd-1",
                    "task-1"))
                    .thenReturn(
                            new ProcessPublishedSnapshotService.PublishedNodeForms(
                                    history,
                                    List.of(nodeForm)));

            EntityForm form = new EntityForm();
            form.setId("form-1");
            form.setFormName("审批表单");
            form.setFormKey("approval-form");
            form.setLayoutType("vertical");
            // 新发布配置使用当前指纹，故意与流程历史里的 release-2 / v2 不同。
            form.setRuntimeReleaseId("current-form-hash");
            form.setRuntimeReleaseVersion(1);
            form.setEffectiveReleaseId("current-form-hash");
            form.setHotfixApplied(false);
            form.setConfigHash("current-form-graph-hash");
            form.setDataSourceBindingsDocument(
                    "{\"AFTER_LOAD\":{\"serviceId\":\"service-1\","
                            + "\"operationCode\":\"query\"}}");
            EntityFormField field = new EntityFormField();
            field.setId("field-1");
            field.setFieldCode("name");
            field.setFieldName("名称");
            field.setFieldLabel("当前表单标题");
            field.setFieldType("STRING");
            field.setComponentType("input");
            form.setFields(List.of(field));
            EntityFormNode node = new EntityFormNode();
            node.setId("node-1");
            node.setNodeKey("name");
            node.setNodeType("FIELD");
            node.setPropsDocument(
                    "{\"fieldCode\":\"name\","
                            + "\"label\":\"当前表单标题\"}");
            form.setNodes(List.of(node));
            when(entityFormRuntimeService.getByBinding(
                    org.mockito.ArgumentMatchers.same(nodeForm),
                    org.mockito.ArgumentMatchers.any(
                            com.workflow.port.entity.context.ui.UiRuntimeResolutionContext.class)))
                    .thenReturn(form);
        }

        /** 设置当前节点在流程发布快照中未绑定表单 */
        void noPublishedNodeForms() {
            ProcessVersionHistory history = new ProcessVersionHistory();
            history.setId("history-1");
            when(snapshotService.getNodeFormsContextByProcessDefinitionId(
                    "pd-1",
                    "task-1"))
                    .thenReturn(
                            new ProcessPublishedSnapshotService.PublishedNodeForms(
                                    history,
                                    List.of()));
        }

        /** 设置带实际发布坐标的默认运行时表单 */
        void resolvedDefaultForm() {
            EntityForm form = new EntityForm();
            form.setId("form-default");
            form.setFormName("默认表单");
            form.setFormKey("default-form");
            form.setRuntimeReleaseId("default-release-4");
            form.setRuntimeReleaseVersion(4);
            form.setConfigHash("default-form-graph-hash");
            when(entityFormRuntimeService.getDefaultForm(
                    eq("entity-1"),
                    any(com.workflow.port.entity.context.ui.UiRuntimeResolutionContext.class)))
                    .thenReturn(form);
        }

        /** 组装并返回被测服务实例 */
        ProcessProgressRuntimeService service() {
            return new ProcessProgressRuntimeService(
                    runtimeService, historyService, repositoryService, taskService,
                    sysUserService, entityDataDynamicService, entityFormRuntimeService,
                    entityDefinitionMapper, processTaskMapper, sysGroupMapper, sysUserGroupMapper,
                    sysUserMapper, operationLogMapper, snapshotService, localAddSignTaskAccessService, entityStatusService,
                    new com.workflow.process.instance.application.PublishedBpmnReader(repositoryService, snapshotService));
        }
    }
}
