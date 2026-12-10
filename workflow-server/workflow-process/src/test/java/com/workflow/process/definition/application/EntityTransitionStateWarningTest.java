package com.workflow.process.definition.application;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 连线状态并发写入检查：只提示不阻断；字段赋值的并行校验已移除，见发布校验测试。 */
class EntityTransitionStateWarningTest {

    @Test
    void reportsDifferentStatusesWithLocatableNodeAndFlows() {
        String xml = wrap("""
                <bpmn:parallelGateway id="Split" name="审批分流"/>
                <bpmn:endEvent id="ApprovedEnd" name="通过结束"/>
                <bpmn:endEvent id="RejectedEnd" name="驳回结束"/>
                <bpmn:sequenceFlow id="FlowApprove" sourceRef="Split" targetRef="ApprovedEnd">
                  %s
                </bpmn:sequenceFlow>
                <bpmn:sequenceFlow id="FlowReject" sourceRef="Split" targetRef="RejectedEnd">
                  %s
                </bpmn:sequenceFlow>
                """.formatted(status("APPROVED", "已通过"), status("REJECTED", "已驳回")));

        List<EntityTransitionStateValidator.SplitWrite> conflicts =
                EntityTransitionStateValidator.inspect(xml);

        assertEquals(1, conflicts.size());
        var conflict = conflicts.get(0);
        assertEquals("Split", conflict.elementId());
        assertEquals("parallelGateway", conflict.elementType());
        assertEquals("审批分流", conflict.elementName());
        assertEquals(2, conflict.branches().size());

        String message = EntityStateWriteIssueText.message(conflict);
        assertTrue(message.contains("「审批分流」(并行网关)"), message);
        assertTrue(message.contains("→「通过结束」写「已通过」"), message);
        assertTrue(message.contains("→「驳回结束」写「已驳回」"), message);
        assertFalse(message.contains("Split"), "提示应优先展示节点名称而不是 ID: " + message);
        assertTrue(EntityStateWriteIssueText.suggestion().contains("排他网关"));
    }

    @Test
    void ignoresBranchesWritingSameStatus() {
        String xml = wrap("""
                <bpmn:parallelGateway id="Split" name="审批分流"/>
                <bpmn:endEvent id="FirstEnd"/>
                <bpmn:endEvent id="SecondEnd"/>
                <bpmn:sequenceFlow id="FlowA" sourceRef="Split" targetRef="FirstEnd">
                  %s
                </bpmn:sequenceFlow>
                <bpmn:sequenceFlow id="FlowB" sourceRef="Split" targetRef="SecondEnd">
                  %s
                </bpmn:sequenceFlow>
                """.formatted(status("APPROVED", "已通过"), status("APPROVED", "已通过")));

        assertTrue(EntityTransitionStateValidator.inspect(xml).isEmpty());
    }

    @Test
    void ignoresBranchesWithoutStatusConfiguration() {
        String xml = wrap("""
                <bpmn:parallelGateway id="Split" name="审批分流"/>
                <bpmn:endEvent id="FirstEnd"/>
                <bpmn:endEvent id="SecondEnd"/>
                <bpmn:sequenceFlow id="FlowA" sourceRef="Split" targetRef="FirstEnd"/>
                <bpmn:sequenceFlow id="FlowB" sourceRef="Split" targetRef="SecondEnd"/>
                """);

        assertTrue(EntityTransitionStateValidator.inspect(xml).isEmpty());
    }

    @Test
    void ignoresExclusiveGatewayBranches() {
        String xml = wrap("""
                <bpmn:exclusiveGateway id="Decision" name="审批判断"/>
                <bpmn:endEvent id="FirstEnd"/>
                <bpmn:endEvent id="SecondEnd"/>
                <bpmn:sequenceFlow id="FlowA" sourceRef="Decision" targetRef="FirstEnd">
                  %s
                </bpmn:sequenceFlow>
                <bpmn:sequenceFlow id="FlowB" sourceRef="Decision" targetRef="SecondEnd">
                  %s
                </bpmn:sequenceFlow>
                """.formatted(status("APPROVED", "已通过"), status("REJECTED", "已驳回")));

        assertTrue(EntityTransitionStateValidator.inspect(xml).isEmpty());
    }

    @Test
    void reportsConflictComingFromDownstreamFlows() {
        String xml = wrap("""
                <bpmn:parallelGateway id="Split" name="审批分流"/>
                <bpmn:userTask id="ApproveTask" name="财务复核"/>
                <bpmn:userTask id="RejectTask" name="退回修改"/>
                <bpmn:endEvent id="ApprovedEnd"/>
                <bpmn:endEvent id="RejectedEnd"/>
                <bpmn:sequenceFlow id="SplitApprove" sourceRef="Split" targetRef="ApproveTask"/>
                <bpmn:sequenceFlow id="SplitReject" sourceRef="Split" targetRef="RejectTask"/>
                <bpmn:sequenceFlow id="ApproveEnd" sourceRef="ApproveTask" targetRef="ApprovedEnd">
                  %s
                </bpmn:sequenceFlow>
                <bpmn:sequenceFlow id="RejectEnd" sourceRef="RejectTask" targetRef="RejectedEnd">
                  %s
                </bpmn:sequenceFlow>
                """.formatted(status("APPROVED", "已通过"), status("REJECTED", "已驳回")));

        List<EntityTransitionStateValidator.SplitWrite> conflicts =
                EntityTransitionStateValidator.inspect(xml);

        assertEquals(1, conflicts.size());
        String message = EntityStateWriteIssueText.message(conflicts.get(0));
        // 出线自身没配状态时，提示必须把用户引向下游，而不是让人在分叉点上找不到配置。
        assertTrue(message.contains("→「财务复核」的下游连线"), message);
        assertTrue(message.contains("→「退回修改」的下游连线"), message);
    }

    private String status(String code, String name) {
        return "<bpmn:extensionElements><flowable:properties>"
                + "<flowable:property name=\"entityStatusCode\" value=\"" + code + "\"/>"
                + "<flowable:property name=\"entityStatusName\" value=\"" + name + "\"/>"
                + "</flowable:properties></bpmn:extensionElements>";
    }

    private String wrap(String elements) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                  xmlns:flowable="http://flowable.org/bpmn"
                                  targetNamespace="http://workflow.test/process">
                  <bpmn:process id="draft_process" isExecutable="true">
                    <bpmn:startEvent id="Start"/>
                    <bpmn:sequenceFlow id="FlowStart" sourceRef="Start" targetRef="%s"/>
                    %s
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(firstNodeId(elements), elements).strip();
    }

    /** 起点固定连到样例里的第一个分叉节点，避免每个用例重复维护开始连线。 */
    private String firstNodeId(String elements) {
        int index = elements.indexOf("id=\"");
        int end = elements.indexOf('"', index + 4);
        return elements.substring(index + 4, end);
    }
}
