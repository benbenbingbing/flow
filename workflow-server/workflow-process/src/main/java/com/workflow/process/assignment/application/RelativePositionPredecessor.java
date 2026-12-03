package com.workflow.process.assignment.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.port.process.error.assignment.PersonResolutionException;
import com.workflow.process.assignment.domain.RelativeOrgPositionConfig;
import lombok.RequiredArgsConstructor;
import org.flowable.bpmn.converter.BpmnXMLConverter;
import org.flowable.bpmn.model.BoundaryEvent;
import org.flowable.bpmn.model.FlowNode;
import org.flowable.bpmn.model.SubProcess;
import org.flowable.bpmn.model.UserTask;
import org.flowable.common.engine.impl.context.Context;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.engine.impl.util.CommandContextUtil;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.flowable.task.service.impl.persistence.entity.HistoricTaskInstanceEntityImpl;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** 以已部署的流程结构和本实例的实际任务完成人确定相对人员。 */
@Component
@RequiredArgsConstructor
public class RelativePositionPredecessor {
    private final RepositoryService repository;
    private final HistoryService history;
    private final TaskService tasks;

    /**
     * 校验使用前序人员的实际目标节点，包括复用其他节点办理规则的节点。
     * 引用的是同一流程作用域中的必经单人任务，循环再次进入目标时也必须经过该来源。
     */
    public static void validateBpmn(String bpmnXml, ObjectMapper json) {
        if (!bpmnXml.toUpperCase(Locale.ROOT).contains(RelativeOrgPositionConfig.Subject.PREDECESSOR_HANDLER.name())) {
            return;
        }
        var factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            var reader = factory.createXMLStreamReader(new StringReader(bpmnXml));
            try {
                var model = new BpmnXMLConverter().convertToBpmnModel(reader);
                var references = new NodeAssignmentReferenceResolver(json);
                for (UserTask target : model.getMainProcess().findFlowElementsOfType(UserTask.class, true)) {
                    var config = references.readAssigneeConfig(target);
                    var assignment = references.resolve(model, target, config);
                    var resolver = LegacyMultiInstanceAssignmentParser.effectiveResolver(
                            assignment.assigneeConfig(), assignment.sourceTask().hasMultiInstanceLoopCharacteristics());
                    validateSource(target, resolver.resolverCode(), resolver.extraParams());

                    if (config.get("nextApproverSelection") instanceof Map<?, ?> selection
                            && Boolean.TRUE.equals(selection.get("visible"))
                            && selection.get("source") instanceof Map<?, ?> source
                            && "RESOLVER".equalsIgnoreCase(Objects.toString(source.get("type"), "").trim())) {
                        validateSource(target, source.get("resolverCode"), source.get("extraParams"));
                    }
                }
            } finally {
                reader.close();
            }
        } catch (XMLStreamException exception) {
            throw new IllegalArgumentException("无法读取相对人员的 BPMN 前序路径", exception);
        }
    }

    private static void validateSource(UserTask target, Object code, Object params) {
        if (RelativeOrgPositionConfig.RESOLVER_CODE.equals(code) && params instanceof Map<?, ?> map
                && isPredecessorSubject(map.get("subject"))
                && !isRequiredPredecessor(target, Objects.toString(map.get("sourceNodeId"), "").trim())) {
            throw new IllegalArgumentException("RELATIVE_POSITION_PREDECESSOR_INVALID [" + target.getId()
                    + "]: 相对人员必须来自同一作用域的必经单人审批节点");
        }
    }

    private static boolean isPredecessorSubject(Object subject) {
        return RelativeOrgPositionConfig.Subject.PREDECESSOR_HANDLER.name()
                .equalsIgnoreCase(Objects.toString(subject, "").trim());
    }

    /**
     * 反查所有进入目标的路径，遇到来源即截断。到达入口、边界跳转或绕回目标
     * 表示存在本轮未经过来源的路径，读取上一轮的任务将产生错误派单。
     */
    static boolean isRequiredPredecessor(UserTask target, String sourceId) {
        var owner = target.getParentContainer();
        if (owner == null || !(owner.getFlowElement(sourceId) instanceof UserTask source)
                || source == target || source.hasMultiInstanceLoopCharacteristics()
                || StringUtils.hasText(source.getSkipExpression())) {
            return false;
        }
        for (var scope = owner; scope instanceof SubProcess process; scope = process.getParentContainer()) {
            if (process.hasMultiInstanceLoopCharacteristics()) return false;
        }
        var pending = new ArrayDeque<FlowNode>();
        var visited = new HashSet<String>();
        pending.add(target);
        boolean reachedSource = false;
        while (!pending.isEmpty()) {
            var node = pending.removeFirst();
            if (!visited.add(node.getId())) continue;
            if (node instanceof BoundaryEvent || node.getIncomingFlows().isEmpty()) return false;
            for (var flow : node.getIncomingFlows()) {
                var previous = owner.getFlowElement(flow.getSourceRef());
                if (previous == source) {
                    reachedSource = true;
                    continue;
                }
                if (!(previous instanceof FlowNode previousNode) || previous == target) return false;
                pending.add(previousNode);
            }
        }
        return reachedSource;
    }

    /**
     * 运行时取本实例该节点最近一次任务的实际完成者。预览当次提交将到达的节点时，
     * 允许使用任务操作人，只在预览的待办本身就是配置的来源时生效。
     */
    public String requireHandler(PersonResolveRequest request, String sourceNodeId) {
        if (!StringUtils.hasText(request.processDefinitionId()) || !StringUtils.hasText(request.processInstanceId())) {
            throw missingHandler(sourceNodeId);
        }
        var model = repository.getBpmnModel(request.processDefinitionId());
        if (model == null || !(model.getMainProcess().getFlowElement(request.nodeId(), true) instanceof UserTask target)
                || !isRequiredPredecessor(target, sourceNodeId)) {
            throw missingHandler(sourceNodeId);
        }
        if (StringUtils.hasText(request.operatorId()) && StringUtils.hasText(request.taskId())
                && request.idempotencyKey() != null && request.idempotencyKey().startsWith("NEXT_APPROVER:")) {
            var pending = tasks.createTaskQuery().taskId(request.taskId())
                    .processInstanceId(request.processInstanceId()).taskDefinitionKey(sourceNodeId).singleResult();
            if (pending != null) return request.operatorId();
        }

        var matches = new LinkedHashMap<String, HistoricTaskInstance>();
        history.createHistoricTaskInstanceQuery().processInstanceId(request.processInstanceId())
                .taskDefinitionKey(sourceNodeId).list().forEach(task -> matches.put(task.getId(), task));
        // Flowable 在同一命令中先标记源任务完成、再创建下游待办；SQL 查询此时
        // 可能仍读到旧任务状态，必须用本命令缓存里的历史实体覆盖同 ID 的结果。
        var context = Context.getCommandContext();
        if (context != null) {
            for (var task : CommandContextUtil.getEntityCache(context).findInCache(HistoricTaskInstanceEntityImpl.class)) {
                if (request.processInstanceId().equals(task.getProcessInstanceId())
                        && sourceNodeId.equals(task.getTaskDefinitionKey())) {
                    matches.put(task.getId(), task);
                }
            }
        }
        var latest = matches.values().stream().filter(task -> task.getStartTime() != null)
                .map(HistoricTaskInstance::getStartTime).max(Comparator.naturalOrder()).orElse(null);
        var recent = matches.values().stream().filter(task -> latest != null && latest.equals(task.getStartTime())).toList();
        if (recent.size() != 1) throw missingHandler(sourceNodeId);
        var completed = recent.get(0);
        if (completed.getEndTime() == null || StringUtils.hasText(completed.getDeleteReason())
                || !StringUtils.hasText(completed.getCompletedBy())) {
            throw missingHandler(sourceNodeId);
        }
        return completed.getCompletedBy();
    }

    private PersonResolutionException missingHandler(String sourceNodeId) {
        return new PersonResolutionException("RELATIVE_POSITION_PREDECESSOR_HANDLER_UNAVAILABLE",
                "前序节点没有可确定的实际办理人", Map.of("sourceNodeId", sourceNodeId));
    }
}
