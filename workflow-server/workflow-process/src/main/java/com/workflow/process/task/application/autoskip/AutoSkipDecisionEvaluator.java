package com.workflow.process.task.application.autoskip;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.contracts.process.skip.model.AutoSkipDecisionRequest;
import com.workflow.contracts.process.skip.spi.AutoSkipDecisionProvider;
import com.workflow.process.instance.application.WorkflowReservedVariables;
import lombok.RequiredArgsConstructor;
import org.flowable.bpmn.model.BaseElement;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.bpmn.model.UserTask;
import org.flowable.engine.delegate.DelegateExecution;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 发布校验和引擎执行共用的自动跳过接口入口，不接受任意 Bean 名称或方法名。 */
@Component(AutoSkipDecisionConfig.EVALUATOR_BEAN)
@RequiredArgsConstructor
public class AutoSkipDecisionEvaluator {

    private final List<AutoSkipDecisionProvider> providers;
    private final ObjectMapper objectMapper;

    /** 按稳定业务编码找唯一实现；实现缺失或编码冲突时阻断发布和流转。 */
    public AutoSkipDecisionProvider requireProvider(AutoSkipDecisionConfig config) {
        List<AutoSkipDecisionProvider> matches = providers.stream()
                .filter(provider -> provider.getCode().trim().toLowerCase(Locale.ROOT)
                        .equals(config.providerCode().toLowerCase(Locale.ROOT)))
                .toList();
        if (matches.size() != 1) {
            throw new IllegalArgumentException("自动跳过接口不存在或编码重复: " + config.providerCode());
        }
        AutoSkipDecisionProvider provider = matches.get(0);
        provider.validate(config.extraParams());
        return provider;
    }

    /**
     * 由已部署节点的固定表达式调用；配置读取已部署模型，避免运行中使用草稿改动。
     * 异常直接传播给引擎，由外层事务统一回滚。
     *
     * @param execution 引擎当前执行上下文，不由客户端传入
     * @param nodeId 即将进入的用户任务节点 ID
     * @return 已注册业务接口返回的是否跳过结果
     */
    public boolean evaluate(DelegateExecution execution, String nodeId) {
        BpmnModel model = org.flowable.engine.impl.util.ProcessDefinitionUtil
                .getBpmnModel(execution.getProcessDefinitionId());
        FlowElement element = model.getMainProcess().getFlowElement(nodeId, true);
        if (!(element instanceof UserTask task)) {
            throw new IllegalArgumentException("自动跳过接口只能用于用户任务: " + nodeId);
        }
        AutoSkipDecisionConfig config = AutoSkipDecisionConfig.parse(
                singleConfigValue(task, nodeId), objectMapper);
        AutoSkipDecisionProvider provider = requireProvider(config);
        Map<String, Object> variables = new LinkedHashMap<>(execution.getVariables());
        // 平台安全快照不得泄露给业务扩展；实体和公开业务变量保留。
        WorkflowReservedVariables.removeInternalVariables(variables);
        return provider.shouldSkip(new AutoSkipDecisionRequest(
                execution.getProcessDefinitionId(),
                execution.getProcessInstanceId(),
                execution.getId(),
                task.getId(),
                task.getName(),
                text(variables.get("entityCode")),
                text(variables.get("entityDataId")),
                variables,
                config.extraParams()));
    }

    /** 读取节点上唯一的自动跳过接口扩展属性，兼容设计器的 properties 容器。 */
    private String singleConfigValue(BaseElement element, String nodeId) {
        List<String> values = new ArrayList<>();
        if (element.getExtensionElements() != null) {
            element.getExtensionElements().values().forEach(elements -> elements.forEach(container -> {
                if ("properties".equals(container.getName())
                        && container.getChildElements() != null) {
                    container.getChildElements().getOrDefault("property", List.of())
                            .forEach(property -> {
                                if (AutoSkipDecisionConfig.PROPERTY
                                        .equals(property.getAttributeValue(null, "name"))) {
                                    values.add(property.getAttributeValue(null, "value"));
                                }
                            });
                }
            }));
        }
        if (values.size() != 1 || values.get(0) == null || values.get(0).isBlank()) {
            throw new IllegalArgumentException("自动跳过接口配置缺失或重复: " + nodeId);
        }
        return values.get(0);
    }

    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
