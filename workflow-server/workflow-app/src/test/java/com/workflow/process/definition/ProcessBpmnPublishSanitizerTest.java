package com.workflow.process.definition;

import com.workflow.process.definition.application.ProcessBpmnPublishSanitizer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.process.assignment.application.PersonResolverRuntimeService;
import com.workflow.process.engine.infrastructure.flowable.ConfiguredTaskPropertyReader;
import com.workflow.process.sla.calendar.application.WorkCalendarService;
import com.workflow.process.sla.policy.application.TaskSlaPolicyService;
import com.workflow.process.sla.policy.application.model.TaskSlaPolicySnapshot;
import com.workflow.process.sla.runtime.application.TaskSlaCustomActionService;
import org.flowable.bpmn.converter.BpmnXMLConverter;
import org.flowable.bpmn.model.BoundaryEvent;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.CallActivity;
import org.flowable.bpmn.model.ServiceTask;
import org.flowable.bpmn.model.UserTask;
import org.flowable.validation.ProcessValidatorFactory;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流程 BPMN 发布清洗器单元测试。
 *
 * <p>被测对象为 {@link ProcessBpmnPublishSanitizer}，验证发布时将 Camunda 命名空间
 * 转换为 Flowable、将草稿流程 Key 替换为运行时 Key、将配置化节点转换为可执行运行时节点，
 * 以及对不完整配置节点的拒绝逻辑。</p>
 */
class ProcessBpmnPublishSanitizerTest {

    @Test
    void freezesActionsPerNodeAndCopiesMissingLegacyActionsOnlyOnce() throws Exception {
        ObjectMapper json = new ObjectMapper();
        TaskSlaPolicyService policies = mock(TaskSlaPolicyService.class);
        var oldAction = new TaskSlaPolicySnapshot.EscalationStep("legacy", "旧策略提醒", "COMPLETION",
                "AT_DUE", 0, null, 1, "NOTIFY", null, "{}", "{}", 0);
        when(policies.publishedSnapshot("standard")).thenReturn(new TaskSlaPolicySnapshot(
                "standard", "标准计时", 1, null, 240, "NATURAL_TIME", "NATURAL_TIME",
                true, true, null, List.of(oldAction)));
        var sanitizer = new ProcessBpmnPublishSanitizer(json, policies, mock(WorkCalendarService.class));
        var legacy = Map.of("enabled", true, "policyCode", "standard");
        var timerOnly = Map.of("enabled", true, "policyCode", "standard", "escalationSteps", List.of());
        var local = Map.of("enabled", true, "policyCode", "standard", "escalationSteps", List.of(Map.of(
                "stepName", "知会负责人", "actionType", "ADD_CC", "metricType", "COMPLETION",
                "triggerType", "AFTER_DUE", "offsetMinutes", 30, "recipientConfigJson", "{\"userIds\":[\"reviewer\"]}")));
        String xml = wrap(slaTask("legacy", json.writeValueAsString(legacy))
                + slaTask("timer", json.writeValueAsString(timerOnly)) + slaTask("local", json.writeValueAsString(local)));

        String design = sanitizer.materializeLegacySlaActions(xml);
        assertEquals(design, sanitizer.materializeLegacySlaActions(design));
        BpmnModel runtime = parse(sanitizer.sanitize(design, "runtime_process"));
        var legacySnapshot = json.readTree(ConfiguredTaskPropertyReader.read(
                runtime.getFlowElement("legacy"), "slaConfig")).path("policySnapshot");
        var timerSnapshot = json.readTree(ConfiguredTaskPropertyReader.read(
                runtime.getFlowElement("timer"), "slaConfig")).path("policySnapshot");
        var localSnapshot = json.readTree(ConfiguredTaskPropertyReader.read(
                runtime.getFlowElement("local"), "slaConfig")).path("policySnapshot");
        assertEquals("旧策略提醒", legacySnapshot.path("escalationSteps").path(0).path("stepName").asText());
        assertEquals(0, timerSnapshot.path("escalationSteps").size());
        assertEquals(240, localSnapshot.path("completionTargetMinutes").asInt());
        assertEquals("ADD_CC", localSnapshot.path("escalationSteps").path(0).path("actionType").asText());
        assertEquals(30, localSnapshot.path("escalationSteps").path(0).path("offsetMinutes").asInt());
    }

    @Test
    void publishesCustomSlaBindingsIndependentlyForNodesSharingAPolicy() throws Exception {
        ObjectMapper json = new ObjectMapper();
        var policies = mock(TaskSlaPolicyService.class);
        when(policies.publishedSnapshot("standard")).thenReturn(new TaskSlaPolicySnapshot(
                "standard", "标准计时", 1, null, 240, "NATURAL_TIME", "NATURAL_TIME",
                true, true, null, List.of()));
        var sanitizer = new ProcessBpmnPublishSanitizer(json, policies, mock(WorkCalendarService.class));
        var customActions = mock(TaskSlaCustomActionService.class);
        ReflectionTestUtils.setField(sanitizer, "taskSlaCustomActionService", customActions);
        String draft = "{\"handlerCode\":\"handler\",\"extraParams\":{\"status\":\"ESCALATED\"}}";
        String published = "{\"handlerName\":\"handler\",\"extraParams\":{\"status\":\"ESCALATED\"}}";
        when(customActions.compile("config-101", (ObjectNode) json.readTree(draft))).thenReturn(published);
        var withAction = Map.of("enabled", true, "policyCode", "standard", "escalationSteps",
                List.of(slaStep("CUSTOM_ACTION", "{}", draft)));
        var timerOnly = Map.of("enabled", true, "policyCode", "standard", "escalationSteps", List.of());
        String raw = wrap(slaTask("review", json.writeValueAsString(withAction))
                + slaTask("confirm", json.writeValueAsString(timerOnly)));

        BpmnModel model = parse(sanitizer.sanitize(raw, "runtime_process", "config-101"));
        var review = json.readTree(ConfiguredTaskPropertyReader.read(model.getFlowElement("review"), "slaConfig"));
        var confirm = json.readTree(ConfiguredTaskPropertyReader.read(model.getFlowElement("confirm"), "slaConfig"));
        var step = review.path("policySnapshot").path("escalationSteps").get(0);
        assertEquals("CUSTOM_ACTION", step.path("actionType").asText());
        assertEquals(published, step.path("targetConfigJson").asText());
        assertEquals(0, confirm.path("policySnapshot").path("escalationSteps").size());
    }

    @Test
    void validatesSlaTargetResolversAgainstTheActionBeforePublishing() throws Exception {
        ObjectMapper json = new ObjectMapper();
        var policies = mock(TaskSlaPolicyService.class);
        when(policies.publishedSnapshot("standard")).thenReturn(new TaskSlaPolicySnapshot(
                "standard", "标准计时", 1, null, 240, "NATURAL_TIME", "NATURAL_TIME",
                true, true, null, List.of()));
        var sanitizer = new ProcessBpmnPublishSanitizer(json, policies, mock(WorkCalendarService.class));
        var resolvers = mock(PersonResolverRuntimeService.class);
        ReflectionTestUtils.setField(sanitizer, "personResolverRuntimeService", resolvers);
        String target = """
                {"personResolver":{"resolverCode":"onCall","extraParams":{"team":"east"}}}
                """.trim();
        var config = Map.of("enabled", true, "policyCode", "standard", "escalationSteps", List.of(
                slaStep("TRANSFER", "{}", target), slaStep("ADD_SIGN", "{}", target)));
        String raw = wrap(slaTask("review", json.writeValueAsString(config)));

        BpmnModel model = parse(sanitizer.sanitize(raw, "runtime_process", "config-101"));
        verify(resolvers).requireConfigured("onCall", PersonResolveUsage.SLA_TRANSFER);
        verify(resolvers).requireConfigured("onCall", PersonResolveUsage.SLA_ADD_SIGN);
        var snapshot = json.readTree(ConfiguredTaskPropertyReader.read(model.getFlowElement("review"), "slaConfig"));
        var steps = snapshot.path("policySnapshot").path("escalationSteps");
        assertEquals(target, steps.path(0).path("targetConfigJson").asText());
        assertEquals(target, steps.path(1).path("targetConfigJson").asText());
        doThrow(new IllegalArgumentException("未声明用途"))
                .when(resolvers).requireConfigured("onCall", PersonResolveUsage.SLA_ADD_SIGN);
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitize(raw, "runtime_process", "config-101"));
    }

    @Test
    void removesRetiredManagerSourcesFromDraftAndPublishedSlaActions() throws Exception {
        ObjectMapper json = new ObjectMapper();
        TaskSlaPolicyService policies = mock(TaskSlaPolicyService.class);
        when(policies.publishedSnapshot("standard")).thenReturn(new TaskSlaPolicySnapshot(
                "standard", "标准计时", 1, null, 240, "NATURAL_TIME", "NATURAL_TIME",
                true, true, null, List.of()));
        var sanitizer = new ProcessBpmnPublishSanitizer(json, policies, mock(WorkCalendarService.class));
        var config = Map.of("enabled", true, "policyCode", "standard", "escalationSteps", List.of(
                slaStep("NOTIFY_MANAGER", "{}", "{}"),
                slaStep("ADD_CC", "{\"includeManager\":true}", "{}"),
                slaStep("NOTIFY", "{\"includeManager\":true,\"userIds\":[\"picked\"]}", "{}"),
                slaStep("TRANSFER", "{}", "{\"targetType\":\"MANAGER\"}"),
                slaStep("TRANSFER", "{}", "{\"targetType\":\"MANAGER\",\"userId\":\"picked\"}"),
                slaStep("ADD_SIGN", "{}", "{\"targetType\":\"MANAGER\"}"),
                slaStep("ADD_SIGN", "{}", "{\"targetType\":\"MANAGER\",\"userIds\":[\"picked\"],\"type\":\"BEFORE\"}")));
        String raw = wrap(slaTask("local", json.writeValueAsString(config)));

        String designXml = sanitizer.materializeLegacySlaActions(raw);
        var design = json.readTree(ConfiguredTaskPropertyReader.read(parse(designXml).getFlowElement("local"), "slaConfig"));
        assertEquals(3, design.path("escalationSteps").size());
        assertEquals(designXml, sanitizer.materializeLegacySlaActions(designXml));

        var runtime = json.readTree(ConfiguredTaskPropertyReader.read(
                parse(sanitizer.sanitize(raw, "runtime_process")).getFlowElement("local"), "slaConfig"));
        var steps = runtime.path("policySnapshot").path("escalationSteps");
        assertEquals(3, steps.size());
        assertEquals(json.readTree("{\"userIds\":[\"picked\"]}"), json.readTree(steps.get(0).path("recipientConfigJson").asText()));
        assertEquals(json.readTree("{\"userId\":\"picked\"}"), json.readTree(steps.get(1).path("targetConfigJson").asText()));
        assertEquals(json.readTree("{\"userIds\":[\"picked\"],\"type\":\"BEFORE\"}"),
                json.readTree(steps.get(2).path("targetConfigJson").asText()));
    }

    private Map<String, Object> slaStep(String action, String recipient, String target) {
        return Map.of("stepName", action, "actionType", action, "metricType", "COMPLETION",
                "triggerType", "AT_DUE", "recipientConfigJson", recipient, "targetConfigJson", target);
    }

    private String slaTask(String id, String config) {
        return """
                <bpmn:userTask id="%s">
                  <bpmn:extensionElements><flowable:properties>
                    <flowable:property name="slaConfig" value="%s"/>
                  </flowable:properties></bpmn:extensionElements>
                </bpmn:userTask>
                """.formatted(id, config.replace("&", "&amp;").replace("\"", "&quot;"));
    }

    @Test
    void validatesSequentialHandlingBeforeDeploying() {
        var sanitizer = new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = wrap("""
                <bpmn:userTask id="review" flowable:assignee="${assignee}">
                  <bpmn:extensionElements><flowable:properties>
                    <flowable:property name="assigneeConfig"
                      value="{&quot;assignmentConfigVersion&quot;:2,&quot;handlingMode&quot;:&quot;SEQUENTIAL&quot;,
                       &quot;assigneeType&quot;:&quot;user&quot;,&quot;candidateUsers&quot;:&quot;alice,bob&quot;,
                       &quot;multiInstanceDecision&quot;:&quot;countersign&quot;,&quot;multiInstanceCompletionRate&quot;:100,
                       &quot;multiInstanceNeedAllApprovers&quot;:false}"/>
                  </flowable:properties></bpmn:extensionElements>
                  <bpmn:multiInstanceLoopCharacteristics isSequential="true"
                      flowable:collection="${_wfMultiInstanceUsers_review}" flowable:elementVariable="assignee">
                    <bpmn:completionCondition>${_wf_mi_approved_count_review * 100 &gt;= nrOfInstances * 100
                        || (_wf_mi_approved_count_review + nrOfInstances - nrOfCompletedInstances) * 100 &lt; nrOfInstances * 100}</bpmn:completionCondition>
                  </bpmn:multiInstanceLoopCharacteristics>
                </bpmn:userTask>
                """);
        UserTask task = (UserTask) parse(sanitizer.sanitize(input, "runtime_process"))
                .getMainProcess().getFlowElement("review");
        assertTrue(task.getLoopCharacteristics().isSequential());
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitize(
                input.replace("isSequential=\"true\"", "isSequential=\"false\""), "runtime_process"));
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitize(
                input.replace("&quot;multiInstanceNeedAllApprovers&quot;:false",
                        "&quot;multiInstanceNeedAllApprovers&quot;:true"), "runtime_process"));
    }

    /** 发布净化必须为未重新保存的历史草稿兜底，禁止异步属性进入部署 XML。 */
    @Test
    void sanitizeForcesHistoricalAsyncDraftToSynchronousExecution() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = wrap("""
                <bpmn:userTask id="review" name="审批"
                    flowable:async="true"
                    flowable:asyncBefore="true"
                    flowable:asyncAfter="true"
                    flowable:asyncLeave="true"
                    flowable:exclusive="false"
                    flowable:asyncLeaveExclusive="false"
                    flowable:assignee="admin" />
                """);

        String result = sanitizer.sanitize(input, "runtime_process");
        UserTask task = (UserTask) parse(result)
                .getMainProcess()
                .getFlowElement("review");

        assertFalse(task.isAsynchronous());
        assertFalse(task.isAsynchronousLeave());
        assertTrue(task.isExclusive());
        assertTrue(task.isAsynchronousLeaveExclusive());
        assertEquals("admin", task.getAssignee());
        assertFalse(result.contains("flowable:async="));
        assertFalse(result.contains("flowable:asyncBefore="));
        assertFalse(result.contains("flowable:asyncAfter="));
        assertFalse(result.contains("flowable:asyncLeave="));
        assertFalse(result.contains("flowable:exclusive="));
        assertFalse(result.contains("flowable:asyncLeaveExclusive="));
    }

    @Test
    void legacyAlwaysSkipOverridesResidualConditionWithNativeTrueExpression() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = wrap("""
                <bpmn:userTask id="always-review"
                    flowable:skipExpression="${amount &gt; 100}">
                  <bpmn:extensionElements>
                    <flowable:properties>
                      <flowable:property name="skipNode" value="true" />
                    </flowable:properties>
                  </bpmn:extensionElements>
                </bpmn:userTask>
                """);

        String result = sanitizer.sanitize(input, "runtime_process");
        UserTask task = (UserTask) parse(result)
                .getMainProcess()
                .getFlowElement("always-review");

        assertEquals("${true}", task.getSkipExpression());
        assertFalse(result.contains("${skipNodeEnabled}"));
        assertFalse(result.contains("${amount &gt; 100}"));
    }

    @Test
    void conditionalSkipExpressionIsPreservedWhenMarkerIsFalse() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = wrap("""
                <bpmn:userTask id="conditional-review"
                    flowable:skipExpression="${amount &gt; 100}">
                  <bpmn:extensionElements>
                    <flowable:properties>
                      <flowable:property name="skipNode" value="false" />
                    </flowable:properties>
                  </bpmn:extensionElements>
                </bpmn:userTask>
                """);

        String result = sanitizer.sanitize(input, "runtime_process");
        UserTask task = (UserTask) parse(result)
                .getMainProcess()
                .getFlowElement("conditional-review");

        assertEquals("${amount > 100}", task.getSkipExpression());
    }

    @Test
    void reservedMultiInstanceVariablesCannotReachDeployment() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String maliciousElementVariable = wrap("""
                <bpmn:userTask id="reserved-element-variable">
                  <bpmn:multiInstanceLoopCharacteristics
                    flowable:collection="reviewers"
                    flowable:elementVariable="_ACTIVITI_SKIP_EXPRESSION_ENABLED" />
                </bpmn:userTask>
                """);
        String maliciousCollection = wrap("""
                <bpmn:userTask id="reserved-collection">
                  <bpmn:multiInstanceLoopCharacteristics
                    flowable:collection="${_FLOWABLE_SKIP_EXPRESSION_ENABLED}"
                    flowable:elementVariable="reviewer" />
                </bpmn:userTask>
                """);

        IllegalArgumentException elementError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        maliciousElementVariable, "runtime_process"));
        IllegalArgumentException collectionError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        maliciousCollection, "runtime_process"));

        assertTrue(elementError.getMessage().contains(
                "elementVariable 不能覆盖平台保留流程变量"));
        assertTrue(collectionError.getMessage().contains(
                "collection 不能覆盖平台保留流程变量"));
    }

    @Test
    void unprefixedAlwaysSkipTaskIsNormalizedToNativeTrueExpression() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = """
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn"
                    targetNamespace="http://workflow.test/process">
                  <process id="draft_process" isExecutable="true">
                    <userTask id="unprefixed-review">
                      <extensionElements>
                        <flowable:properties>
                          <flowable:property value="true" name="skipNode" />
                        </flowable:properties>
                      </extensionElements>
                    </userTask>
                  </process>
                </definitions>
                """;

        String result = sanitizer.sanitize(input, "runtime_process");
        UserTask task = (UserTask) parse(result)
                .getMainProcess()
                .getFlowElement("unprefixed-review");

        assertEquals("${true}", task.getSkipExpression());
    }

    @Test
    void alternateBpmnNamespacePrefixUsesTheSameSanitizationPath() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = """
                <bpmn2:definitions
                    xmlns:bpmn2="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn"
                    targetNamespace="http://workflow.test/process">
                  <bpmn2:process id="draft_process" isExecutable="true">
                    <bpmn2:userTask id="bpmn2-review">
                      <bpmn2:extensionElements>
                        <flowable:properties>
                          <flowable:property name="skipNode" value="true" />
                        </flowable:properties>
                      </bpmn2:extensionElements>
                    </bpmn2:userTask>
                  </bpmn2:process>
                </bpmn2:definitions>
                """;

        String result = sanitizer.sanitize(input, "runtime_process");
        UserTask task = (UserTask) parse(result)
                .getMainProcess()
                .getFlowElement("bpmn2-review");

        assertEquals("${true}", task.getSkipExpression());
        assertTrue(result.contains("<bpmn:userTask"));
        assertFalse(result.contains("<bpmn2:userTask"));
    }

    @Test
    void occupiedCanonicalBpmnPrefixIsRejectedWithoutChangingItsNamespace() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = """
                <bpmn2:definitions
                    xmlns:bpmn2="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:bpmn="urn:workflow:custom-extension"
                    xmlns:flowable="http://flowable.org/bpmn"
                    targetNamespace="http://workflow.test/process">
                  <bpmn2:process id="draft_process" isExecutable="true">
                    <bpmn2:userTask id="review" bpmn:marker="keep"
                        flowable:assignee="admin" />
                  </bpmn2:process>
                </bpmn2:definitions>
                """;

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(input, "runtime_process"));

        assertTrue(exception.getMessage().startsWith(
                "BPMN_PREFIX_CONFLICT:"));
    }

    @Test
    void rejectsUserControlledExecutableExtensions() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());

        assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:serviceTask id=\"unsafe\" "
                                + "flowable:delegateExpression=\"${customBean}\" />"),
                        "runtime_process"));
        assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:serviceTask id=\"unsafe\" "
                                + "flowable:class=\"com.example.CustomDelegate\" />"),
                        "runtime_process"));
        assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:sequenceFlow id=\"unsafe\">"
                                + "<bpmn:conditionExpression>"
                                + "${demoExpressionService.execute('x')}"
                                + "</bpmn:conditionExpression>"
                                + "</bpmn:sequenceFlow>"),
                        "runtime_process"));
        assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:userTask id=\"unsafe-skip\" "
                                + "flowable:skipExpression=\"${demoExpressionService.execute('x')}\" />"),
                        "runtime_process"));
        assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:userTask id=\"unsafe-assignment\" "
                                + "flowable:skipExpression=\"${foo = true}\" />"),
                        "runtime_process"));
        assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:userTask id=\"unsafe-lambda\" "
                                + "flowable:skipExpression=\"${(x-&gt;x)(true)}\" />"),
                        "runtime_process"));
    }

    /**
     * 清洗时应将 Camunda 属性转换为 Flowable 属性并使用运行时流程 Key。
     *
     * <p>场景：输入含 camunda:assignee 的草稿 BPMN，断言输出含 flowable:assignee、
     * 流程 ID 替换为 expense_flow，且不再包含 camunda: 命名空间。</p>
     */
    @Test
    void sanitizeConvertsCamundaAttributesAndUsesProcessKey() {
        ProcessBpmnPublishSanitizer sanitizer = new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:camunda="http://camunda.org/schema/1.0/bpmn"
                    xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI">
                  <bpmn:process id="draft_process">
                    <bpmn:userTask id="task-1" name="审批" camunda:assignee="admin" />
                  </bpmn:process>
                  <bpmndi:BPMNPlane id="plane-1" bpmnElement="draft_process" />
                </bpmn:definitions>
                """;

        String result = sanitizer.sanitize(input, "expense_flow");

        assertTrue(result.contains("<bpmn:process id=\"expense_flow\""));
        assertTrue(result.contains("flowable:assignee=\"admin\""));
        assertTrue(result.contains("xmlns:flowable=\"http://flowable.org/bpmn\""));
        assertTrue(result.contains("bpmnElement=\"expense_flow\""));
        assertFalse(result.contains("camunda:"));
    }

    /**
     * 单池协作图发布时应同步 participant.processRef，但保留指向 collaboration 的画布平面。
     */
    @Test
    void sanitizeKeepsCollaborationPlaneAndSynchronizesParticipantProcessRef() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
                    xmlns:flowable="http://flowable.org/bpmn"
                    targetNamespace="http://workflow.test/process">
                  <bpmn:collaboration id="Collaboration_01mvdtz">
                    <bpmn:participant id="Participant_1" processRef="Process_1" />
                  </bpmn:collaboration>
                  <bpmn:process id="Process_1" isExecutable="true">
                    <bpmn:startEvent id="Start_1" />
                    <bpmn:endEvent id="End_1" />
                    <bpmn:sequenceFlow id="Flow_1" sourceRef="Start_1" targetRef="End_1" />
                  </bpmn:process>
                  <bpmndi:BPMNDiagram id="Diagram_1">
                    <bpmndi:BPMNPlane id="Plane_1" bpmnElement="Collaboration_01mvdtz" />
                  </bpmndi:BPMNDiagram>
                </bpmn:definitions>
                """;

        String result = sanitizer.sanitize(
                input, "component_palette_test_20260824_codex");

        assertTrue(result.contains(
                "<bpmn:process id=\"component_palette_test_20260824_codex\""));
        assertTrue(result.contains(
                "processRef=\"component_palette_test_20260824_codex\""));
        assertTrue(result.contains(
                "bpmnElement=\"Collaboration_01mvdtz\""));
        assertFalse(result.contains(
                "bpmnElement=\"component_palette_test_20260824_codex\""));

        BpmnModel model = parse(result);
        assertEquals(1, model.getPools().size());
        assertEquals(
                "component_palette_test_20260824_codex",
                model.getPools().get(0).getProcessRef());
    }

    @Test
    void sanitizeRenamesQualifiedProcessReferencesWithoutDroppingPrefix() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = """
                <bpmn:definitions
                    xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
                    xmlns:dc="http://www.omg.org/spec/DD/20100524/DC"
                    xmlns:di="http://www.omg.org/spec/DD/20100524/DI"
                    xmlns:tns="http://workflow.test/process"
                    xmlns:flowable="http://flowable.org/bpmn"
                    targetNamespace="http://workflow.test/process">
                  <bpmn:collaboration id="Collaboration_1">
                    <bpmn:participant id="Participant_1"
                        processRef="tns:DraftProcess" />
                  </bpmn:collaboration>
                  <bpmn:process id="DraftProcess" isExecutable="true">
                    <bpmn:startEvent id="Start_1" />
                    <bpmn:userTask id="Review_1" flowable:assignee="admin" />
                    <bpmn:endEvent id="End_1" />
                    <bpmn:sequenceFlow id="Flow_1"
                        sourceRef="Start_1" targetRef="Review_1" />
                    <bpmn:sequenceFlow id="Flow_2"
                        sourceRef="Review_1" targetRef="End_1" />
                  </bpmn:process>
                  <bpmndi:BPMNDiagram id="Diagram_1">
                    <bpmndi:BPMNPlane id="Plane_1"
                        bpmnElement="tns:DraftProcess">
                      <bpmndi:BPMNShape id="Shape_Review"
                          bpmnElement="tns:Review_1">
                        <dc:Bounds x="0" y="0" width="100" height="80" />
                      </bpmndi:BPMNShape>
                    </bpmndi:BPMNPlane>
                  </bpmndi:BPMNDiagram>
                </bpmn:definitions>
                """;

        String result = sanitizer.sanitize(input, "runtime_process");

        assertTrue(result.contains(
                "processRef=\"tns:runtime_process\""));
        assertTrue(result.contains(
                "bpmnElement=\"tns:runtime_process\""));
        assertTrue(result.contains("bpmnElement=\"tns:Review_1\""));
        assertTrue(result.contains(
                "xmlns:tns=\"http://workflow.test/process\""));
    }

    /**
     * 多池协作图只改写唯一可执行主流程；外部参与者的非执行流程 ID 与引用保持不变。
     */
    @Test
    void sanitizeOnlyRenamesUniqueExecutableProcessInCollaboration() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
                    xmlns:flowable="http://flowable.org/bpmn"
                    targetNamespace="http://workflow.test/process">
                  <bpmn:collaboration id="Collaboration_1">
                    <bpmn:participant id="ExternalParticipant" processRef="ExternalProcess" />
                    <bpmn:participant id="ManagedParticipant" processRef="ManagedDraft" />
                  </bpmn:collaboration>
                  <bpmn:process id="ExternalProcess" isExecutable="false" />
                  <bpmn:process id="ManagedDraft" isExecutable="true">
                    <bpmn:startEvent id="Start_1" />
                    <bpmn:endEvent id="End_1" />
                    <bpmn:sequenceFlow id="Flow_1" sourceRef="Start_1" targetRef="End_1" />
                  </bpmn:process>
                  <bpmndi:BPMNDiagram id="Diagram_1">
                    <bpmndi:BPMNPlane id="Plane_1" bpmnElement="Collaboration_1" />
                  </bpmndi:BPMNDiagram>
                </bpmn:definitions>
                """;

        String result = sanitizer.sanitize(input, "managed_process");

        assertTrue(result.contains(
                "<bpmn:process id=\"ExternalProcess\" isExecutable=\"false\""));
        assertTrue(result.contains(
                "processRef=\"ExternalProcess\""));
        assertTrue(result.contains(
                "<bpmn:process id=\"managed_process\" isExecutable=\"true\""));
        assertTrue(result.contains(
                "processRef=\"managed_process\""));
        assertTrue(result.contains("bpmnElement=\"Collaboration_1\""));
    }

    /** 多流程协作图存在多个可执行流程时必须在部署前稳定阻断。 */
    @Test
    void sanitizeRejectsCollaborationWithMultipleExecutableProcesses() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn"
                    targetNamespace="http://workflow.test/process">
                  <bpmn:process id="Process_1" isExecutable="true" />
                  <bpmn:process id="Process_2" isExecutable="true" />
                </bpmn:definitions>
                """;

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(input, "managed_process"));

        assertTrue(exception.getMessage().startsWith(
                "BPMN_EXECUTABLE_PROCESS_AMBIGUOUS:"));
    }

    /** 未命名数据对象必须在 Flowable 部署前返回稳定阻断码。 */
    @Test
    void sanitizeRejectsUnnamedDataObjectBeforeDeployment() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = wrap("""
                <bpmn:dataObject id="DataObject_1lgzvmb" />
                <bpmn:dataObjectReference id="DataObjectReference_1"
                    dataObjectRef="DataObject_1lgzvmb" />
                """);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(input, "managed_process"));

        assertTrue(exception.getMessage().startsWith(
                "BPMN_DATA_OBJECT_NAME_MISSING:"));
        assertTrue(exception.getMessage().contains(
                "element=DataObjectReference_1"));
    }

    /** 画布引用已有名称时，应同步到底层 dataObject 以满足 Flowable 校验。 */
    @Test
    void sanitizeCopiesReferenceNameToRuntimeDataObject() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = wrap("""
                <bpmn:dataObject id="DataObject_1" />
                <bpmn:dataObjectReference id="DataObjectReference_1"
                    name="申请数据" dataObjectRef="DataObject_1" />
                """);

        String result = sanitizer.sanitize(input, "managed_process");

        assertTrue(result.contains(
                "<bpmn:dataObject id=\"DataObject_1\" name=\"申请数据\""));
        BpmnModel model = parse(result);
        assertEquals(
                "申请数据",
                model.getMainProcess().getDataObjects().get(0).getName());
        assertTrue(new ProcessValidatorFactory()
                .createDefaultProcessValidator()
                .validate(model)
                .stream()
                .noneMatch(error ->
                        "flowable-data-object-missing-name".equals(
                                error.getProblem())));
    }

    /**
     * 清洗时应将配置化节点转换为可执行运行时 BPMN 节点。
     *
     * <p>场景：REST 服务任务、发送任务、业务规则任务、调用子流程均携带配置 JSON，
     * 断言输出中 send/rule 被转为 serviceTask，callActivity 含输入输出参数与 businessKey，
     * 且解析后的 BpmnModel 类型正确。</p>
     */
    @Test
    void sanitizeTurnsConfiguredNodesIntoExecutableRuntimeBpmn() {
        ProcessBpmnPublishSanitizer sanitizer = new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = wrap("""
                <bpmn:startEvent id="start" />
                <bpmn:serviceTask id="rest">
                  %s
                </bpmn:serviceTask>
                <bpmn:sendTask id="send">
                  %s
                </bpmn:sendTask>
                <bpmn:businessRuleTask id="rule">
                  %s
                </bpmn:businessRuleTask>
                <bpmn:callActivity id="call">
                  %s
                </bpmn:callActivity>
                <bpmn:endEvent id="end" />
                """.formatted(
                properties(
                        property("restConfig", """
                                {"method":"POST","url":"http://localhost:8080/api/demo/hello","contentType":"application/json"}
                                """),
                        property("serviceResultVariable", "restResult")),
                properties(property("sendConfig", """
                        {"channels":["message"],"to":"admin","subject":"测试","content":"内容","templateKey":"PROCESS_SUBMIT"}
                        """)),
                properties(property("ruleConfig", """
                        {"decisionRef":"approvalDecision","inputVariables":"{\\"amount\\":\\"${amount}\\"}","resultVariable":"decisionResult","mapDecisionResult":true}
                        """)),
                properties(property("callConfig", """
                        {"calledElement":"child_process","callActivityType":"bpmn","inputParameters":"{\\"childAmount\\":\\"${amount}\\"}","outputParameters":"{\\"result\\":\\"${childResult}\\"}","businessKey":"${businessKey}"}
                        """))));

        String result = sanitizer.sanitize(input, "runtime_process");

        assertTrue(result.contains("id=\"rest\" flowable:delegateExpression=\"${restServiceTaskDelegate}\""));
        assertTrue(result.contains("flowable:resultVariableName=\"restResult\""));
        assertTrue(result.contains("<bpmn:serviceTask id=\"send\""));
        assertTrue(result.contains("flowable:delegateExpression=\"${configuredSendTaskDelegate}\""));
        assertFalse(result.contains("<bpmn:sendTask"));
        assertTrue(result.contains("<bpmn:serviceTask id=\"rule\""));
        assertTrue(result.contains("flowable:delegateExpression=\"${configuredDmnTaskDelegate}\""));
        assertFalse(result.contains("<bpmn:businessRuleTask"));
        assertTrue(result.contains("calledElement=\"child_process\""));
        assertTrue(result.contains("flowable:businessKey=\"${businessKey}\""));
        assertTrue(result.contains("<flowable:in sourceExpression=\"${amount}\" target=\"childAmount\" />"));
        assertTrue(result.contains("<flowable:out sourceExpression=\"${childResult}\" target=\"result\" />"));
        BpmnModel model = new BpmnXMLConverter().convertToBpmnModel(
                () -> new ByteArrayInputStream(result.getBytes(StandardCharsets.UTF_8)),
                true,
                false);
        assertTrue(model.getFlowElement("send") instanceof ServiceTask);
        assertTrue(model.getFlowElement("rule") instanceof ServiceTask);
        assertTrue(model.getFlowElement("call") instanceof CallActivity);
        assertEquals("child_process", ((CallActivity) model.getFlowElement("call")).getCalledElement());
    }

    @Test
    void sanitizeRejectsLegacyCaseCallBeforeDeployment() {
        var sanitizer = new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String xml = wrap("<bpmn:callActivity id=\"legacy_case\">"
                + properties(property("callConfig", "{\"calledElement\":\"old_case\",\"callActivityType\":\"cmmn\"}"))
                + "</bpmn:callActivity>");

        var error = assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitize(xml, "runtime_process"));
        assertTrue(error.getMessage().contains("仅支持 BPMN 子流程"));
        assertTrue(error.getMessage().contains("legacy_case"));
    }

    /**
     * 清洗时应在部署前拒绝配置不完整的节点。
     *
     * <p>场景：发送任务缺少接收人、调用子流程缺少 calledElement，
     * 断言分别抛出 IllegalArgumentException 且消息含"接收人"和"子流程Key"。</p>
     */
    @Test
    void sanitizeRejectsIncompleteConfiguredNodesBeforeDeployment() {
        ProcessBpmnPublishSanitizer sanitizer = new ProcessBpmnPublishSanitizer(new ObjectMapper());

        IllegalArgumentException sendError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:sendTask id=\"send\">"
                                + properties(property("sendConfig", "{\"channels\":[\"message\"],\"to\":\"\"}"))
                                + "</bpmn:sendTask>"),
                        "runtime_process"));
        assertTrue(sendError.getMessage().contains("接收人"));

        IllegalArgumentException unsupportedChannelError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:sendTask id=\"send\">"
                                + properties(property(
                                        "sendConfig",
                                        "{\"channels\":[\"email\"],"
                                                + "\"to\":\"admin\"}"))
                                + "</bpmn:sendTask>"),
                        "runtime_process"));
        assertTrue(unsupportedChannelError.getMessage().contains("仅支持站内信"));

        IllegalArgumentException callError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:callActivity id=\"call\">"
                                + properties(property("callConfig", "{\"calledElement\":\"\"}"))
                                + "</bpmn:callActivity>"),
                        "runtime_process"));
        assertTrue(callError.getMessage().contains("子流程Key"));

        IllegalArgumentException restError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:serviceTask id=\"rest\">"
                                + properties(property("restConfig", "{\"method\":\"GET\",\"url\":\"\"}"))
                                + "</bpmn:serviceTask>"),
                        "runtime_process"));
        assertTrue(restError.getMessage().contains("请求URL"));

        IllegalArgumentException scriptError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:scriptTask id=\"script\">"
                                + properties(property(
                                        "scriptConfig",
                                        "{\"scriptFormat\":\"javascript\",\"script\":\"\"}"))
                                + "</bpmn:scriptTask>"),
                        "runtime_process"));
        assertTrue(scriptError.getMessage().contains("SCRIPT_TASK_DISABLED"));

        IllegalArgumentException unsupportedScriptError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:scriptTask id=\"script\">"
                                + properties(property(
                                        "scriptConfig",
                                        "{\"scriptFormat\":\"javascript\","
                                                + "\"script\":\"1 + 1\"}"))
                                + "</bpmn:scriptTask>"),
                        "runtime_process"));
        assertTrue(unsupportedScriptError.getMessage().contains(
                "SCRIPT_TASK_DISABLED"));
    }

    @Test
    void sanitizeRejectsUnsupportedRestContentTypeAndInvalidJsonBody() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());

        IllegalArgumentException contentTypeError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:serviceTask id=\"rest\">"
                                + properties(property(
                                        "restConfig",
                                        "{\"method\":\"POST\","
                                                + "\"url\":\"http://localhost:8080/api/demo\","
                                                + "\"contentType\":\"text/xml\"}"))
                                + "</bpmn:serviceTask>"),
                        "runtime_process"));
        assertTrue(contentTypeError.getMessage().contains(
                "application/json"));

        IllegalArgumentException bodyError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:serviceTask id=\"rest\">"
                                + properties(property(
                                        "restConfig",
                                        "{\"method\":\"POST\","
                                                + "\"url\":\"http://localhost:8080/api/demo\","
                                                + "\"contentType\":\"application/json\","
                                                + "\"body\":\"\\\"text\\\"\"}"))
                                + "</bpmn:serviceTask>"),
                        "runtime_process"));
        assertTrue(bodyError.getMessage().contains("JSON 对象或数组"));
    }

    /**
     * 显式知会不能覆盖服务或发送任务的主实现，纯知会节点则直接使用知会代理。
     */
    @Test
    void sanitizeAddsCcListenerWithoutReplacingPrimaryTaskImplementation() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String ccConfig = """
                {"enabled":true,"timings":["EXPLICIT"],"channels":["IN_APP"],
                 "recipientRules":[{"type":"USER","values":["admin"]}]}
                """;
        String input = wrap("""
                <bpmn:serviceTask id="rest">
                  %s
                </bpmn:serviceTask>
                <bpmn:sendTask id="send">
                  %s
                </bpmn:sendTask>
                <bpmn:serviceTask id="cc-only">
                  %s
                </bpmn:serviceTask>
                """.formatted(
                properties(
                        property("restConfig", "{\"method\":\"GET\",\"url\":\"http://localhost/test\"}"),
                        property("ccConfig", ccConfig)),
                properties(
                        property("sendConfig", "{\"channels\":[\"message\"],\"to\":\"admin\"}"),
                        property("ccConfig", ccConfig)),
                properties(property("ccConfig", ccConfig))));

        String result = sanitizer.sanitize(input, "runtime_process");

        assertTrue(result.contains(
                "id=\"rest\" flowable:delegateExpression=\"${restServiceTaskDelegate}\""));
        assertTrue(result.contains(
                "id=\"send\" flowable:delegateExpression=\"${configuredSendTaskDelegate}\""));
        assertEquals(
                2,
                occurrences(
                        result,
                        "delegateExpression=\"${ccNotificationDelegate}\" />"));
        assertTrue(result.contains(
                "id=\"cc-only\" flowable:delegateExpression=\"${ccNotificationDelegate}\""));
    }

    /**
     * 接收任务超时应转换为可部署的定时边界事件，并复用原出线路径。
     */
    @Test
    void sanitizeAddsExecutableReceiveTaskTimeoutAndIsIdempotent() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String input = wrap("""
                <bpmn:startEvent id="start" />
                <bpmn:receiveTask id="receive">
                  %s
                </bpmn:receiveTask>
                <bpmn:endEvent id="end" />
                <bpmn:sequenceFlow id="flow-out" sourceRef="receive" targetRef="end">
                  <bpmn:conditionExpression xsi:type="bpmn:tFormalExpression">${approved == 'approve'}</bpmn:conditionExpression>
                </bpmn:sequenceFlow>
                """.formatted(properties(property(
                "receiveConfig",
                """
                        {"messageRef":"paymentCallback","hasTimeout":true,
                         "timeout":30,"timeoutUnit":"MINUTE","timeoutAction":"continue"}
                        """))));

        String result = sanitizer.sanitize(input, "runtime_process");
        String secondPass = sanitizer.sanitize(result, "runtime_process");

        assertTrue(result.contains("id=\"receive__receive_timeout\""));
        assertTrue(result.contains("attachedToRef=\"receive\""));
        assertTrue(result.contains("<bpmn:timeDuration>PT30M</bpmn:timeDuration>"));
        assertTrue(result.contains(
                "flowable:delegateExpression=\"${receiveTaskTimeoutDelegate}\""));
        assertTrue(result.contains(
                "id=\"receive__receive_timeout_flow__flow-out\""));
        assertTrue(result.contains("sourceRef=\"receive__receive_timeout_handler\""));
        assertTrue(result.contains("targetRef=\"end\""));
        assertEquals(1, occurrences(secondPass, "id=\"receive__receive_timeout\""));
        assertEquals(
                1,
                occurrences(
                        secondPass,
                        "id=\"receive__receive_timeout_handler\""));

        BpmnModel model = parse(result);
        assertTrue(model.getFlowElement(
                "receive__receive_timeout") instanceof BoundaryEvent);
        assertTrue(model.getFlowElement(
                "receive__receive_timeout_handler") instanceof ServiceTask);
    }

    /**
     * 接收任务超时参数不完整时应在部署前拒绝。
     */
    @Test
    void sanitizeRejectsInvalidReceiveTaskTimeout() {
        ProcessBpmnPublishSanitizer sanitizer =
                new ProcessBpmnPublishSanitizer(new ObjectMapper());

        IllegalArgumentException timeoutError = assertThrows(
                IllegalArgumentException.class,
                () -> sanitizer.sanitize(
                        wrap("<bpmn:receiveTask id=\"receive\">"
                                + properties(property(
                                        "receiveConfig",
                                        "{\"hasTimeout\":true,\"timeout\":0,"
                                                + "\"timeoutUnit\":\"MINUTE\","
                                                + "\"timeoutAction\":\"continue\"}"))
                                + "</bpmn:receiveTask>"),
                        "runtime_process"));

        assertTrue(timeoutError.getMessage().contains("大于0"));
    }

    /** 节点未配置优先级时展开流程默认值，节点显式配置时保持节点值。 */
    @Test
    void expandsProcessDefaultTaskPriorityAndKeepsNodeOverride() {
        ProcessBpmnPublishSanitizer sanitizer = new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String xml = """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn"
                    targetNamespace="http://workflow.test/process">
                  <bpmn:process id="draft_process" isExecutable="true">
                    <bpmn:extensionElements>
                      <flowable:properties>
                        <flowable:property name="defaultTaskPriority" value="60" />
                      </flowable:properties>
                    </bpmn:extensionElements>
                    <bpmn:userTask id="inherit" name="继承节点" />
                    <bpmn:userTask id="override" name="覆盖节点" flowable:priority="90" />
                  </bpmn:process>
                </bpmn:definitions>
                """;

        BpmnModel runtime = parse(sanitizer.sanitize(xml, "runtime_process"));

        assertEquals("60", ((UserTask) runtime.getFlowElement("inherit")).getPriority());
        assertEquals("90", ((UserTask) runtime.getFlowElement("override")).getPriority());
    }

    /** 节点显式优先级不是 0-100 整数时发布必须阻断。 */
    @Test
    void rejectsInvalidNodeTaskPriorityOnPublish() {
        ProcessBpmnPublishSanitizer sanitizer = new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String xml = wrap("<bpmn:userTask id=\"review\" name=\"审批节点\" flowable:priority=\"urgent\" />");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> sanitizer.sanitize(xml, "runtime_process"));

        assertTrue(error.getMessage().contains("TASK_PRIORITY_INVALID"));
        assertTrue(error.getMessage().contains("审批节点"));
    }

    /** 将流程元素片段包装为完整的 BPMN definitions 文档 */
    private static String wrap(String elements) {
        return """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn"
                    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                    targetNamespace="http://workflow.test/process">
                  <bpmn:process id="draft_process" isExecutable="true">
                    %s
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(elements);
    }

    /** 将 XML 解析为 Flowable BPMN 模型 */
    private static BpmnModel parse(String xml) {
        return new BpmnXMLConverter().convertToBpmnModel(
                () -> new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
                true,
                false);
    }

    /** 拼接多个 flowable:property 元素并包裹在 extensionElements 中 */
    private static String properties(String... values) {
        return "<bpmn:extensionElements><flowable:properties>"
                + String.join("", values)
                + "</flowable:properties></bpmn:extensionElements>";
    }

    /** 构造单个 flowable:property 元素字符串 */
    private static String property(String name, String value) {
        return "<flowable:property name=\"" + name + "\" value=\"" + escape(value.trim()) + "\" />";
    }

    /** 对 XML 属性值进行实体转义，避免破坏 BPMn 文档结构 */
    private static String escape(String value) {
        return value
                .replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    /** 统计指定文本出现次数 */
    private static int occurrences(String value, String target) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(target, index)) >= 0) {
            count++;
            index += target.length();
        }
        return count;
    }
}
