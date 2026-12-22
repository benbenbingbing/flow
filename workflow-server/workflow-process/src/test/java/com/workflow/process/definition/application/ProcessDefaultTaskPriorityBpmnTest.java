package com.workflow.process.definition.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessDefaultTaskPriorityBpmnTest {

    private static final String XML = """
            <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                xmlns:flowable="http://flowable.org/bpmn"
                targetNamespace="http://workflow.test/process">
              <bpmn:process id="draft_process" isExecutable="true">
                <bpmn:userTask id="review" />
              </bpmn:process>
            </bpmn:definitions>
            """;

    @Test
    void writesAndReadsProcessDefaultPriority() {
        String updated = ProcessDefaultTaskPriorityBpmn.withDefault(XML, 90);

        assertTrue(updated.contains("name=\"defaultTaskPriority\""));
        assertEquals(90, ProcessDefaultTaskPriorityBpmn.readDefault(updated));
        // 重复保存同一档位不产生重复扩展属性。
        assertEquals(updated, ProcessDefaultTaskPriorityBpmn.withDefault(updated, 90));
    }

    @Test
    void missingPropertyFallsBackToNormal() {
        assertEquals(20, ProcessDefaultTaskPriorityBpmn.readDefault(XML));
    }

    @Test
    void rejectsUnsupportedProcessDefaultPriority() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> ProcessDefaultTaskPriorityBpmn.withDefault(XML, 55));

        assertTrue(error.getMessage().contains("流程默认待办优先级"));
    }
}
