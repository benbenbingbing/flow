package com.workflow.config.flowable;

import com.workflow.process.engine.infrastructure.flowable.EntityStatusUpdateListener;
import com.workflow.process.assignment.infrastructure.flowable.MultiInstanceCollectionListener;
import com.workflow.process.engine.infrastructure.flowable.ProcessEndListener;
import com.workflow.process.engine.infrastructure.flowable.ProcessGatewayStartListener;
import com.workflow.process.cc.infrastructure.flowable.ProcessCcEventListener;
import com.workflow.process.assignment.infrastructure.flowable.PersonResolverTaskAssignmentListener;
import com.workflow.process.action.infrastructure.flowable.FlowActionEngineEventListener;
import com.workflow.process.task.application.WorkflowAutoSkipService;
import com.workflow.process.task.infrastructure.flowable.HistoryReturnUserTaskInterceptor;
import com.workflow.process.sla.runtime.application.TaskSlaProcessStateListener;
import lombok.RequiredArgsConstructor;
import org.flowable.common.engine.api.delegate.event.FlowableEngineEventType;
import org.flowable.engine.RuntimeService;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PostConstruct;

/**
 * Flowable 事件监听器配置
 */
@Configuration
@RequiredArgsConstructor
public class FlowableEventListenerConfig {

    private final RuntimeService runtimeService;
    private final ProcessGatewayStartListener processGatewayStartListener;
    private final com.workflow.process.engine.infrastructure.flowable.CalledProcessEntityListener calledProcessEntityListener;
    /** 提交前归并任务与候选变更，保证最终办理身份与本地列表投影同事务。 */
    private final com.workflow.process.task.infrastructure.flowable.TaskInboxProjectionListener taskInboxProjectionListener;
    /** 实体状态更新监听器：监听任务完成事件以同步实体流程状态 */
    private final EntityStatusUpdateListener entityStatusUpdateListener;
    private final com.workflow.process.engine.infrastructure.flowable.EntityTransitionStatusListener entityTransitionStatusListener;
    /** 流程结束监听器：监听流程结束事件以执行收尾逻辑 */
    private final ProcessEndListener processEndListener;
    /** 多实例集合监听器：为会签/多实例任务自动准备集合变量 */
    private final MultiInstanceCollectionListener multiInstanceCollectionListener;
    /** 原生跳过开关监听器：为启动前未注入开关的存量实例补齐可信上下文 */
    private final WorkflowAutoSkipService workflowAutoSkipService;
    /** 统一流程动作事件监听器：流程/节点/任务/连线事件的统一分发入口 */
    private final FlowActionEngineEventListener flowActionEngineEventListener;
    /** 动态办理人解析：任务创建时按受控人员接口分配任务 */
    private final PersonResolverTaskAssignmentListener
            personResolverTaskAssignmentListener;
    /** 自动知会监听器：解析 ccConfig 并写入知会收件箱与 Outbox */
    private final ProcessCcEventListener processCcEventListener;
    /** 流程挂起/激活时同步暂停或恢复任务SLA */
    private final TaskSlaProcessStateListener
            taskSlaProcessStateListener;
    /** 加签源任务删除清理：引擎直接删除任务时同事务关闭孤儿加签编排 */
    private final com.workflow.process.task.infrastructure.flowable.AddSignSourceTaskCleanupListener
            addSignSourceTaskCleanupListener;

    /** 在引擎初始化时注册回退创建拦截器，供目标节点评估跳过表达式前调用。 */
    @Bean
    static ProcessEngineConfigurationConfigurer historyReturnUserTaskConfigurer() {
        return configuration -> configuration.setCreateUserTaskInterceptor(new HistoryReturnUserTaskInterceptor());
    }

    /**
     * 注册 Flowable 运行时事件监听器。
     *
     * <p>统一向 {@link RuntimeService} 注册各业务监听器，监听器内部按事件类型自行过滤，
     * 确保流程运行过程中的状态同步、原生跳过、动作分发、知会等扩展逻辑均能被触发。
     */
    @PostConstruct
    public void init() {
        // 先校验实际部署版本，避免旧定义在初始化实体、知会或流程动作后才被拒绝。
        runtimeService.addEventListener(processGatewayStartListener, FlowableEngineEventType.PROCESS_STARTED);
        // 必须早于启动事实登记和知会监听器，保证它们能够读取子流程自身的实体上下文。
        runtimeService.addEventListener(calledProcessEntityListener);
        runtimeService.addEventListener(taskInboxProjectionListener);
        // 注册任务完成事件监听器（不指定事件类型，监听所有事件，在监听器中过滤）
        runtimeService.addEventListener(entityStatusUpdateListener);
        runtimeService.addEventListener(entityTransitionStatusListener);

        // 注册流程结束事件监听器（监听所有事件，在监听器中过滤）
        runtimeService.addEventListener(processEndListener);

        // 注册多实例集合变量自动准备监听器
        runtimeService.addEventListener(multiInstanceCollectionListener);

        // ACTIVITY_STARTED 发生在 UserTask behavior 之前；监听器只补齐引擎开关，
        // 是否跳过以及如何记录历史仍完全由 Flowable 原生 skipExpression 决定。
        runtimeService.addEventListener(workflowAutoSkipService);

        // 统一流程动作事件监听器：流程、节点、任务、连线均从这里分发。
        runtimeService.addEventListener(flowActionEngineEventListener);

        // 先完成动态办理人分配，再触发任务创建时的知会规则。
        runtimeService.addEventListener(
                personResolverTaskAssignmentListener);

        // 自动知会：流程/任务时机统一解析 ccConfig 并写入知会收件箱与Outbox。
        runtimeService.addEventListener(processCcEventListener);

        runtimeService.addEventListener(
                taskSlaProcessStateListener);

        // 引擎删除任务（或签汇聚、干预跳转、终止等）时同事务关闭其上的进行中加签。
        runtimeService.addEventListener(addSignSourceTaskCleanupListener);
    }
}
