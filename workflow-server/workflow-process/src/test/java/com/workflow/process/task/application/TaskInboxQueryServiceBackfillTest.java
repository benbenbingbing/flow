package com.workflow.process.task.application;

import com.workflow.entity.definition.application.EntityStatusService;
import com.workflow.process.task.application.model.TaskInboxQuery;
import com.workflow.process.task.infrastructure.persistence.mapper.TaskInboxMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 请求内同步回填的失败退避：同一记录连续失败达到阈值后，退避窗口内不再随请求重试，
 * 窗口过期后恢复重试；退避不阻塞其他记录的回填。
 */
class TaskInboxQueryServiceBackfillTest {

    private final TaskInboxMapper mapper = mock(TaskInboxMapper.class);
    private final TaskInboxProjectionService projection = mock(TaskInboxProjectionService.class);
    private final TaskInboxQueryService service = new TaskInboxQueryService(
            mapper, mock(EntityStatusService.class), projection);

    private TaskInboxQuery query() {
        return new TaskInboxQuery("alice", "todo", 1, 10, null, null, null, null, null);
    }

    @Test
    void repeatedFailuresEnterBackoffAndSkipWithinWindow() {
        when(mapper.unreadyIds(any(), anyInt())).thenReturn(List.of(7L));
        org.mockito.Mockito.doThrow(new IllegalStateException("脏数据"))
                .when(projection).backfill(7L);

        // 连续失败达到阈值：前三次仍尝试，第四次进入退避不再调用回填。
        for (int attempt = 1; attempt <= 3; attempt++) {
            assertFalse(service.backfillPending(query()));
            verify(projection, times(attempt)).backfill(7L);
        }
        assertFalse(service.backfillPending(query()));
        verify(projection, times(3)).backfill(7L);
    }

    @Test
    void backoffExpiresAfterWindowAndSuccessfulBackfillClearsState() {
        when(mapper.unreadyIds(any(), anyInt())).thenReturn(List.of(9L));
        org.mockito.Mockito.doThrow(new IllegalStateException("脏数据"))
                .when(projection).backfill(9L);
        for (int attempt = 0; attempt < 3; attempt++) service.backfillPending(query());
        verify(projection, times(3)).backfill(9L);

        // 退避窗口内直接跳过；窗口过期后恢复尝试，且成功会清除失败状态。
        assertFalse(service.backfillPending(query()));
        verify(projection, times(3)).backfill(9L);
        shiftBackoffClock(11 * 60 * 1000L);
        org.mockito.Mockito.doNothing().when(projection).backfill(9L);
        assertTrue(service.backfillPending(query()));
        verify(projection, times(4)).backfill(9L);
        verify(mapper, times(5)).unreadyIds(any(), anyInt());
    }

    @Test
    void backoffForOneRecordDoesNotBlockOthers() {
        when(mapper.unreadyIds(any(), anyInt())).thenReturn(List.of(1L, 2L));
        org.mockito.Mockito.doThrow(new IllegalStateException("脏数据"))
                .when(projection).backfill(1L);
        for (int attempt = 0; attempt < 3; attempt++) service.backfillPending(query());
        verify(projection, times(3)).backfill(1L);
        verify(projection, times(3)).backfill(2L);

        assertTrue(service.backfillPending(query()));
        // 1L 退避跳过，2L 继续回填。
        verify(projection, times(3)).backfill(1L);
        verify(projection, times(4)).backfill(2L);
    }

    /** 将退避状态整体回拨，模拟退避窗口过期。 */
    @SuppressWarnings("unchecked")
    private void shiftBackoffClock(long deltaMillis) {
        var backoffs = (java.util.Map<Long, Object>) ReflectionTestUtils.getField(service, "backoffs");
        var shifted = new java.util.HashMap<Long, Object>();
        backoffs.forEach((id, state) -> {
            int failures = (int) ReflectionTestUtils.getField(state, "failures");
            long lastAttemptAt = (long) ReflectionTestUtils.getField(state, "lastAttemptAt");
            try {
                java.lang.reflect.Constructor<?> constructor =
                        stateClass().getDeclaredConstructor(int.class, long.class);
                constructor.setAccessible(true);
                shifted.put(id, constructor.newInstance(failures, lastAttemptAt - deltaMillis));
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("无法重建退避状态", exception);
            }
        });
        backoffs.clear();
        backoffs.putAll(shifted);
    }

    private Class<?> stateClass() {
        for (Class<?> nested : TaskInboxQueryService.class.getDeclaredClasses()) {
            if (nested.getSimpleName().equals("BackoffState")) return nested;
        }
        throw new IllegalStateException("BackoffState 未找到");
    }
}
