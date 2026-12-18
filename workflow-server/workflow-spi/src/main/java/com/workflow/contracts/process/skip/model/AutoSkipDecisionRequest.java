package com.workflow.contracts.process.skip.model;

import com.workflow.port.process.model.ProcessValues;

import java.util.Map;

/**
 * 用户任务自动跳过接口的可信运行上下文。
 *
 * @param processDefinitionId 已部署流程版本，供业务接口定位本次生效配置
 * @param processInstanceId 当前实例
 * @param executionId 当前执行路径，区分同一实例内的并行执行
 * @param nodeId 即将进入的用户任务节点 ID
 * @param nodeName 即将进入的用户任务节点名称
 * @param entityCode 绑定实体编码；未绑定实体时为空
 * @param entityDataId 绑定记录 ID；未绑定实体时为空
 * @param variables 节点到达时的变量快照，不包含平台内部保留变量；不能修改引擎变量
 * @param extraParams 节点上配置的接口参数，由实现自行解释和校验
 */
public record AutoSkipDecisionRequest(
        String processDefinitionId,
        String processInstanceId,
        String executionId,
        String nodeId,
        String nodeName,
        String entityCode,
        String entityDataId,
        Map<String, Object> variables,
        Map<String, Object> extraParams) {

    public AutoSkipDecisionRequest {
        variables = ProcessValues.snapshot(variables);
        extraParams = ProcessValues.snapshot(extraParams);
    }
}
