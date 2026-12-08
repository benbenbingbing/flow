package com.workflow.contracts.process.assignment.model;

/**
 * 人员解析器使用场景。
 */
public enum PersonResolveUsage {
    ASSIGNEE,
    CANDIDATE,
    MULTI_INSTANCE,
    CC,
    /** 用户任务 SLA 的提醒与知会接收人，需要人员接口显式声明支持。 */
    SLA_RECIPIENT,
    /** 自动转办目标，解析后必须恰好有一名可用用户。 */
    SLA_TRANSFER,
    /** 自动加签目标，解析后至少需要一名可用用户。 */
    SLA_ADD_SIGN;

    /** SLA 后台动作只使用明确声明对应场景的解析器，防止旧版通用接口被用于自动改派。 */
    public boolean requiresExplicitSupport() {
        return this == SLA_RECIPIENT || this == SLA_TRANSFER || this == SLA_ADD_SIGN;
    }
}
