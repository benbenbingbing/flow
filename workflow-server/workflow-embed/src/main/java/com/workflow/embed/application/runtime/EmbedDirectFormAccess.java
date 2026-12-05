package com.workflow.embed.application.runtime;

import com.workflow.embed.domain.EmbedErrorCode;
import com.workflow.embed.domain.EmbedException;
import com.workflow.port.embed.EmbedFormPermissionPort;
import com.workflow.port.process.ProcessTaskPermissionPort;
import com.workflow.port.process.ProcessTaskPermissionPort.ApprovalTask;
import com.workflow.port.process.ProcessTaskPermissionPort.RecordCoordinates;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 直连签发和 iframe 初始化共用原生编辑、待办和页面参数授权。 */
@Component
public class EmbedDirectFormAccess {
    private final EmbedFormPermissionPort forms;
    private final ProcessTaskPermissionPort tasks;

    public EmbedDirectFormAccess(EmbedFormPermissionPort forms, ProcessTaskPermissionPort tasks) {
        this.forms = forms;
        this.tasks = tasks;
    }

    /** 只接受当前用户在该实体记录及其真实流程实例上仍可办理的任务。 */
    public List<ApprovalTask> approvalTasks(String userId, String entityCode, String recordId,
            String processInstanceId, String taskId) {
        List<ApprovalTask> allowed = availableApprovalTasks(userId, entityCode, recordId, processInstanceId).stream()
                .filter(task -> taskId == null || task.taskId().equals(taskId))
                .toList();
        if (allowed.isEmpty()) {
            throw denied();
        }
        return allowed;
    }

    /** 普通业务记录没有流程实例时，没有审批入口。 */
    public List<ApprovalTask> availableApprovalTasks(String userId, String entityCode, String recordId,
            String processInstanceId) {
        return StringUtils.hasText(processInstanceId)
                ? tasks.listActionableTasks(userId, new RecordCoordinates(entityCode, recordId, processInstanceId))
                : List.of();
    }

    /** 在打开编辑入口时重验按钮权限，原生提交仍会重验记录状态。 */
    public void requireEdit(EmbedFormPermissionPort.Target target, String recordId) {
        if (!canEdit(target, recordId)) throw denied();
    }

    /** 探测与正式打开编辑使用同一条原生授权规则。 */
    public boolean canEdit(EmbedFormPermissionPort.Target target, String recordId) {
        try {
            forms.requireEditAction(target, recordId);
            return true;
        } catch (com.workflow.core.error.ForbiddenException
                | EmbedFormPermissionPort.OperationNotAllowedException error) {
            return false;
        }
    }

    /** 参数只用于页面业务输入，不能成为记录、用户或待办坐标。 */
    public Map<String, Object> resolveParameters(EmbedFormPermissionPort.Target target, Map<String, Object> parameters) {
        try {
            return forms.resolvePageParameters(target, parameters);
        } catch (IllegalArgumentException error) {
            throw new EmbedException(400, EmbedErrorCode.INVALID_REQUEST,
                    "Form parameters do not match the published input schema");
        }
    }

    private static EmbedException denied() {
        return new EmbedException(403, EmbedErrorCode.EMBED_OPERATION_NOT_ALLOWED,
                "Embed form operation is unavailable for this user");
    }
}
