package com.workflow.process.assignment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.process.assignment.application.RelativePositionPredecessor;
import org.flowable.engine.ProcessEngineConfiguration;
import org.flowable.engine.delegate.TaskListener;
import org.flowable.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.flowable.engine.impl.delegate.FlowableCollectionHandler;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RelativePositionPredecessorFlowableTest {
    @Test
    void sameCommandReadsActualCompleterForSingleTaskAndMultiInstanceEntry() {
        var lookup = new AtomicReference<RelativePositionPredecessor>();
        TaskListener create = task -> task.setAssignee(lookup.get().requireHandler(
                request(task.getProcessDefinitionId(), task.getProcessInstanceId(), task.getTaskDefinitionKey()), "first"));
        FlowableCollectionHandler collection = (ignored, execution) -> List.of(lookup.get().requireHandler(
                request(execution.getProcessDefinitionId(), execution.getProcessInstanceId(), execution.getCurrentActivityId()), "second"));
        var configuration = (ProcessEngineConfigurationImpl) ProcessEngineConfiguration
                .createStandaloneInMemProcessEngineConfiguration();
        configuration.setJdbcUrl("jdbc:h2:mem:relative_predecessor_" + UUID.randomUUID());
        configuration.setDatabaseSchemaUpdate(ProcessEngineConfiguration.DB_SCHEMA_UPDATE_TRUE);
        configuration.setAsyncExecutorActivate(false);
        configuration.setHistory("full");
        configuration.setBeans(Map.of("captureActualHandler", create, "actualHandlerCollection", collection));
        var engine = configuration.buildProcessEngine();
        try {
            var tasks = engine.getTaskService();
            lookup.set(new RelativePositionPredecessor(engine.getRepositoryService(), engine.getHistoryService(), tasks));
            engine.getRepositoryService().createDeployment().addString("predecessor.bpmn20.xml", bpmn()).deploy();
            var instance = engine.getRuntimeService().startProcessInstanceByKey("relative_predecessor");
            var query = tasks.createTaskQuery().processInstanceId(instance.getId());

            // 实际提交人与配置的办理人不同，必须使用完成操作中的可信身份。
            tasks.complete(query.singleResult().getId(), "actual-first", Map.of());
            var second = query.singleResult();
            assertEquals("actual-first", second.getAssignee());
            tasks.complete(second.getId(), "actual-second", Map.of());
            assertEquals(Set.of("actual-second"), query.list().stream().map(task -> task.getAssignee()).collect(Collectors.toSet()));
        } finally {
            engine.close();
        }
    }

    @Test
    void publicationRejectsForwardReferencesAndPathsThatBypassTheSource() {
        String valid = bpmn().replace("<flowable:taskListener event=\"create\" delegateExpression=\"${captureActualHandler}\" />",
                "<flowable:properties><flowable:property name=\"assigneeConfig\" value=\""
                        + "{&quot;assigneeType&quot;:&quot;interface&quot;,&quot;resolverCode&quot;:&quot;relativeOrgPosition&quot;,"
                        + "&quot;extraParams&quot;:{&quot;subject&quot;:&quot;PREDECESSOR_HANDLER&quot;,&quot;sourceNodeId&quot;:&quot;first&quot;}}"
                        + "\" /></flowable:properties>");
        var json = new ObjectMapper();
        RelativePositionPredecessor.validateBpmn(valid, json);
        assertThrows(IllegalArgumentException.class, () -> RelativePositionPredecessor.validateBpmn(
                valid.replace("&quot;first&quot;", "&quot;third&quot;"), json));
        assertThrows(IllegalArgumentException.class, () -> RelativePositionPredecessor.validateBpmn(
                valid.replace("</process>", "<sequenceFlow id=\"bypass\" sourceRef=\"start\" targetRef=\"second\" /></process>"), json));
    }

    private PersonResolveRequest request(String definitionId, String instanceId, String nodeId) {
        return new PersonResolveRequest(1, null, "node-entry", PersonResolveUsage.ASSIGNEE, null,
                definitionId, instanceId, null, nodeId, null, null, null, null, null, null, Map.of(), Map.of(), Map.of());
    }

    private String bpmn() {
        return """
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:flowable="http://flowable.org/bpmn" targetNamespace="http://workflow.test/predecessor">
                  <process id="relative_predecessor" isExecutable="true">
                    <startEvent id="start" />
                    <userTask id="first" flowable:assignee="original-assignee" />
                    <userTask id="second">
                      <extensionElements>
                        <flowable:taskListener event="create" delegateExpression="${captureActualHandler}" />
                      </extensionElements>
                    </userTask>
                    <userTask id="third" flowable:assignee="${participant}">
                      <multiInstanceLoopCharacteristics flowable:collection="placeholder" flowable:elementVariable="participant">
                        <extensionElements>
                          <flowable:collection flowable:delegateExpression="${actualHandlerCollection}" />
                        </extensionElements>
                      </multiInstanceLoopCharacteristics>
                    </userTask>
                    <endEvent id="end" />
                    <sequenceFlow id="to-first" sourceRef="start" targetRef="first" />
                    <sequenceFlow id="to-second" sourceRef="first" targetRef="second" />
                    <sequenceFlow id="to-third" sourceRef="second" targetRef="third" />
                    <sequenceFlow id="to-end" sourceRef="third" targetRef="end" />
                  </process>
                </definitions>
                """;
    }
}
