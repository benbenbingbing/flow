package com.workflow.process.task.infrastructure.flowable;

import com.workflow.process.task.application.TaskAddSignService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.flowable.common.engine.api.delegate.event.FlowableEngineEventType;
import org.flowable.common.engine.api.delegate.event.FlowableEntityEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEventListener;
import org.flowable.task.service.impl.persistence.entity.TaskEntity;
import org.springframework.stereotype.Component;

/**
 * 加签源任务删除清理监听器。
 *
 * <p>或签汇聚、会签提前达标/失败、干预跳转、终止撤回等路径会由引擎直接删除任务，
 * 不经过加签服务的提交拦截。源任务一旦删除，其上的进行中加签永远无法收口，
 * 子任务办理人也会面对一个打不开的待办。这里在引擎删除任务的同一事务内关闭编排，
 * 与正常收口路径通过记录状态天然幂等（正常路径先置终态再删任务）。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AddSignSourceTaskCleanupListener implements FlowableEventListener {

    private final TaskAddSignService addSignService;

    /**
     * 任务实体删除事件处理：关闭以该任务为源的进行中加签。
     * 普通审批完成也会发出本事件，但正常路径已先关闭加签记录，此处不产生额外写入。
     *
     * @param event Flowable 引擎事件
     */
    @Override
    public void onEvent(FlowableEvent event) {
        if (event == null
                || event.getType() != FlowableEngineEventType.ENTITY_DELETED
                || !(event instanceof FlowableEntityEvent entityEvent)
                || !(entityEvent.getEntity() instanceof TaskEntity task)) {
            return;
        }
        if (addSignService.closeOrphanedByDeletedSourceTask(task.getId(), "源任务已被引擎删除")) {
            log.info("源任务删除，已自动关闭进行中加签: taskId={}", task.getId());
        }
    }

    /** 加签收口失败必须与引擎删除一起回滚，不能留下半关闭的编排。 */
    @Override
    public boolean isFailOnException() {
        return true;
    }

    @Override
    public boolean isFireOnTransactionLifecycleEvent() {
        return false;
    }

    @Override
    public String getOnTransaction() {
        return null;
    }
}
