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
import org.flowable.task.api.history.HistoricTaskInstanceQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
}
