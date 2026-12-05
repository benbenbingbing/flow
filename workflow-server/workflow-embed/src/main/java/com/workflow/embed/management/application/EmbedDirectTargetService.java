package com.workflow.embed.management.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.error.ForbiddenException;
import com.workflow.embed.application.runtime.EmbedDirectFormAccess;
import com.workflow.embed.domain.EmbedDirectTarget;
import com.workflow.embed.domain.EmbedEntryMode;
import com.workflow.embed.domain.EmbedErrorCode;
import com.workflow.embed.domain.EmbedException;
import com.workflow.embed.domain.EmbedFlowUser;
import com.workflow.embed.domain.EmbedReleaseSnapshot;
import com.workflow.embed.management.application.port.EmbedManagementRepository;
import com.workflow.embed.management.domain.EmbedManagementModel.ResolvedResource;
import com.workflow.embed.management.domain.EmbedManagementModel.SurfaceType;
import com.workflow.port.embed.EmbedFormPermissionPort;
import com.workflow.port.embed.EmbedListDataPort;
import com.workflow.port.embed.EmbedRequestUserScopePort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 构造直连用的内部快照，并对实际发布坐标执行 Flow 原生权限检查。 */
@Component
public class EmbedDirectTargetService {
    private final EmbedManagementRepository repository;
    private final EmbedLaunchRuntimeSnapshotMaterializer materializer;
    private final EmbedListDataPort lists;
    private final EmbedFormPermissionPort forms;
    private final EmbedRequestUserScopePort userScope;
    private final EmbedDirectFormAccess formAccess;
    private final ObjectMapper objectMapper;

    public EmbedDirectTargetService(EmbedManagementRepository repository, EmbedLaunchRuntimeSnapshotMaterializer materializer,
            EmbedListDataPort lists, EmbedFormPermissionPort forms, EmbedRequestUserScopePort userScope,
            ObjectMapper objectMapper, EmbedDirectFormAccess formAccess) {
        this.repository = repository;
        this.materializer = materializer;
        this.lists = lists;
        this.forms = forms;
        this.userScope = userScope;
        this.formAccess = formAccess;
        this.objectMapper = objectMapper;
    }

    /** 获取当前发布目标的实体。表单的所属实体由服务端解析，宿主请求只传表单 ID。 */
    public String publishedEntity(EmbedDirectTarget target) {
        return target.mode() == EmbedEntryMode.LIST ? target.entityCode()
                : repository.findPublishedFormEntityCode(target.formId());
    }

    /** 在当前发布版本上计算可用方式，只有通过记录查看授权才会检测编辑和审批。 */
    public List<String> recordEntryOptions(EmbedDirectTarget requested, String entityCode, EmbedFlowUser user,
            String requestId) {
        var coordinates = objectMapper.createObjectNode().put("entityCode", entityCode).put("formId", requested.formId());
        var policy = objectMapper.createObjectNode().put("strategy", "FOLLOW_ACTIVE");
        var resolved = repository.resolvePublishedResource(SurfaceType.FORM, coordinates, policy);
        if (resolved == null) throw unavailable();
        var target = formTarget(resolved);
        try (var ignored = userScope.open(user.id(), user.username(), requestId)) {
            var record = forms.authorizeView(target, requested.recordId(), Map.of())
                    .orElseThrow(EmbedDirectTargetService::unavailable);
            var modes = new ArrayList<>(List.of("VIEW"));
            if (formAccess.canEdit(target, requested.recordId())) modes.add("EDIT");
            if (!formAccess.availableApprovalTasks(user.id(), entityCode, requested.recordId(),
                    record.processInstanceId()).isEmpty()) modes.add("APPROVE");
            return List.copyOf(modes);
        } catch (ForbiddenException | EmbedFormPermissionPort.OperationNotAllowedException denied) {
            throw unavailable();
        }
    }

    /**
     * 只在应用、来源和人员映射已校验的 Launch 事务内调用。
     *
     * @param target 由宿主请求解析出的 Flow 资源坐标及入口
     * @param viewId 当前应用的内部视图 ID，是运行时快照与授权的关联键
     * @param user 已绑定的实际操作人，原生权限检查以此身份运行
     * @param launchId 本次预分配的 Launch ID，仅用于请求上下文关联
     * @return 固定目标当前发布版本的内部快照，无权限时抛出 EmbedException
     */
    public PreparedTarget materialize(
            EmbedDirectTarget target, String viewId, EmbedFlowUser user, String launchId, Instant now,
            Map<String, Object> parameters) {
        boolean list = target.mode() == EmbedEntryMode.LIST;
        if (list && parameters != null && !parameters.isEmpty()) {
            throw new EmbedException(400, EmbedErrorCode.INVALID_REQUEST, "Form parameters require a form target");
        }
        String entityCode = publishedEntity(target);
        if (entityCode == null) {
            throw unavailable();
        }
        var config = objectMapper.createObjectNode();
        var resource = config.putObject("target").put("entityCode", entityCode);
        if (list) {
            resource.put("listKey", target.listKey());
        } else {
            resource.put("formId", target.formId());
        }
        config.putArray("entryModes").add(target.mode().name());
        config.putArray("capabilities").add(switch (target.mode()) {
            case LIST -> "LIST_QUERY";
            case CREATE -> "RECORD_CREATE";
            case VIEW -> "RECORD_VIEW";
            case EDIT -> throw unavailable();
        });
        config.putObject("fieldPolicy").put("mode", "FLOW_PUBLISHED");
        var contextSchema = config.putObject("contextSchema").put("type", "object").put("additionalProperties", false);
        if (!list) {
            // 仅服务器生成这些键，业务参数在进入加密上下文前已由实际发布表单校验。
            var properties = contextSchema.putObject("properties");
            properties.putObject("formMode").put("type", "string");
            properties.putObject("taskId").put("type", "string");
            properties.putObject("parameters").put("type", "object");
        }
        config.putArray("contextBindings");
        config.putObject("ui");
        Map<String, Object> context = new LinkedHashMap<>();
        // 原生权限代码从 UserContext 读取用户，作用域退出后必须恢复线程原有身份。
        try (var ignored = userScope.open(user.id(), user.username(), launchId)) {
            var snapshot = materializer.materialize(viewId, list ? "LIST" : "FORM", config.toString(),
                    user.id(), now, resolved -> authorize(target, resolved, user.id(), parameters, context));
            return new PreparedTarget(entityCode, snapshot, Map.copyOf(context));
        } catch (ForbiddenException | EmbedFormPermissionPort.OperationNotAllowedException denied) {
            throw unavailable();
        } catch (EmbedException error) {
            if (error.getErrorCode() == EmbedErrorCode.EMBED_VIEW_DISABLED) {
                throw unavailable();
            }
            throw error;
        }
    }

    /** 对刚解析的精确版本执行普通列表访问、表单创建或记录详情检查。 */
    private void authorize(EmbedDirectTarget requested, ResolvedResource resolved, String userId,
            Map<String, Object> parameters, Map<String, Object> context) {
        if (requested.mode() == EmbedEntryMode.LIST) {
            lists.loadListSchema(resolved.entityCode(), resolved.listKey(), resolved.listReleaseId(),
                    Math.toIntExact(resolved.listReleaseVersion()));
            return;
        }
        var target = formTarget(resolved);
        if (requested.mode() == EmbedEntryMode.VIEW) {
            var record = forms.authorizeView(target, requested.recordId(), Map.of())
                    .orElseThrow(EmbedDirectTargetService::unavailable);
            if ("EDIT".equals(requested.formMode())) {
                formAccess.requireEdit(target, requested.recordId());
                context.put("formMode", requested.formMode());
            }
            if ("APPROVE".equals(requested.formMode())) {
                var tasks = formAccess.approvalTasks(userId, resolved.entityCode(), requested.recordId(),
                        record.processInstanceId(), requested.taskId());
                context.put("formMode", requested.formMode());
                // 唯一待办一经确认就固定 ID，避免签发后悄悄改为办理另一条任务。
                if (tasks.size() == 1) {
                    context.put("taskId", tasks.get(0).taskId());
                }
            }
        } else {
            try {
                forms.requireCreateAction(target, "save");
            } catch (EmbedFormPermissionPort.OperationNotAllowedException absentSave) {
                // 流程表单可能只开放“保存并发起”，沿用其原生按钮权限。
                forms.requireCreateAction(target, "saveAndStart");
            }
        }
        var validated = formAccess.resolveParameters(target, parameters);
        if (!validated.isEmpty()) {
            context.put("parameters", validated);
        }
    }

    private static EmbedFormPermissionPort.Target formTarget(ResolvedResource resolved) {
        return new EmbedFormPermissionPort.Target(resolved.entityCode(), resolved.defaultFormId(),
                resolved.formReleaseId(), Math.toIntExact(resolved.formReleaseVersion()), null, null, null);
    }

    private static EmbedException unavailable() {
        return new EmbedException(403, EmbedErrorCode.EMBED_OPERATION_NOT_ALLOWED,
                "Embed target is unavailable for this user");
    }

    /** 快照固定发布坐标，单次启动的数据分别加密存入 Launch。 */
    public record PreparedTarget(String entityCode, EmbedReleaseSnapshot snapshot, Map<String, Object> context) {}
}
