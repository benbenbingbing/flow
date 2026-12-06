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
import com.workflow.port.entity.EntityFormPort;
import com.workflow.port.process.ProcessInstancePort;
import com.workflow.port.process.ProcessTaskPort;
import com.workflow.port.process.model.query.ProcessRoundView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private final EntityFormPort entityForms;
    private final ProcessInstancePort instances;
    private final ProcessTaskPort tasks;

    public EmbedDirectTargetService(EmbedManagementRepository repository, EmbedLaunchRuntimeSnapshotMaterializer materializer,
            EmbedListDataPort lists, EmbedFormPermissionPort forms, EmbedRequestUserScopePort userScope,
            ObjectMapper objectMapper, EmbedDirectFormAccess formAccess, EntityFormPort entityForms,
            ProcessInstancePort instances, ProcessTaskPort tasks) {
        this.repository = repository;
        this.materializer = materializer;
        this.lists = lists;
        this.forms = forms;
        this.userScope = userScope;
        this.formAccess = formAccess;
        this.objectMapper = objectMapper;
        this.entityForms = entityForms;
        this.instances = instances;
        this.tasks = tasks;
    }

    /** 分别使用原生查看、编辑和待办权限计算操作，审批用户可以只具备流程权限。 */
    public List<String> recordEntryOptions(EmbedDirectTarget requested, EmbedFlowUser user, String requestId) {
        try (var ignored = userScope.open(user.id(), user.username(), requestId)) {
            var modes = new ArrayList<String>();
            if (allows(() -> publishedForm(requested.entityCode(),
                    entityForms.resolveRecordViewForm(requested.entityCode(), requested.recordId()))
                    .flatMap(form -> forms.authorizeView(formTarget(form), requested.recordId(), Map.of())).isPresent())) {
                modes.add("VIEW");
            }
            if (allows(() -> publishedForm(requested.entityCode(), defaultForm(requested.entityCode()))
                    .map(form -> formAccess.canEdit(formTarget(form), requested.recordId())).orElse(false))) {
                modes.add("EDIT");
            }
            if (allows(() -> approval(requested, user.id()).isPresent())) modes.add("APPROVE");
            return List.copyOf(modes);
        }
    }

    private boolean allows(java.util.function.BooleanSupplier check) {
        try {
            return check.getAsBoolean();
        } catch (ForbiddenException | EmbedFormPermissionPort.OperationNotAllowedException denied) {
            return false;
        }
    }

    private Optional<String> defaultForm(String entityCode) {
        return entityForms.resolveNewRecordForm(entityCode).map(EntityFormPort.ResolvedForm::formId);
    }

    private Optional<ResolvedResource> publishedForm(String entityCode, Optional<String> form) {
        return form.map(id -> repository.resolvePublishedResource(SurfaceType.FORM,
                objectMapper.createObjectNode().put("entityCode", entityCode).put("formId", id),
                objectMapper.createObjectNode().put("strategy", "FOLLOW_ACTIVE")));
    }

    /** 按记录定位最近流程轮次，只有原生任务授权通过后才读取该节点的表单。 */
    private Optional<Approval> approval(EmbedDirectTarget requested, String userId) {
        var currentRound = instances.listRoundsByRecord(requested.entityCode(), requested.recordId()).stream().findFirst();
        if (currentRound.isEmpty()) return Optional.empty();
        String instanceId = currentRound.map(ProcessRoundView::instanceId).orElseThrow();
        var available = formAccess.availableApprovalTasks(userId, requested.entityCode(), requested.recordId(), instanceId)
                .stream().filter(task -> requested.taskId() == null || requested.taskId().equals(task.taskId())).toList();
        if (available.isEmpty()) return Optional.empty();
        var detail = tasks.getTaskDetail(available.get(0).taskId());
        return Optional.ofNullable(detail.form())
                .flatMap(form -> publishedForm(requested.entityCode(), Optional.ofNullable(form.formId())))
                .map(form -> new Approval(instanceId, form.defaultFormId(),
                        available.size() == 1 ? available.get(0).taskId() : null));
    }

    private record Approval(String instanceId, String formId, String taskId) {}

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
        String entityCode = target.entityCode();
        Map<String, Object> context = new LinkedHashMap<>();
        // 原生表单选择和记录权限均在同一个映射用户作用域内运行。
        try (var ignored = userScope.open(user.id(), user.username(), launchId)) {
            var config = objectMapper.createObjectNode();
            var resource = config.putObject("target").put("entityCode", entityCode);
            if (list) {
                if (target.listKey() != null) resource.put("listKey", target.listKey());
            } else {
                String formId = switch (target.formMode()) {
                    case "VIEW" -> entityForms.resolveRecordViewForm(entityCode, target.recordId()).orElseThrow(EmbedDirectTargetService::unavailable);
                    case "APPROVE" -> {
                        var approval = approval(target, user.id()).orElseThrow(EmbedDirectTargetService::unavailable);
                        context.put("processInstanceId", approval.instanceId());
                        if (approval.taskId() != null) context.put("taskId", approval.taskId());
                        yield approval.formId();
                    }
                    default -> defaultForm(entityCode).orElseThrow(EmbedDirectTargetService::unavailable);
                };
                resource.put("formId", formId);
            }
            config.putArray("entryModes").add(target.mode().name());
            config.putArray("capabilities").add(switch (target.mode()) {
                case LIST -> "LIST_QUERY";
                case CREATE -> "RECORD_CREATE";
                case VIEW -> "RECORD_VIEW";
                case EDIT -> throw unavailable();
            });
            config.putObject("fieldPolicy").put("mode", "FLOW_PUBLISHED");
            var schema = config.putObject("contextSchema").put("type", "object").put("additionalProperties", false);
            var properties = schema.putObject("properties");
            properties.putObject("parameters").put("type", "object");
            if (!list) {
                properties.putObject("formMode").put("type", "string");
                properties.putObject("taskId").put("type", "string");
                properties.putObject("processInstanceId").put("type", "string");
            }
            config.putArray("contextBindings");
            config.putObject("ui");
            var snapshot = materializer.materialize(viewId, list ? "LIST" : "FORM", config.toString(),
                    user.id(), now, resolved -> authorize(target, resolved, parameters, context));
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
    private void authorize(EmbedDirectTarget requested, ResolvedResource resolved,
            Map<String, Object> parameters, Map<String, Object> context) {
        if (requested.mode() == EmbedEntryMode.LIST) {
            // 与运行时固定同一份列表发布；经过校验的值随 Launch 进入服务端会话。
            try {
                var validated = lists.resolvePageParameters(resolved.entityCode(), resolved.listKey(),
                        resolved.listReleaseId(), Math.toIntExact(resolved.listReleaseVersion()), parameters);
                if (!validated.isEmpty()) context.put("parameters", validated);
            } catch (EmbedListDataPort.InvalidPageParametersException invalid) {
                throw new EmbedException(400, EmbedErrorCode.EMBED_LIST_PARAMETERS_INVALID, invalid.getMessage());
            }
            return;
        }
        var target = formTarget(resolved);
        if (requested.mode() == EmbedEntryMode.VIEW) {
            switch (requested.formMode()) {
                case "VIEW" -> forms.authorizeView(target, requested.recordId(), Map.of())
                        .orElseThrow(EmbedDirectTargetService::unavailable);
                case "EDIT" -> formAccess.requireEdit(target, requested.recordId());
                case "APPROVE" -> { /* 解析节点表单前已按原生待办权限校验。 */ }
                default -> throw unavailable();
            }
            context.put("formMode", requested.formMode());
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
