package com.workflow.process.sla.runtime.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.workflow.contracts.process.action.context.TaskSlaActionContext;
import com.workflow.contracts.process.action.model.FlowActionExecutionMode;
import com.workflow.contracts.process.action.model.FlowActionFailurePolicy;
import com.workflow.contracts.process.action.model.FlowActionScopeType;
import com.workflow.contracts.process.action.spi.FlowActionProvider;
import com.workflow.core.error.ForbiddenException;
import com.workflow.entity.ui.application.validation.UiExtensionDefinitionValidator;
import com.workflow.port.process.ProcessActionDefinitionPort;
import com.workflow.process.action.application.FlowActionExecutor;
import com.workflow.process.action.domain.FlowActionTriggerEvent;
import com.workflow.process.action.infrastructure.persistence.record.FlowAction;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessVersionHistoryMapper;
import com.workflow.process.definition.infrastructure.persistence.record.ProcessVersionHistory;
import com.workflow.process.sla.runtime.infrastructure.persistence.mapper.ProcessTaskSlaEventMapper;
import com.workflow.process.sla.runtime.infrastructure.persistence.record.ProcessTaskSla;
import com.workflow.process.sla.runtime.infrastructure.persistence.record.ProcessTaskSlaEvent;
import lombok.RequiredArgsConstructor;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

/** 将节点 SLA 规则绑定到目录处理器，并通过现有流程动作执行器调用发布时选中的实现。 */
@Service
@RequiredArgsConstructor
public class TaskSlaCustomActionService {

    public static final String ACTION_TYPE = "CUSTOM_ACTION";
    private static final String PARAMS_LABEL = "SLA 自定义动作参数";

    private final ProcessActionDefinitionPort actionDefinitions;
    private final ApplicationContext applicationContext;
    private final UiExtensionDefinitionValidator schemaValidator;
    private final FlowActionExecutor actionExecutor;
    private final ProcessTaskSlaEventMapper eventMapper;
    private final TaskService taskService;
    private final RepositoryService repositoryService;
    private final ProcessVersionHistoryMapper historyMapper;
    private final ObjectMapper objectMapper;

    /**
     * 按流程实体可见范围校验目录编码，并把校验后的参数与真实 Bean 名写入发布快照。
     * 草稿通过稳定 Bean 编码引用目录，跨环境迁移后仍可解析各自的目录记录。
     *
     * @param processConfigId 当前流程草稿的配置 ID
     * @param target 用户保存的处理器编码及业务参数
     * @return 可随节点规则发布的目标配置 JSON
     * @throws IllegalArgumentException 缺少处理器、处理器不支持 SLA 或参数不合法
     */
    public String compile(String processConfigId, ObjectNode target) {
        String handlerCode = target.path("handlerCode").asText().trim();
        if (!StringUtils.hasText(handlerCode)) {
            throw new IllegalArgumentException("请选择 SLA 自定义动作处理器");
        }
        var definition = actionDefinitions.requireSelectable(processConfigId, null, handlerCode);
        FlowActionProvider handler = requireSlaHandler(definition.handlerName());
        ObjectNode params = parameters(target);
        validateAndApplyDefaults(handler, params);
        ObjectNode published = objectMapper.createObjectNode();
        published.put("handlerCode", definition.handlerName());
        published.put("handlerName", definition.handlerName());
        published.set("extraParams", params);
        return published.toString();
    }

    /**
     * 执行一次已认领的自定义动作。动作的数据库变更与成功记录在同一事务提交；
     * 处理器异常或租约被抢占时一起回滚，调用方随后写入失败状态。
     *
     * @param event 认领的事件，含发布配置、执行轮次和幂等键
     * @param sla 关联任务的 SLA 快照，提供节点、指标和业务对象
     * @param ownerId 当前调度器租约身份
     * @param leaseToken 当前认领代次
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void execute(ProcessTaskSlaEvent event, ProcessTaskSla sla, String ownerId, long leaseToken) {
        JsonNode config = readJson(event.getActionConfigSnapshot());
        JsonNode target = readJson(config.path("targetConfigJson").asText());
        String handlerName = target.path("handlerName").asText();
        requireSlaHandler(handlerName);

        Task task = taskService.createTaskQuery().taskId(event.getTaskId()).active().singleResult();
        if (task == null) {
            markSuccess(event, ownerId, leaseToken, Map.of("skipped", true, "reason", "TASK_NOT_ACTIVE"));
            return;
        }

        FlowAction action = new FlowAction();
        action.setId("task-sla:" + event.getId());
        action.setActionName(config.path("stepName").asText());
        action.setInterfaceName(handlerName);
        action.setParamsJson(parameters(target).toString());
        action.setExecutionMode(FlowActionExecutionMode.AFTER_COMMIT.name());
        action.setFailurePolicy(FlowActionFailurePolicy.RETRY.name());
        actionExecutor.executeAction(action, trigger(event, sla, task, config.path("triggerType").asText()),
                event.getIdempotencyKey());
        markSuccess(event, ownerId, leaseToken, Map.of("status", "SUCCESS", "handler", handlerName));
    }

    /** 仅对明确承诺按幂等键处理重复请求的处理器重试。失效的绑定按最终失败处理。 */
    public boolean canRetry(ProcessTaskSlaEvent event) {
        try {
            JsonNode config = readJson(event.getActionConfigSnapshot());
            JsonNode target = readJson(config.path("targetConfigJson").asText());
            return requireSlaHandler(target.path("handlerName").asText()).retryable();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private FlowActionProvider requireSlaHandler(String handlerName) {
        if (StringUtils.hasText(handlerName)) {
            try {
                FlowActionProvider handler = applicationContext.getBean(handlerName, FlowActionProvider.class);
                if (FlowActionProvider.supportsTaskSla(
                        handler.supportedTriggerTimings(), handler.supportedExecutionModes())) {
                    return handler;
                }
            } catch (BeansException exception) {
                throw new IllegalArgumentException("SLA 自定义动作处理器未注册：" + handlerName, exception);
            }
        }
        throw new IllegalArgumentException("处理器未声明支持节点 SLA 提交后执行：" + handlerName);
    }

    private ObjectNode parameters(JsonNode target) {
        if (!target.has("extraParams")) {
            return objectMapper.createObjectNode();
        }
        if (target.get("extraParams") instanceof ObjectNode params) {
            return params.deepCopy();
        }
        throw new IllegalArgumentException(PARAMS_LABEL + "必须为 JSON 对象");
    }

    /** 缺省值在发布时固定，使重试和已发布流程始终使用相同参数。 */
    private void validateAndApplyDefaults(FlowActionProvider handler, ObjectNode params) {
        Map<String, Object> schema = handler.extraParamSchema();
        schemaValidator.validateSchemaDefinition(schema, PARAMS_LABEL);
        JsonNode jsonSchema = objectMapper.valueToTree(schema);
        JsonNode properties = jsonSchema.path("properties");
        properties.fields().forEachRemaining(field -> {
            String name = field.getKey();
            if (!params.has(name) && field.getValue().has("default")) {
                params.set(name, field.getValue().get("default"));
            }
        });
        if (!handler.dynamicExtraParams()) {
            params.fieldNames().forEachRemaining(name -> {
                if (!properties.has(name)) {
                    throw new IllegalArgumentException(PARAMS_LABEL + "未声明字段：" + name);
                }
            });
        }
        for (JsonNode required : jsonSchema.path("required")) {
            String name = required.asText();
            JsonNode value = params.path(name);
            if (value.isMissingNode() || value.isNull() || (value.isTextual() && value.asText().isBlank())) {
                throw new IllegalArgumentException(PARAMS_LABEL + "缺少必填字段：" + name);
            }
        }
        schemaValidator.validateSchemaValue(schema, objectMapper.convertValue(params, Map.class), PARAMS_LABEL);
    }

    /** 组装一次节点计时触发事件，节点、轮次和时间取自当前任务规则对应的事件。 */
    private FlowActionTriggerEvent trigger(
            ProcessTaskSlaEvent event, ProcessTaskSla sla, Task task, String triggerType) {
        var definition = repositoryService.getProcessDefinition(sla.getProcessDefinitionId());
        FlowActionTriggerEvent trigger = new FlowActionTriggerEvent();
        if (definition != null) {
            trigger.setVersionId(historyMapper.findByDeploymentId(definition.getDeploymentId())
                    .map(ProcessVersionHistory::getId).orElse(null));
        }
        trigger.setProcessDefinitionId(sla.getProcessDefinitionId());
        trigger.setProcessInstanceId(sla.getProcessInstanceId());
        trigger.setEntityCode(sla.getEntityCode());
        trigger.setEntityDataId(sla.getEntityDataId());
        trigger.setScopeType(FlowActionScopeType.NODE.name());
        trigger.setElementId(sla.getNodeId());
        trigger.setElementName(sla.getNodeName());
        trigger.setElementType("userTask");
        trigger.setTaskKind("ENGINE");
        trigger.setTaskId(event.getTaskId());
        trigger.setTaskName(task.getName());
        trigger.setTaskAssignee(task.getAssignee());
        trigger.setExecutionId(task.getExecutionId());
        trigger.setTriggerTiming(FlowActionProvider.TASK_SLA_TIMING);
        trigger.setVariables(taskService.getVariables(event.getTaskId()));
        LocalDateTime due = "RESPONSE".equals(event.getMetricType())
                ? sla.getResponseDueAt() : sla.getCompletionDueAt();
        trigger.setTaskSla(new TaskSlaActionContext(event.getMetricType(), triggerType,
                due.toInstant(ZoneOffset.UTC), event.getTriggerAt().toInstant(ZoneOffset.UTC),
                event.getExecutionNo(), event.getMaxExecutions()));
        return trigger;
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("SLA 自定义动作快照格式无效", exception);
        }
    }

    private void markSuccess(ProcessTaskSlaEvent event, String ownerId, long leaseToken, Map<String, Object> result) {
        if (eventMapper.markSuccess(event.getId(), ownerId, leaseToken, objectMapper.valueToTree(result).toString()) != 1) {
            throw new ForbiddenException("SLA 自定义动作事件的租约已失效");
        }
    }
}
