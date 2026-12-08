package com.workflow.process.action.domain;

import com.workflow.contracts.process.action.context.TaskSlaActionContext;
import lombok.Data;

import java.util.HashMap;
import java.util.Map;

/**
 * 流程动作触发事件。
 *
 * <p>由引擎事件监听器或自定义入口组装，描述一次流程动作触发的完整上下文，
 * 作为执行记录的载荷（payload）被序列化保存与还原。</p>
 */
@Data
public class FlowActionTriggerEvent {
    /** 业务操作编码；审批统一为 SUBMIT，由 taskKind/taskId 区分实际任务，不能据此推断引擎已流转。 */
    private String businessOperation;
    /** ENGINE / LOCAL_ADD_SIGN；本地子任务没有 Flowable Task。 */
    private String taskKind;
    /** 本地加签所属源任务 ID；普通任务为空。 */
    private String sourceTaskId;
    /** 本次提交的独立表单快照，供处理器读取操作输入，不授予额外字段写权限。 */
    private Map<String, Object> submittedFormData = Map.of();
    /** 转办目标、加签人员/类型、意见等操作输入，随异步执行持久化。 */
    private Map<String, Object> operationParameters = Map.of();
    /** 节点 SLA 调度时填写，供执行器使用已发布的规则参数和计时信息。 */
    private TaskSlaActionContext taskSla;
    /** 跨模块业务操作 ID；异步执行时从持久化 payload 恢复 */
    private String operationId;
    /** 请求/消息链路 Trace ID，不与 operationId 混用 */
    private String traceId;
    /** 父业务操作 ID（存在显式子操作时使用） */
    private String parentOperationId;
    /** 所属流程发布版本 ID */
    private String versionId;
    /** Flowable 流程定义 ID */
    private String processDefinitionId;
    /** 流程实例 ID */
    private String processInstanceId;
    /** Flowable 执行实例 ID */
    private String executionId;
    /** 触发任务 ID；节点离开时保留实际完成的引擎任务身份，原生跳过及非任务节点为空。 */
    private String taskId;
    /** 任务名称 */
    private String taskName;
    /** 任务办理人 */
    private String taskAssignee;
    /** 作用域类型：PROCESS、NODE、SEQUENCE_FLOW */
    private String scopeType;
    /** 绑定的 BPMN 元素 ID；流程级为空 */
    private String elementId;
    /** BPMN 元素名称 */
    private String elementName;
    /** BPMN 元素类型，如 userTask、sequenceFlow */
    private String elementType;
    /** 触发时机编码，对应 {@link FlowActionTriggerTiming} */
    private String triggerTiming;
    /** 顺序流来源节点 ID */
    private String sourceNodeId;
    /** 顺序流来源节点名称 */
    private String sourceNodeName;
    /** 顺序流目标节点 ID */
    private String targetNodeId;
    /** 顺序流目标节点名称 */
    private String targetNodeName;
    /** 实体编码 */
    private String entityCode;
    /** 实体数据 ID */
    private String entityDataId;
    /** 操作人 ID */
    private String operatorId;
    /** 操作人用户名，用于异步动作恢复审计上下文 */
    private String operatorName;
    /** 审批动作，如同意/拒绝 */
    private String approvalAction;
    /** 流程结束原因（撤回、终止等） */
    private String endReason;
    /** 触发时的流程变量快照 */
    private Map<String, Object> variables = new HashMap<>();
}
