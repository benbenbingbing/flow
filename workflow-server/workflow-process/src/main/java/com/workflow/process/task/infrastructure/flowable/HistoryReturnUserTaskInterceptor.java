package com.workflow.process.task.infrastructure.flowable;

import org.flowable.engine.interceptor.CreateUserTaskAfterContext;
import org.flowable.engine.interceptor.CreateUserTaskBeforeContext;
import org.flowable.engine.interceptor.CreateUserTaskInterceptor;

import static com.workflow.process.instance.application.WorkflowReservedVariables.HISTORY_RETURN_TARGET_NODE_VARIABLE;

/** 在 Flowable 评估跳过表达式前，仅为指定回退创建一次待办。 */
public final class HistoryReturnUserTaskInterceptor implements CreateUserTaskInterceptor {

    /** 只修改本次待办的创建上下文，标记在同一引擎命令中消费。 */
    @Override
    public void beforeCreateUserTask(CreateUserTaskBeforeContext context) {
        var execution = context.getExecution();
        if (context.getUserTask().getId().equals(execution.getVariableLocal(HISTORY_RETURN_TARGET_NODE_VARIABLE))) {
            execution.removeVariableLocal(HISTORY_RETURN_TARGET_NODE_VARIABLE);
            context.setSkipExpression(null);
        }
    }

    @Override
    public void afterCreateUserTask(CreateUserTaskAfterContext context) {
    }
}
