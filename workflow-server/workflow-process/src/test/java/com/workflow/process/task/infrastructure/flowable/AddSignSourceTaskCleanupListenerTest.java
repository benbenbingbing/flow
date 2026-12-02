package com.workflow.process.task.infrastructure.flowable;

import com.workflow.process.task.application.TaskAddSignService;
import org.flowable.common.engine.api.delegate.event.FlowableEngineEventType;
import org.flowable.common.engine.api.delegate.event.FlowableEntityEvent;
import org.flowable.task.service.impl.persistence.entity.TaskEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 加签源任务删除清理监听器：只对任务实体的删除事件触发孤儿加签收口。 */
@ExtendWith(MockitoExtension.class)
class AddSignSourceTaskCleanupListenerTest {

    @Mock
    TaskAddSignService addSignService;

    @Test
    void taskDeletionClosesOrphanedAddSign() {
        AddSignSourceTaskCleanupListener listener = new AddSignSourceTaskCleanupListener(addSignService);
        TaskEntity task = mock(TaskEntity.class);
        lenient().when(task.getId()).thenReturn("source-task");
        when(addSignService.closeOrphanedByDeletedSourceTask(eq("source-task"), anyString())).thenReturn(true);

        listener.onEvent(entityEvent(FlowableEngineEventType.ENTITY_DELETED, task));

        verify(addSignService).closeOrphanedByDeletedSourceTask(eq("source-task"), anyString());
        assertTrue(listener.isFailOnException());
    }

    @Test
    void nonDeletionEventsAndNonTaskEntitiesAreIgnored() {
        AddSignSourceTaskCleanupListener listener = new AddSignSourceTaskCleanupListener(addSignService);
        TaskEntity task = mock(TaskEntity.class);

        listener.onEvent(entityEvent(FlowableEngineEventType.TASK_COMPLETED, task));
        listener.onEvent(entityEvent(FlowableEngineEventType.ENTITY_DELETED, new Object()));
        listener.onEvent(null);

        verifyNoInteractions(addSignService);
        assertFalse(listener.isFireOnTransactionLifecycleEvent());
    }

    private FlowableEntityEvent entityEvent(FlowableEngineEventType type, Object entity) {
        FlowableEntityEvent event = mock(FlowableEntityEvent.class);
        lenient().when(event.getType()).thenReturn(type);
        lenient().when(event.getEntity()).thenReturn(entity);
        return event;
    }
}
