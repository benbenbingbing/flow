package com.workflow.process.sla.runtime.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.workflow.contracts.process.action.context.FlowActionContext;
import com.workflow.contracts.process.action.spi.FlowActionProvider;
import com.workflow.core.error.ForbiddenException;
import com.workflow.entity.ui.application.validation.UiExtensionDefinitionValidator;
import com.workflow.port.process.ProcessActionDefinitionPort;
import com.workflow.port.process.model.action.FlowActionDefinitionDescriptor;
import com.workflow.process.action.application.FlowActionExecutionService;
import com.workflow.process.action.application.FlowActionExecutor;
import com.workflow.process.action.infrastructure.flowable.FlowActionRuntimeAdapter;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessVersionHistoryMapper;
import com.workflow.process.sla.runtime.infrastructure.persistence.mapper.ProcessTaskSlaEventMapper;
import com.workflow.process.sla.runtime.infrastructure.persistence.record.ProcessTaskSla;
import com.workflow.process.sla.runtime.infrastructure.persistence.record.ProcessTaskSlaEvent;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationContext;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TaskSlaCustomActionServiceTest {

    private final ObjectMapper json = new ObjectMapper();
    private final ProcessActionDefinitionPort definitions = mock(ProcessActionDefinitionPort.class);
    private final ApplicationContext beans = mock(ApplicationContext.class);
    private final FlowActionProvider handler = mock(FlowActionProvider.class);
    private final ProcessTaskSlaEventMapper events = mock(ProcessTaskSlaEventMapper.class);
    private final TaskService tasks = mock(TaskService.class);
    private final TaskSlaCustomActionService service = new TaskSlaCustomActionService(
            definitions, beans, new UiExtensionDefinitionValidator(null),
            new FlowActionExecutor(beans, mock(FlowActionRuntimeAdapter.class),
                    mock(FlowActionExecutionService.class), json),
            events, tasks, mock(RepositoryService.class), mock(ProcessVersionHistoryMapper.class), json);

    @BeforeEach
    void configureHandler() {
        when(definitions.requireSelectable("process-config", null, "handler"))
                .thenReturn(new FlowActionDefinitionDescriptor("def-local", "handler", "更新状态"));
        when(beans.getBean("handler", FlowActionProvider.class)).thenReturn(handler);
        when(beans.getBean("handler")).thenReturn(handler);
        when(handler.supportedTriggerTimings()).thenReturn(Set.of(FlowActionProvider.TASK_SLA_TIMING));
        when(handler.supportedExecutionModes()).thenReturn(Set.of("AFTER_COMMIT"));
        when(handler.extraParamSchema()).thenReturn(Map.of("type", "object", "required", List.of("status"),
                "properties", Map.of("status", Map.of("type", "string"),
                        "audit", Map.of("type", "boolean", "default", true))));
    }

    @Test
    void validatesVisibleHandlerAndFreezesOnlyDeclaredParameters() throws Exception {
        var target = (ObjectNode) json.readTree("""
                {"handlerCode":"handler","handlerName":"ignored","extraParams":{"status":"ESCALATED"}}
                """);
        var published = json.readTree(service.compile("process-config", target));
        assertEquals("handler", published.path("handlerName").asText());
        assertEquals(json.readTree("""
                {"status":"ESCALATED","audit":true}
                """), published.path("extraParams"));

        ObjectNode params = target.withObject("/extraParams");
        params.put("unknown", true);
        assertThrows(IllegalArgumentException.class, () -> service.compile("process-config", target));
        params.remove("unknown");
        params.put("status", " ");
        assertThrows(IllegalArgumentException.class, () -> service.compile("process-config", target));
        params.put("status", 10);
        assertThrows(IllegalArgumentException.class, () -> service.compile("process-config", target));
        params.put("status", "ESCALATED");
        when(handler.supportedTriggerTimings()).thenReturn(Set.of());
        assertThrows(IllegalArgumentException.class, () -> service.compile("process-config", target));
    }

    @Test
    void executesOnlyTheBoundHandlerWithFrozenParametersAndTaskContext() throws Exception {
        var task = mock(Task.class);
        when(task.getAssignee()).thenReturn("assignee");
        when(tasks.getVariables("task-1")).thenReturn(Map.of("state", "variable value"));
        var query = mock(TaskQuery.class, RETURNS_SELF);
        when(tasks.createTaskQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(task);
        when(events.markSuccess(eq("event-1"), eq("worker"), eq(2L), any())).thenReturn(1);
        var event = event();
        var sla = sla();

        service.execute(event, sla, "worker", 2);

        var context = ArgumentCaptor.forClass(FlowActionContext.class);
        verify(handler).execute(context.capture());
        var ctx = context.getValue();
        assertEquals("task-1", ctx.getTaskId());
        assertEquals("review", ctx.getElementId());
        assertEquals("instance-1", ctx.getProcessInstanceId());
        assertEquals("order-1", ctx.getEntityDataId());
        assertEquals("assignee", ctx.getTaskAssignee());
        assertEquals("same-event-key", ctx.getIdempotencyKey());
        assertEquals(Map.of("status", "${state}", "audit", true), ctx.getExtraParams());
        assertEquals("AFTER_DUE", ctx.getTaskSla().triggerType());
        assertEquals("COMPLETION", ctx.getTaskSla().metricType());
        assertEquals(Instant.parse("2026-01-15T10:00:00Z"), ctx.getTaskSla().dueAt());
        assertEquals(Instant.parse("2026-01-15T10:30:00Z"), ctx.getTaskSla().triggerAt());
        assertEquals(2, ctx.getTaskSla().executionNo());
        assertEquals(3, ctx.getTaskSla().maxExecutions());

        assertFalse(service.canRetry(event));
        when(handler.retryable()).thenReturn(true);
        assertTrue(service.canRetry(event));
        when(events.markSuccess(eq("event-1"), eq("worker"), eq(2L), any())).thenReturn(0);
        assertThrows(ForbiddenException.class, () -> service.execute(event, sla, "worker", 2));
    }

    @Test
    void skipsAClosedEngineTaskBeforeInvokingTheHandler() throws Exception {
        var query = mock(TaskQuery.class, RETURNS_SELF);
        when(tasks.createTaskQuery()).thenReturn(query);
        when(events.markSuccess(eq("event-1"), eq("worker"), eq(2L), any())).thenReturn(1);

        service.execute(event(), sla(), "worker", 2);

        verify(handler, never()).execute(any());
        var result = ArgumentCaptor.forClass(String.class);
        verify(events).markSuccess(eq("event-1"), eq("worker"), eq(2L), result.capture());
        assertEquals("TASK_NOT_ACTIVE", json.readTree(result.getValue()).path("reason").asText());
    }

    private ProcessTaskSlaEvent event() throws Exception {
        var event = new ProcessTaskSlaEvent();
        event.setId("event-1");
        event.setTaskId("task-1");
        event.setMetricType("COMPLETION");
        event.setTriggerAt(LocalDateTime.parse("2026-01-15T10:30:00"));
        event.setExecutionNo(2);
        event.setMaxExecutions(3);
        event.setIdempotencyKey("same-event-key");
        var target = (ObjectNode) json.readTree("""
                {"handlerCode":"handler","extraParams":{"status":"${state}"}}
                """);
        event.setActionConfigSnapshot(json.writeValueAsString(Map.of("stepName", "更新状态",
                "triggerType", "AFTER_DUE", "targetConfigJson", service.compile("process-config", target))));
        return event;
    }

    private ProcessTaskSla sla() {
        var sla = new ProcessTaskSla();
        sla.setNodeId("review");
        sla.setProcessDefinitionId("definition-1");
        sla.setProcessInstanceId("instance-1");
        sla.setEntityCode("work_order");
        sla.setEntityDataId("order-1");
        sla.setCompletionDueAt(LocalDateTime.parse("2026-01-15T10:00:00"));
        return sla;
    }
}
