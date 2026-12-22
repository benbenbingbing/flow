package com.workflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.admin.security.context.UserContext;
import com.workflow.entity.data.application.EntityDataDynamicService;
import com.workflow.entity.form.application.EntityFormService;
import com.workflow.process.task.application.ProcessTaskService;
import com.workflow.process.task.application.TaskActionService;
import com.workflow.process.task.application.TaskListQueryService;
import com.workflow.process.task.application.TaskServiceImpl;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.runtime.ProcessInstanceQuery;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.flowable.task.api.history.HistoricTaskInstanceQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 任务统计必须复用统一待办范围（ProcessTaskService 授权范围），
 * 不得绕过授权直接查询 Flowable 任务表。旧版待办列表接口已下线，仅保留统计范围锁定。
 */
class TaskServiceStatisticsScopeTest {

    private TaskService flowable;
    private HistoryService history;
    private RuntimeService runtime;
    private ProcessTaskService processTasks;
    private TaskServiceImpl service;

    @BeforeEach
    void setUp() {
        UserContext.setCurrentUser("user-1", "alice");
        flowable = mock(TaskService.class, RETURNS_DEEP_STUBS);
        history = mock(HistoryService.class, RETURNS_DEEP_STUBS);
        runtime = mock(RuntimeService.class, RETURNS_DEEP_STUBS);
        processTasks = mock(ProcessTaskService.class);
        var repository = mock(RepositoryService.class, RETURNS_DEEP_STUBS);
        var records = mock(EntityDataDynamicService.class);
        var users = mock(SysUserService.class);
        var lists = new TaskListQueryService(history, runtime, repository, processTasks, records, users,
                mock(com.workflow.entity.definition.application.EntityStatusService.class),
                mock(com.workflow.process.task.application.TaskInboxQueryService.class));
        service = new TaskServiceImpl(flowable, history, runtime, processTasks,
                mock(EntityFormService.class), records, new ObjectMapper(), mock(TaskActionService.class), lists);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void statisticsUsesTheSameCandidateScopeAsTodoList() {
        when(processTasks.countTodo("alice")).thenReturn(7L);
        HistoricTaskInstanceQuery historyQuery = mock(HistoricTaskInstanceQuery.class, org.mockito.Mockito.RETURNS_SELF);
        ProcessInstanceQuery processQuery = mock(ProcessInstanceQuery.class, org.mockito.Mockito.RETURNS_SELF);
        when(history.createHistoricTaskInstanceQuery()).thenReturn(historyQuery);
        when(historyQuery.list()).thenReturn(List.of());
        when(runtime.createProcessInstanceQuery()).thenReturn(processQuery);

        assertEquals(7L, service.getStatistics().getTodoCount());

        verify(processTasks).countTodo("alice");
        verifyNoInteractions(flowable);
    }

    /** 被多实例节点自动关闭的 MI_END 任务不能计入已办数量与平均处理时长。 */
    @Test
    void statisticsExcludeAutoClosedMiEndTasks() {
        when(processTasks.countTodo("alice")).thenReturn(0L);
        HistoricTaskInstanceQuery historyQuery = mock(HistoricTaskInstanceQuery.class, org.mockito.Mockito.RETURNS_SELF);
        ProcessInstanceQuery processQuery = mock(ProcessInstanceQuery.class, org.mockito.Mockito.RETURNS_SELF);
        when(history.createHistoricTaskInstanceQuery()).thenReturn(historyQuery);
        when(runtime.createProcessInstanceQuery()).thenReturn(processQuery);

        HistoricTaskInstance done = mock(HistoricTaskInstance.class);
        when(done.getEndTime()).thenReturn(new Date());
        when(done.getDurationInMillis()).thenReturn(3_600_000L);
        HistoricTaskInstance autoClosed = mock(HistoricTaskInstance.class);
        when(autoClosed.getEndTime()).thenReturn(new Date());
        when(autoClosed.getDurationInMillis()).thenReturn(60_000L);
        when(autoClosed.getDeleteReason()).thenReturn("MI_END");
        HistoricTaskInstance old = mock(HistoricTaskInstance.class);
        when(old.getEndTime()).thenReturn(Date.from(LocalDateTime.now().minusMonths(2)
                .atZone(ZoneId.systemDefault()).toInstant()));
        when(old.getDurationInMillis()).thenReturn(7_200_000L);
        when(historyQuery.list()).thenReturn(List.of(done, autoClosed, old));

        var statistics = service.getStatistics();

        assertEquals(1L, statistics.getDoneCount());
        assertEquals(1.5, statistics.getAvgProcessTime());
    }

    /** 旧任务历史接口同样过滤 MI_END 并聚合成一条自动关闭汇总。 */
    @Test
    void processHistoryAggregatesMiEndTasks() {
        HistoricTaskInstanceQuery historyQuery = mock(HistoricTaskInstanceQuery.class, org.mockito.Mockito.RETURNS_SELF);
        when(history.createHistoricTaskInstanceQuery()).thenReturn(historyQuery);
        HistoricTaskInstance approved = mock(HistoricTaskInstance.class);
        when(approved.getId()).thenReturn("t1");
        when(approved.getName()).thenReturn("会签");
        when(approved.getProcessInstanceId()).thenReturn("proc-1");
        when(approved.getTaskDefinitionKey()).thenReturn("review");
        when(approved.getAssignee()).thenReturn("u1");
        when(approved.getEndTime()).thenReturn(new Date(3000));
        HistoricTaskInstance closed1 = mock(HistoricTaskInstance.class);
        when(closed1.getId()).thenReturn("t2");
        when(closed1.getName()).thenReturn("会签");
        when(closed1.getProcessInstanceId()).thenReturn("proc-1");
        when(closed1.getTaskDefinitionKey()).thenReturn("review");
        when(closed1.getEndTime()).thenReturn(new Date(3000));
        when(closed1.getDeleteReason()).thenReturn("MI_END");
        HistoricTaskInstance closed2 = mock(HistoricTaskInstance.class);
        when(closed2.getId()).thenReturn("t3");
        when(closed2.getName()).thenReturn("会签");
        when(closed2.getProcessInstanceId()).thenReturn("proc-1");
        when(closed2.getTaskDefinitionKey()).thenReturn("review");
        when(closed2.getEndTime()).thenReturn(new Date(3000));
        when(closed2.getDeleteReason()).thenReturn("MI_END");
        when(historyQuery.list()).thenReturn(List.of(approved, closed1, closed2));
        when(flowable.getTaskComments("t1")).thenReturn(List.of());
        when(processTasks.getTaskByTaskId("t1")).thenReturn(null);

        var history = service.getProcessHistory("proc-1");

        assertEquals(2, history.size());
        assertEquals("t1", history.get(0).getTaskId());
        assertEquals("auto_closed", history.get(1).getResult());
        assertEquals(Boolean.TRUE, history.get(1).getAutoClosed());
        assertEquals(2, history.get(1).getAutoClosedCount());
        assertEquals("其余 2 个并行任务自动取消（节点已完成）", history.get(1).getComment());
    }
}
