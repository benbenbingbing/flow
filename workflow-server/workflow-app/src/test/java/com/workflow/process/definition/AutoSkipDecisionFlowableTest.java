package com.workflow.process.definition;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.contracts.process.skip.model.AutoSkipDecisionRequest;
import com.workflow.contracts.process.skip.spi.AutoSkipDecisionProvider;
import com.workflow.process.definition.application.ProcessBpmnPublishSanitizer;
import com.workflow.process.task.application.WorkflowAutoSkipService;
import com.workflow.process.task.application.autoskip.AutoSkipDecisionBpmnCompiler;
import com.workflow.process.task.application.autoskip.AutoSkipDecisionEvaluator;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.ProcessEngineConfiguration;
import org.flowable.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.flowable.engine.impl.el.ProcessExpressionManager;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** 用真实 Flowable 证明自动跳过接口的运行时判定、回滚和发布边界。 */
class AutoSkipDecisionFlowableTest {

    private final ObjectMapper json = new ObjectMapper();
    private final AtomicReference<AutoSkipDecisionRequest> request = new AtomicReference<>();
    private ProcessEngine currentEngine;

    @AfterEach
    void closeEngine() {
        if (currentEngine != null) currentEngine.close();
    }

    private final AutoSkipDecisionProvider provider = new AutoSkipDecisionProvider() {
        public String getCode() { return "testSkip"; }
        public String getDisplayName() { return "测试自动跳过判定"; }

        @Override
        public void validate(Map<String, Object> extraParams) {
            if (Boolean.TRUE.equals(extraParams.get("bad"))) {
                throw new IllegalArgumentException("参数 bad 不被支持");
            }
        }

        @Override
        public boolean shouldSkip(AutoSkipDecisionRequest value) {
            request.set(value);
            if (Boolean.TRUE.equals(value.variables().get("fail"))) {
                throw new IllegalStateException("业务查询失败");
            }
            assertThrows(UnsupportedOperationException.class,
                    () -> value.extraParams().put("injected", true));
            assertThrows(UnsupportedOperationException.class,
                    () -> value.variables().put("injected", true));
            return Boolean.TRUE.equals(value.variables().get("allow"));
        }
    };

    @Test
    void providerDecisionControlsNativeSkipUsingPublishedContext() {
        var evaluator = new AutoSkipDecisionEvaluator(List.of(provider), json);
        ProcessEngine engine = engine(evaluator);
        engine.getRuntimeService().addEventListener(new WorkflowAutoSkipService(
                engine.getRuntimeService(), engine.getRepositoryService()));
        deploy(engine, sanitize(xml("testSkip", "{\"team\":\"east\"}"), evaluator));

        var instance = engine.getRuntimeService().startProcessInstanceByKey("skip_test");
        Task first = task(engine, instance.getId(), "first");
        assertNotNull(first);
        assertNull(request.get(), "未到达接口节点前不应调用判定接口");

        engine.getTaskService().complete(first.getId(), Map.of(
                "allow", true, "entityCode", "expense", "entityDataId", "r1",
                "_wf_secret", "hidden"));
        assertNull(task(engine, instance.getId(), "auto"), "接口返回 true 时目标节点不创建待办");
        assertNotNull(task(engine, instance.getId(), "after"));
        assertEquals("auto", request.get().nodeId());
        assertEquals("自动判断节点", request.get().nodeName());
        assertEquals("expense", request.get().entityCode());
        assertEquals("r1", request.get().entityDataId());
        assertEquals(instance.getId(), request.get().processInstanceId());
        assertEquals(Boolean.TRUE, request.get().variables().get("allow"));
        assertFalse(request.get().variables().containsKey("_wf_secret"));
        assertEquals("east", request.get().extraParams().get("team"));

        request.set(null);
        var kept = engine.getRuntimeService().startProcessInstanceByKey("skip_test");
        engine.getTaskService().complete(task(engine, kept.getId(), "first").getId(),
                Map.of("allow", false));
        assertNotNull(task(engine, kept.getId(), "auto"), "接口返回 false 时正常创建待办");
        assertNull(task(engine, kept.getId(), "after"));
        assertEquals("auto", request.get().nodeId());
    }

    @Test
    void providerFailureRollsBackTaskCompletionInsteadOfSkippingOrKeeping() {
        var evaluator = new AutoSkipDecisionEvaluator(List.of(provider), json);
        ProcessEngine engine = engine(evaluator);
        engine.getRuntimeService().addEventListener(new WorkflowAutoSkipService(
                engine.getRuntimeService(), engine.getRepositoryService()));
        deploy(engine, sanitize(xml("testSkip", "{}"), evaluator));

        var instance = engine.getRuntimeService().startProcessInstanceByKey("skip_test");
        Task first = task(engine, instance.getId(), "first");
        assertThrows(RuntimeException.class, () -> engine.getTaskService()
                .complete(first.getId(), Map.of("allow", true, "fail", true)));
        assertNotNull(task(engine, instance.getId(), "first"), "异常必须回滚本次办理");
        assertNull(task(engine, instance.getId(), "auto"));
        assertNull(engine.getRuntimeService().getVariable(instance.getId(), "fail"));
        engine.getTaskService().complete(first.getId(), Map.of("allow", true));
        assertNull(task(engine, instance.getId(), "auto"));
        assertNotNull(task(engine, instance.getId(), "after"));
    }

    @Test
    void publishRejectsMissingDuplicateInvalidAndUnsupportedConfigurations() {
        var evaluator = new AutoSkipDecisionEvaluator(List.of(provider), json);
        assertThrows(IllegalArgumentException.class,
                () -> sanitize(xml("missing", "{}"), evaluator));
        assertThrows(IllegalArgumentException.class,
                () -> sanitize(xml("testSkip", "{\"bad\":true}"), evaluator));
        assertThrows(IllegalArgumentException.class,
                () -> sanitize(xml("testSkip", "[]"), evaluator));
        assertThrows(IllegalArgumentException.class,
                () -> sanitize(xml("testSkip", "{}"), new AutoSkipDecisionEvaluator(
                        List.of(provider, provider), json)));
        assertThrows(IllegalArgumentException.class,
                () -> sanitize(duplicatePropertyXml(), evaluator));
        assertThrows(IllegalArgumentException.class,
                () -> sanitize(xml("testSkip", "{}").replace(
                        "<flowable:property name=\"skipNode\" value=\"false\"/>",
                        "<flowable:property name=\"skipNode\" value=\"true\"/>"), evaluator));
        assertThrows(IllegalArgumentException.class,
                () -> sanitize(xml("testSkip", "{}").replace(
                        "<bpmn:userTask id=\"auto\" name=\"自动判断节点\">",
                        "<bpmn:userTask id=\"auto\" name=\"自动判断节点\">"
                                + "<bpmn:multiInstanceLoopCharacteristics isSequential=\"false\" "
                                + "flowable:collection=\"${approvers}\" flowable:elementVariable=\"assignee\">"
                                + "</bpmn:multiInstanceLoopCharacteristics>"),
                        evaluator));
        assertThrows(IllegalArgumentException.class,
                () -> sanitize(xml("testSkip", "{}")
                                .replace("<bpmn:userTask id=\"auto\" name=\"自动判断节点\">",
                                        "<bpmn:serviceTask id=\"auto\" name=\"自动判断节点\">")
                                .replace("</bpmn:userTask>", "</bpmn:serviceTask>"),
                        evaluator));
    }

    @Test
    void arbitraryEvaluatorExpressionWithoutNodeConfigStaysRejected() {
        String source = xmlWithoutConfig().replace(
                "<bpmn:userTask id=\"auto\" name=\"自动判断节点\"/>",
                "<bpmn:userTask id=\"auto\" name=\"自动判断节点\" "
                        + "flowable:skipExpression=\"${autoSkipDecisionEvaluator.evaluate(execution, 'auto')}\"/>");
        assertThrows(IllegalArgumentException.class,
                () -> new ProcessBpmnPublishSanitizer(json).sanitize(source, "skip_test"));
    }

    private ProcessEngine engine(AutoSkipDecisionEvaluator evaluator) {
        var configuration = (ProcessEngineConfigurationImpl) ProcessEngineConfiguration
                .createStandaloneInMemProcessEngineConfiguration();
        configuration.setExpressionManager(new ProcessExpressionManager(
                new HashMap<>(Map.of("autoSkipDecisionEvaluator", evaluator))));
        configuration.setJdbcUrl("jdbc:h2:mem:auto_skip_decision_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        configuration.setDatabaseSchemaUpdate(ProcessEngineConfiguration.DB_SCHEMA_UPDATE_TRUE);
        configuration.setAsyncExecutorActivate(false);
        currentEngine = configuration.buildProcessEngine();
        return currentEngine;
    }

    private String sanitize(String xml, AutoSkipDecisionEvaluator evaluator) {
        var sanitizer = new ProcessBpmnPublishSanitizer(json);
        ReflectionTestUtils.setField(sanitizer, "autoSkipDecisionBpmnCompiler",
                new AutoSkipDecisionBpmnCompiler(evaluator, json));
        return sanitizer.sanitize(xml, "skip_test");
    }

    private void deploy(ProcessEngine engine, String xml) {
        engine.getRepositoryService().createDeployment()
                .addString("auto-skip.bpmn20.xml", xml).deploy();
    }

    private Task task(ProcessEngine engine, String instance, String node) {
        return engine.getTaskService().createTaskQuery()
                .processInstanceId(instance).taskDefinitionKey(node).singleResult();
    }

    private String xml(String code, String params) {
        String config = ("{\"providerCode\":\"" + code + "\",\"extraParams\":" + params + "}")
                .replace("&", "&amp;").replace("\"", "&quot;");
        return """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:flowable="http://flowable.org/bpmn" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" targetNamespace="test">
                  <bpmn:process id="skip_test" isExecutable="true">
                    <bpmn:startEvent id="start"/>
                    <bpmn:userTask id="first" name="初审"/>
                    <bpmn:userTask id="auto" name="自动判断节点">
                      <bpmn:extensionElements><flowable:properties>
                        <flowable:property name="skipNode" value="false"/>
                        <flowable:property name="autoSkipDecision" value="%s"/>
                      </flowable:properties></bpmn:extensionElements>
                    </bpmn:userTask>
                    <bpmn:userTask id="after" name="后续"/>
                    <bpmn:endEvent id="end"/>
                    <bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="first"/>
                    <bpmn:sequenceFlow id="f2" sourceRef="first" targetRef="auto"/>
                    <bpmn:sequenceFlow id="f3" sourceRef="auto" targetRef="after"/>
                    <bpmn:sequenceFlow id="f4" sourceRef="after" targetRef="end"/>
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(config);
    }

    private String xmlWithoutConfig() {
        return """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:flowable="http://flowable.org/bpmn" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" targetNamespace="test">
                  <bpmn:process id="skip_test" isExecutable="true">
                    <bpmn:startEvent id="start"/>
                    <bpmn:userTask id="first" name="初审"/>
                    <bpmn:userTask id="auto" name="自动判断节点"/>
                    <bpmn:userTask id="after" name="后续"/>
                    <bpmn:endEvent id="end"/>
                    <bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="first"/>
                    <bpmn:sequenceFlow id="f2" sourceRef="first" targetRef="auto"/>
                    <bpmn:sequenceFlow id="f3" sourceRef="auto" targetRef="after"/>
                    <bpmn:sequenceFlow id="f4" sourceRef="after" targetRef="end"/>
                  </bpmn:process>
                </bpmn:definitions>
                """;
    }

    private String duplicatePropertyXml() {
        String config = "{\"providerCode\":\"testSkip\",\"extraParams\":{}}"
                .replace("\"", "&quot;");
        return xml("testSkip", "{}").replace(
                "<flowable:property name=\"skipNode\" value=\"false\"/>",
                "<flowable:property name=\"skipNode\" value=\"false\"/>"
                        + "<flowable:property name=\"autoSkipDecision\" value=\"" + config + "\"/>");
    }
}
