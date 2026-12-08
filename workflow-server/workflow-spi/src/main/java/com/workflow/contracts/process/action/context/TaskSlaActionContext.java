package com.workflow.contracts.process.action.context;

import java.time.Instant;

/**
 * 节点 SLA 动作的计时信息，由调度事件和任务 SLA 快照提供。
 *
 * @param metricType 被考核的指标，RESPONSE 或 COMPLETION
 * @param triggerType 相对截止时间的触发方式，BEFORE_DUE、AT_DUE 或 AFTER_DUE
 * @param dueAt 该指标的截止时刻
 * @param triggerAt 本轮动作的计划触发时刻，重试时保持不变
 * @param executionNo 当前轮次，从 1 开始，失败重试沿用此轮次
 * @param maxExecutions 规则配置的计划执行次数
 */
public record TaskSlaActionContext(
        String metricType,
        String triggerType,
        Instant dueAt,
        Instant triggerAt,
        int executionNo,
        int maxExecutions) {
}
