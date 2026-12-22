package com.workflow.process.runtime;

import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysUserGroupMapper;
import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import com.workflow.entity.data.application.EntityDataDynamicService;
import com.workflow.entity.definition.application.EntityStatusService;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.process.form.application.EntityFormRuntimeService;
import com.workflow.process.audit.infrastructure.persistence.mapper.ProcessOperationLogMapper;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessDefinitionConfigMapper;
import com.workflow.process.instance.api.response.ProcessDetailVO;
import com.workflow.process.instance.api.response.ProcessProgressDTO;
import com.workflow.process.instance.application.ProcessDetailRuntimeService;
import com.workflow.process.instance.application.ProcessProgressRuntimeService;
import com.workflow.process.instance.application.PublishedBpmnReader;
import com.workflow.process.publish.application.ProcessPublishedSnapshotService;
import com.workflow.process.task.application.LocalAddSignTaskAccessService;
import com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskMapper;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.ProcessEngineConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 使用真实 Flowable 多实例历史，验证提前结束时 MI_END 并行任务聚合及节点状态。 */
class ProcessProgressMiEndIntegrationTest {
    private ProcessEngine engine;
    private ProcessProgressRuntimeService progressService;
    private ProcessDetailRuntimeService detailService;

    @BeforeEach
    void setUp() {
        var configuration = ProcessEngineConfiguration
                .createStandaloneInMemProcessEngineConfiguration();
        configuration.setJdbcUrl("jdbc:h2:mem:progress_mi_end_" + UUID.randomUUID());
        configuration.setDatabaseSchemaUpdate(ProcessEngineConfiguration.DB_SCHEMA_UPDATE_TRUE);
        configuration.setAsyncExecutorActivate(false);
        configuration.setHistory("full");
        engine = configuration.buildProcessEngine();
        engine.getRepositoryService().createDeployment()
                .addString("progress-mi-end.bpmn20.xml", bpmn()).deploy();
        progressService = buildProgressService();
        detailService = buildDetailService();
    }

    @AfterEach
    void tearDown() {
        if (engine != null) {
            engine.close();
        }
    }

    @Test
    void miEndSiblingsCollapseIntoOneSummaryAndNodeStaysCompleted() {
        String instanceId = engine.getRuntimeService().startProcessInstanceByKey(
                "progress_mi_end", Map.of("approvers", List.of("u1", "u2", "u3"))).getId();
        var tasks = engine.getTaskService().createTaskQuery().processInstanceId(instanceId).list();
        assertEquals(3, tasks.size());
        var first = tasks.stream().filter(task -> "u1".equals(task.getAssignee())).findFirst().orElseThrow();
        engine.getTaskService().complete(first.getId());

        // 真实引擎在完成条件满足后删除其余并行任务，并写入删除原因 MI_END。
        var archived = engine.getHistoryService().createHistoricTaskInstanceQuery()
                .processInstanceId(instanceId).finished().list();
        assertEquals(2, archived.stream().filter(task -> "MI_END".equals(task.getDeleteReason())).count());

        ProcessProgressDTO progress = progressService.getProcessProgress(instanceId);
        assertEquals("RUNNING", progress.getStatus());
        assertTrue(progress.getCompletedNodes().contains("review"));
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
        assertEquals(Boolean.TRUE, summary.getAutoClosed());
        assertEquals(2, summary.getAutoClosedCount());
        assertEquals("其余 2 个并行任务自动取消（节点已完成）", summary.getComment());
        assertEquals(1, progress.getNodeAssigneesMap().get("review").size());
        assertEquals("u1", progress.getNodeAssigneesMap().get("review").get(0).getAssigneeId());
        assertEquals("COMPLETED", progress.getNodeAssigneeMap().get("review").getStatus());

        ProcessDetailVO detail = detailService.getProcessDetail(instanceId);
        assertTrue(detail.getCompletedNodes().contains("review"));
        assertEquals(2, detail.getHistory().stream()
                .filter(item -> "测试经理审批".equals(item.getTaskName())).count());
        var detailSummary = detail.getHistory().stream()
                .filter(item -> Boolean.TRUE.equals(item.getAutoClosed())).findFirst().orElseThrow();
        assertEquals("自动关闭", detailSummary.getAction());
        assertEquals(2, detailSummary.getAutoClosedCount());
        assertEquals("其余 2 个并行任务自动取消（节点已完成）", detailSummary.getComment());
        assertEquals("u1", detail.getNodeAssigneeMap().get("review").getAssigneeId());
        assertEquals("completed", detail.getNodeAssigneeMap().get("review").getStatus());

        // 历史查询端口同样不逐条返回 MI_END，而是按节点聚合为一条自动关闭汇总。
        var historyPage = queryAdapter(instanceId).pageTaskHistory(
                new com.workflow.port.process.model.query.ProcessHistoryQuery(
                        instanceId, null, null, null, null, null));
        var reviewItems = historyPage.items().stream()
                .filter(item -> "review".equals(item.nodeId())).toList();
        assertEquals(2, reviewItems.size());
        var autoClosedItem = reviewItems.stream()
                .filter(item -> "AUTO_CLOSED".equals(item.kind())).findFirst().orElseThrow();
        assertEquals("auto_closed", autoClosedItem.result());
        assertEquals("其余 2 个并行任务自动取消（节点已完成）", autoClosedItem.comment());
        assertNull(autoClosedItem.cancelReason());
        assertTrue(reviewItems.stream().noneMatch(item -> "MI_END".equals(item.cancelReason())));
    }

    private com.workflow.process.query.application.ProcessQueryAdapter queryAdapter(String instanceId) {
        var queryTime = new com.workflow.process.query.application.ProcessQueryTime("Asia/Shanghai");
        var projection = mock(com.workflow.process.query.application.ProcessProjectionReader.class);
        when(projection.instance(any())).thenReturn(new com.workflow.port.process.model.query.ProcessInstanceView(
                instanceId, null, null, "progress_mi_end", 1, null, null, "starter",
                com.workflow.port.process.model.ProcessLifecycle.RUNNING, null, null, null));
        return new com.workflow.process.query.application.ProcessQueryAdapter(
                engine.getHistoryService(), engine.getRuntimeService(), engine.getTaskService(),
                mock(com.workflow.process.command.application.ProcessInvocationAccess.class),
                mock(com.workflow.process.instance.application.ProcessInstanceAccessService.class),
                projection, queryTime,
                mock(com.workflow.process.task.application.ProcessTaskService.class),
                mock(com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskAddSignUserMapper.class),
                mock(com.workflow.process.task.infrastructure.persistence.mapper.ProcessTaskAddSignMapper.class),
                mock(LocalAddSignTaskAccessService.class),
                mock(com.workflow.process.instance.infrastructure.persistence.mapper.EntityProcessLinkMapper.class),
                mock(ProcessOperationLogMapper.class),
                mock(com.workflow.process.command.infrastructure.persistence.mapper.ProcessCommandRecordMapper.class),
                mock(com.workflow.process.task.application.TaskOperationApplicationService.class),
                mock(com.workflow.process.task.application.TaskApprovalQueryService.class),
                mock(com.workflow.process.task.application.operation.NodeOperationDecisionService.class),
                mock(com.workflow.process.task.application.TaskIdentityAccessService.class));
    }

    private ProcessProgressRuntimeService buildProgressService() {
        var snapshots = mock(ProcessPublishedSnapshotService.class);
        when(snapshots.getVersionByProcessDefinitionId(anyString())).thenReturn(null);
        return new ProcessProgressRuntimeService(
                engine.getRuntimeService(), engine.getHistoryService(), engine.getRepositoryService(),
                engine.getTaskService(), mock(SysUserService.class), mock(EntityDataDynamicService.class),
                mock(EntityFormRuntimeService.class), mock(EntityDefinitionMapper.class),
                mock(ProcessTaskMapper.class), mock(SysGroupMapper.class), mock(SysUserGroupMapper.class),
                mock(SysUserMapper.class), mock(ProcessOperationLogMapper.class), snapshots,
                mock(LocalAddSignTaskAccessService.class), mock(EntityStatusService.class),
                new PublishedBpmnReader(engine.getRepositoryService(), snapshots));
    }

    private ProcessDetailRuntimeService buildDetailService() {
        var snapshots = mock(ProcessPublishedSnapshotService.class);
        when(snapshots.getVersionByProcessDefinitionId(anyString())).thenReturn(null);
        var detail = new ProcessDetailRuntimeService(
                engine.getRuntimeService(), engine.getHistoryService(), engine.getRepositoryService(),
                engine.getTaskService(), mock(ProcessDefinitionConfigMapper.class),
                mock(SysUserService.class), mock(SysGroupMapper.class),
                new PublishedBpmnReader(engine.getRepositoryService(), snapshots));
        org.springframework.test.util.ReflectionTestUtils.setField(
                detail, "operationLogMapper", mock(ProcessOperationLogMapper.class));
        return detail;
    }

    private String bpmn() {
        return """
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn" targetNamespace="http://workflow.test/process">
                  <process id="progress_mi_end" name="多实例提前结束测试" isExecutable="true">
                    <startEvent id="start" />
                    <userTask id="review" name="测试经理审批" flowable:assignee="${assignee}">
                      <multiInstanceLoopCharacteristics isSequential="false"
                          flowable:collection="approvers" flowable:elementVariable="assignee">
                        <completionCondition>${nrOfCompletedInstances >= 1}</completionCondition>
                      </multiInstanceLoopCharacteristics>
                    </userTask>
                    <userTask id="after" name="后续处理" flowable:assignee="admin" />
                    <endEvent id="end" />
                    <sequenceFlow id="flow1" sourceRef="start" targetRef="review" />
                    <sequenceFlow id="flow2" sourceRef="review" targetRef="after" />
                    <sequenceFlow id="flow3" sourceRef="after" targetRef="end" />
                  </process>
                </definitions>
                """;
    }
}
