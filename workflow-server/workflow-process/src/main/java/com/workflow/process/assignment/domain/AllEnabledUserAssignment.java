package com.workflow.process.assignment.domain;

/** 抢占任务的全员候选范围，运行时以一条候选组关系保存。 */
public final class AllEnabledUserAssignment {
    public static final String SOURCE = "all_enabled_users";
    public static final String LABEL = "全部启用用户";

    // 长于真实组编码和组 ID，仍适配引擎及本地候选组字段。该值只由任务创建监听器写入。
    public static final String CANDIDATE_GROUP =
            "__workflow_internal_candidate_scope_all_enabled_users_do_not_use_as_group__";
    public static final String SQL_CANDIDATE_GROUP = "'" + CANDIDATE_GROUP + "'";

    private AllEnabledUserAssignment() {}
}
