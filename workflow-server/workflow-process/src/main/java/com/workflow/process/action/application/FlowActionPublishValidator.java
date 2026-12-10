package com.workflow.process.action.application;

import com.workflow.process.action.infrastructure.persistence.record.FlowAction;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 流程动作发布校验器。
 *
 * <p>发布流程前校验所有启用的 process_action 配置是否合法。</p>
 *
 * <p>只做逐条动作的独立校验，不比较不同分支之间的写入竞争：分叉是否真的并发取决于
 * 连线条件，条件里允许嵌业务接口调用，静态分析无法证明互斥，强行拦截会让正常的
 * 互斥配置永远发不出去。分支写入竞争改由流程配置与测试环节自行确认。</p>
 */
@Component
@RequiredArgsConstructor
public class FlowActionPublishValidator {

    private final FlowActionService flowActionService;
    private final FlowActionConfigurationValidator configurationValidator;

    /**
     * 校验指定流程配置下的草稿动作。
     *
     * @param processConfigId 流程配置 ID
     */
    public void validate(String processConfigId) {
        List<FlowAction> actions = flowActionService.findDraftActions(processConfigId);
        if (actions == null || actions.isEmpty()) {
            return;
        }
        FlowActionDependencies.validate(actions);
        for (FlowAction action : actions) {
            if (!Boolean.TRUE.equals(action.getEnabled())) {
                continue;
            }
            configurationValidator.validate(action);
        }
    }
}
