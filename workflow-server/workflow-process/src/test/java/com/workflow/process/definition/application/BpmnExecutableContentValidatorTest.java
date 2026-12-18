package com.workflow.process.definition.application;

import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.Process;
import org.flowable.bpmn.model.UserTask;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 发布校验与历史部署安全闸共用表达式语法的回归测试。 */
class BpmnExecutableContentValidatorTest {

    @Test
    void acceptsStructuredDataConditions() {
        assertTrue(safe("${true}"));
        assertTrue(safe("${approved == 'approve'}"));
        assertTrue(safe("${amount >= 1000 && amount <= 5000}"));
        assertTrue(safe("${approved != 'reject' || urgent == true}"));
        assertTrue(safe("${(amount > 0 && enabled) || override}"));
        assertTrue(safe("${label == 'a=b -> literal'}"));
        assertTrue(safe("${label == 'a,b'}"));
    }

    @Test
    void rejectsAssignmentLambdaAndDynamicInvocation() {
        assertFalse(safe("${foo = true}"));
        assertFalse(safe("${foo += 1}"));
        assertFalse(safe("${foo === true}"));
        assertFalse(safe("${foo !== true}"));
        assertFalse(safe("${x -> x}"));
        assertFalse(safe("${(x->x)(true)}"));
        assertFalse(safe("${(candidate)(true)}"));
        assertFalse(safe("${}"));
        assertFalse(safe("${   }"));
        assertFalse(safe("${left, right}"));
    }

    @Test
    void allowsOnlyTheFixedSelectionMatcherInDataExpressions() {
        assertTrue(safe("${approved == 'approve' && _wfSelectionCondition.matches(execution, 'tags', 'selectionAny', 'A1,B2')}"));
        assertFalse(safe("${_wfSelectionCondition.matches(execution, 'tags', 'selectionAny', dynamicCodes)}"));
        assertFalse(safe("${_wfSelectionCondition.matches(execution, 'tags', 'selectionAny', 'A1,B2') || unrelated.invoke()}"));
        assertFalse(safe("${_wfSelectionCondition.other(execution, 'tags', 'selectionAny', 'A1,B2')}"));
    }

    @Test
    void onlySkipExpressionsAllowNativeEmptyChecksOnLiteralVariableNames() {
        String expression = "${var:isEmpty('reviewer') && (var:isNotEmpty('comment') || amount > 10)}";
        assertTrue(BpmnExecutableContentValidator.isSafeSkipExpression(expression));
        assertFalse(safe(expression));
        assertTrue(BpmnExecutableContentValidator.isSafeSkipExpression(
                "${comment == \"var:isEmpty('reviewer')\"}"));
        assertFalse(BpmnExecutableContentValidator.isSafeSkipExpression("${var:isEmpty(reviewer)}"));
        assertFalse(BpmnExecutableContentValidator.isSafeSkipExpression("${var:isEmpty('reviewer.name')}"));
        assertFalse(BpmnExecutableContentValidator.isSafeSkipExpression("${var:get('reviewer')}"));
        assertFalse(BpmnExecutableContentValidator.isSafeSkipExpression(
                "${var:isEmpty('reviewer') || remark.contains('urgent')}"));
        assertNull(DeployedSkipExpressionSafety.firstUnsafeElementId(modelWithSkip("review", expression)));
    }

    @Test
    void deployedSafetyUsesTheSameHardenedGrammar() {
        BpmnModel safeModel = modelWithSkip(
                "safe-review", "${amount >= 100}");
        BpmnModel assignmentModel = modelWithSkip(
                "assignment-review", "${foo = true}");
        BpmnModel lambdaModel = modelWithSkip(
                "lambda-review", "${(x->x)(true)}");

        assertNull(DeployedSkipExpressionSafety.firstUnsafeElementId(
                safeModel));
        assertEquals(
                "assignment-review",
                DeployedSkipExpressionSafety.firstUnsafeElementId(
                        assignmentModel));
        assertEquals(
                "lambda-review",
                DeployedSkipExpressionSafety.firstUnsafeElementId(
                        lambdaModel));
    }

    @Test
    void deployedSafetyAcceptsFixedAutoSkipInterfaceOnlyWithMatchingNodeConfig() {
        String expression = "${autoSkipDecisionEvaluator.evaluate(execution, 'auto-review')}";
        BpmnModel configured = modelWithSkip("auto-review", expression);
        UserTask configuredTask = (UserTask) configured.getMainProcess()
                .getFlowElement("auto-review");
        configuredTask.getExtensionElements().put("autoSkipDecision",
                java.util.List.of(property(
                        "properties",
                        java.util.List.of(property("property", "autoSkipDecision",
                                "{\"providerCode\":\"testSkip\",\"extraParams\":{}}")))));
        assertNull(DeployedSkipExpressionSafety.firstUnsafeElementId(configured));

        BpmnModel missingConfig = modelWithSkip("auto-review", expression);
        assertEquals("auto-review",
                DeployedSkipExpressionSafety.firstUnsafeElementId(missingConfig));

        BpmnModel wrongNode = modelWithSkip("other-review", expression);
        UserTask wrongNodeTask = (UserTask) wrongNode.getMainProcess().getFlowElement("other-review");
        wrongNodeTask.getExtensionElements().put("autoSkipDecision",
                java.util.List.of(property(
                        "properties",
                        java.util.List.of(property("property", "autoSkipDecision",
                                "{\"providerCode\":\"testSkip\",\"extraParams\":{}}")))));
        assertEquals("other-review",
                DeployedSkipExpressionSafety.firstUnsafeElementId(wrongNode));
    }

    private org.flowable.bpmn.model.ExtensionElement property(
            String name, String propertyName, String value) {
        org.flowable.bpmn.model.ExtensionElement element =
                new org.flowable.bpmn.model.ExtensionElement();
        element.setName(name);
        addAttribute(element, "name", propertyName);
        addAttribute(element, "value", value);
        return element;
    }

    private org.flowable.bpmn.model.ExtensionElement property(
            String name, java.util.List<org.flowable.bpmn.model.ExtensionElement> children) {
        org.flowable.bpmn.model.ExtensionElement element =
                new org.flowable.bpmn.model.ExtensionElement();
        element.setName(name);
        element.addChildElement(children.get(0));
        return element;
    }

    private void addAttribute(
            org.flowable.bpmn.model.ExtensionElement element,
            String name,
            String value) {
        org.flowable.bpmn.model.ExtensionAttribute attribute =
                new org.flowable.bpmn.model.ExtensionAttribute(name);
        attribute.setValue(value);
        element.addAttribute(attribute);
    }

    private boolean safe(String expression) {
        return BpmnExecutableContentValidator.isSafeDataExpression(
                expression);
    }

    private BpmnModel modelWithSkip(
            String taskId,
            String skipExpression) {
        UserTask task = new UserTask();
        task.setId(taskId);
        task.setSkipExpression(skipExpression);
        Process process = new Process();
        process.setId("test-process");
        process.addFlowElement(task);
        BpmnModel model = new BpmnModel();
        model.addProcess(process);
        return model;
    }
}
