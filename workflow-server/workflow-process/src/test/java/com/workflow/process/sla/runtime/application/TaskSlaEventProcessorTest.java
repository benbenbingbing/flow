package com.workflow.process.sla.runtime.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.admin.organization.infrastructure.persistence.mapper.SysOrganizationMapper;
import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.port.system.SysUserLookupPort;
import com.workflow.core.error.ForbiddenException;
import com.workflow.process.assignment.application.PersonResolverRuntimeService;
import com.workflow.process.cc.application.ProcessCcNotificationPublisher;
import com.workflow.process.cc.application.ProcessCcService;
import com.workflow.process.cc.infrastructure.persistence.mapper.ProcessCcRecordMapper;
import com.workflow.process.cc.infrastructure.persistence.record.ProcessCcRecord;
import com.workflow.process.sla.runtime.infrastructure.persistence.mapper.ProcessTaskSlaEventMapper;
import com.workflow.process.sla.runtime.infrastructure.persistence.mapper.ProcessTaskSlaMapper;
import com.workflow.process.sla.runtime.infrastructure.persistence.record.ProcessTaskSla;
import com.workflow.process.sla.runtime.infrastructure.persistence.record.ProcessTaskSlaEvent;
import com.workflow.process.task.api.request.TaskAddSignRequest;
import com.workflow.process.task.application.ProcessTaskService;
import com.workflow.process.task.application.TaskAddSignService;
import com.workflow.process.task.application.operation.NodeOperationCapabilityService;
import com.workflow.process.task.application.operation.NodeOperationPolicy;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SLA 自动动作与节点三开关的协作测试。
 */
class TaskSlaEventProcessorTest {

    @Test
    void combinesSelectedUsersWithProviderResultsAndPassesSlaContext() throws Exception {
        var eventMapper = mock(ProcessTaskSlaEventMapper.class);
        var slaMapper = mock(ProcessTaskSlaMapper.class);
        var flowable = mock(org.flowable.engine.TaskService.class);
        var resolver = mock(PersonResolverRuntimeService.class);
        var users = mock(SysUserMapper.class);
        var cc = mock(ProcessCcService.class);
        var notifications = mock(ProcessCcNotificationPublisher.class);
        var json = new ObjectMapper();
        var event = new ProcessTaskSlaEvent();
        event.setId("event-1");
        event.setTaskId("task-1");
        event.setLeaseToken(7L);
        event.setActionType("ADD_CC");
        event.setMetricType("COMPLETION");
        event.setIdempotencyKey("sla-key");
        event.setActionConfigSnapshot(json.writeValueAsString(Map.of("recipientConfigJson",
                json.writeValueAsString(Map.of("includeAssignee", true, "personResolver",
                        Map.of("resolverCode", "on-call", "extraParams", Map.of("team", "east")))))));
        var sla = new ProcessTaskSla();
        sla.setTaskId("task-1");
        sla.setNodeId("review");
        sla.setCurrentAssigneeId("user-1");
        sla.setOverallStatus("RUNNING");
        sla.setCompletionStatus("BREACHED");
        when(eventMapper.selectClaimed("event-1", "worker")).thenReturn(event);
        when(slaMapper.findByTaskId("task-1")).thenReturn(sla);
        when(flowable.getVariables("task-1")).thenReturn(Map.of("startUserId", "user-3", "region", "east"));
        when(resolver.resolveUsernames(eq("on-call"), any())).thenReturn(List.of("alice", "bob"));
        when(users.selectByUsername("alice")).thenReturn(user("user-1"));
        when(users.selectByUsername("bob")).thenReturn(user("user-2"));
        when(cc.createCcRecord(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var processor = new TaskSlaEventProcessor(eventMapper, slaMapper, mock(TaskSlaRuntimeService.class),
                flowable, mock(ProcessTaskService.class), mock(TaskAddSignService.class),
                mock(NodeOperationCapabilityService.class), cc, notifications, mock(ProcessCcRecordMapper.class),
                users, mock(SysOrganizationMapper.class), mock(SysUserLookupPort.class), resolver,
                mock(TaskSlaCustomActionService.class), json);

        processor.process("event-1", "worker", 7L);

        verify(resolver).requireConfigured("on-call", PersonResolveUsage.SLA_RECIPIENT);
        var request = ArgumentCaptor.forClass(PersonResolveRequest.class);
        verify(resolver).resolveUsernames(eq("on-call"), request.capture());
        assertEquals("sla-key", request.getValue().idempotencyKey());
        assertEquals("review", request.getValue().nodeId());
        assertEquals("user-3", request.getValue().initiatorId());
        assertEquals("east", request.getValue().extraParams().get("team"));
        var records = ArgumentCaptor.forClass(ProcessCcRecord.class);
        verify(notifications, org.mockito.Mockito.times(2)).enqueue(records.capture(), eq(List.of("IN_APP")));
        assertEquals(List.of("user-1", "user-2"), records.getAllValues().stream().map(ProcessCcRecord::getCcUserId).toList());
    }

    private SysUser user(String id) {
        var user = new SysUser();
        user.setId(id);
        user.setStatus(SysUser.Status.ENABLED.getValue());
        return user;
    }

    @Test
    void automaticTransferStopsBeforeChangingAssigneeWhenSwitchDenies()
            throws Exception {
        ProcessTaskSlaEventMapper eventMapper =
                mock(ProcessTaskSlaEventMapper.class);
        ProcessTaskSlaMapper slaMapper =
                mock(ProcessTaskSlaMapper.class);
        org.flowable.engine.TaskService flowableTaskService =
                mock(org.flowable.engine.TaskService.class);
        ProcessTaskService processTaskService =
                mock(ProcessTaskService.class);
        NodeOperationCapabilityService capabilityService =
                mock(NodeOperationCapabilityService.class);
        ObjectMapper objectMapper = new ObjectMapper();

        ProcessTaskSlaEvent event = new ProcessTaskSlaEvent();
        event.setId("event-1");
        event.setTaskId("task-1");
        event.setLeaseToken(7L);
        event.setActionType("TRANSFER");
        event.setMetricType("COMPLETION");
        event.setAttempts(0);
        event.setMaxRetries(5);
        String target = objectMapper.writeValueAsString(
                Map.of("userId", "user-2"));
        event.setActionConfigSnapshot(objectMapper.writeValueAsString(
                Map.of("targetConfigJson", target)));
        when(eventMapper.selectClaimed("event-1", "worker-1"))
                .thenReturn(event);

        ProcessTaskSla sla = new ProcessTaskSla();
        sla.setOverallStatus("ACTIVE");
        sla.setCompletionStatus("PENDING");
        when(slaMapper.findByTaskId("task-1")).thenReturn(sla);

        Task task = mock(Task.class);
        when(task.getId()).thenReturn("task-1");
        TaskQuery taskQuery = mock(TaskQuery.class);
        when(flowableTaskService.createTaskQuery()).thenReturn(taskQuery);
        when(taskQuery.taskId("task-1")).thenReturn(taskQuery);
        when(taskQuery.active()).thenReturn(taskQuery);
        when(taskQuery.singleResult()).thenReturn(task);
        doThrow(new ForbiddenException("当前节点不允许转办"))
                .when(capabilityService)
                .requireConfiguredAllowed(
                        "task-1",
                        NodeOperationPolicy.Operation.TRANSFER);

        TaskSlaEventProcessor processor = new TaskSlaEventProcessor(
                eventMapper,
                slaMapper,
                mock(TaskSlaRuntimeService.class),
                flowableTaskService,
                processTaskService,
                mock(TaskAddSignService.class),
                capabilityService,
                mock(ProcessCcService.class),
                mock(ProcessCcNotificationPublisher.class),
                mock(ProcessCcRecordMapper.class),
                mock(SysUserMapper.class),
                mock(SysOrganizationMapper.class),
                mock(SysUserLookupPort.class),
                mock(PersonResolverRuntimeService.class),
                mock(TaskSlaCustomActionService.class),
                objectMapper);

        processor.process("event-1", "worker-1", 7L);

        verify(flowableTaskService, never())
                .setAssignee(anyString(), anyString());
        verify(processTaskService, never())
                .transferTask(anyString(), anyString(), anyString());
        verify(eventMapper, never()).markSuccess(
                anyString(), anyString(), anyLong(), anyString());
        verify(eventMapper).markFailure(
                eq("event-1"),
                eq("worker-1"),
                eq(7L),
                eq("DEAD"),
                anyLong(),
                contains("当前节点不允许转办"));
    }

    @ParameterizedTest
    @CsvSource({"TRANSFER, 0", "TRANSFER, 1", "TRANSFER, 2", "ADD_SIGN, 0", "ADD_SIGN, 2"})
    void resolvesDynamicTargetsForEachActionAndRejectsInvalidCardinality(String action, int count)
            throws Exception {
        var eventMapper = mock(ProcessTaskSlaEventMapper.class);
        var slaMapper = mock(ProcessTaskSlaMapper.class);
        var flowable = mock(org.flowable.engine.TaskService.class);
        var resolver = mock(PersonResolverRuntimeService.class);
        var users = mock(SysUserMapper.class);
        var identity = mock(SysUserLookupPort.class);
        var transfers = mock(ProcessTaskService.class);
        var addSigns = mock(TaskAddSignService.class);
        var json = new ObjectMapper();
        boolean transfer = "TRANSFER".equals(action);
        PersonResolveUsage usage = transfer ? PersonResolveUsage.SLA_TRANSFER : PersonResolveUsage.SLA_ADD_SIGN;
        var event = new ProcessTaskSlaEvent();
        event.setId("event-1");
        event.setTaskId("task-1");
        event.setLeaseToken(7L);
        event.setActionType(action);
        event.setMetricType("COMPLETION");
        event.setIdempotencyKey("sla-key");
        event.setActionConfigSnapshot(json.writeValueAsString(Map.of("targetConfigJson", json.writeValueAsString(
                Map.of("type", "AFTER", "personResolver",
                        Map.of("resolverCode", "on-call", "extraParams", Map.of("team", "east")))))));
        var sla = new ProcessTaskSla();
        sla.setTaskId("task-1");
        sla.setNodeId("review");
        sla.setCurrentAssigneeId("user-1");
        sla.setOverallStatus("RUNNING");
        sla.setCompletionStatus("BREACHED");
        when(eventMapper.selectClaimed("event-1", "worker")).thenReturn(event);
        when(slaMapper.findByTaskId("task-1")).thenReturn(sla);
        var query = mock(TaskQuery.class, RETURNS_SELF);
        var task = mock(Task.class);
        when(task.getId()).thenReturn("task-1");
        when(task.getAssignee()).thenReturn("user-1");
        when(flowable.createTaskQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(task);
        when(flowable.getVariables("task-1")).thenReturn(Map.of("startUserId", "user-3"));
        when(resolver.resolveUsernames(eq("on-call"), any())).thenReturn(
                List.of("alice", "bob").subList(0, count));
        when(users.selectByUsername("alice")).thenReturn(user("user-2"));
        when(users.selectByUsername("bob")).thenReturn(user("user-4"));
        when(identity.getDisplayName("user-2")).thenReturn("Alice");
        when(addSigns.addSign(eq("task-1"), any())).thenReturn(Map.of("status", "ADDED"));
        var processor = new TaskSlaEventProcessor(eventMapper, slaMapper, mock(TaskSlaRuntimeService.class),
                flowable, transfers, addSigns, mock(NodeOperationCapabilityService.class),
                mock(ProcessCcService.class), mock(ProcessCcNotificationPublisher.class), mock(ProcessCcRecordMapper.class),
                users, mock(SysOrganizationMapper.class), identity, resolver, mock(TaskSlaCustomActionService.class), json);

        processor.process("event-1", "worker", 7L);

        verify(resolver).requireConfigured("on-call", usage);
        var request = ArgumentCaptor.forClass(PersonResolveRequest.class);
        verify(resolver).resolveUsernames(eq("on-call"), request.capture());
        assertEquals(usage, request.getValue().usage());
        assertEquals("sla-key", request.getValue().idempotencyKey());
        assertEquals("review", request.getValue().nodeId());
        assertEquals("east", request.getValue().extraParams().get("team"));
        if (count == 0 || (transfer && count != 1)) {
            verify(eventMapper).markFailure(eq("event-1"), eq("worker"), eq(7L), eq("FAILED"), anyLong(),
                    contains("可用用户"));
            verify(flowable, never()).setAssignee(anyString(), anyString());
            verify(addSigns, never()).addSign(anyString(), any());
            return;
        }
        if (transfer) {
            verify(flowable).setAssignee("task-1", "user-2");
        } else {
            var sign = ArgumentCaptor.forClass(TaskAddSignRequest.class);
            verify(addSigns).addSign(eq("task-1"), sign.capture());
            assertEquals(List.of("user-2", "user-4"), sign.getValue().getUserIds());
            assertEquals("AFTER", sign.getValue().getType());
        }
        verify(eventMapper).markSuccess(eq("event-1"), eq("worker"), eq(7L), anyString());
    }
}
