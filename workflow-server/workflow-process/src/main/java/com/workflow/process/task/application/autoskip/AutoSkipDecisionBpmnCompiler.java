package com.workflow.process.task.application.autoskip;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 将用户任务自动跳过接口配置编译为受控引擎表达式；不执行业务判断。 */
@Component
@RequiredArgsConstructor
public class AutoSkipDecisionBpmnCompiler {

    private static final String BPMN_NS = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    private static final String FLOWABLE_NS = "http://flowable.org/bpmn";
    private final AutoSkipDecisionEvaluator evaluator;
    private final ObjectMapper objectMapper;

    /** 校验接口实现与参数，拒绝非用户任务、多实例和与始终跳过冲突的配置。 */
    public boolean compile(Document document) {
        NodeList properties = document.getElementsByTagNameNS("*", "property");
        Map<Element, List<Element>> propertiesByTask = new LinkedHashMap<>();
        for (int index = 0; index < properties.getLength(); index++) {
            Element property = (Element) properties.item(index);
            if (!AutoSkipDecisionConfig.PROPERTY.equals(property.getAttribute("name"))) {
                continue;
            }
            Element task = enclosingUserTask(property);
            if (task == null) {
                throw invalid(property, "自动跳过接口只能配置在用户任务上");
            }
            propertiesByTask.computeIfAbsent(task, ignored -> new ArrayList<>()).add(property);
        }
        boolean changed = false;
        for (Map.Entry<Element, List<Element>> entry : propertiesByTask.entrySet()) {
            Element task = entry.getKey();
            String nodeId = task.getAttribute("id");
            if (entry.getValue().size() != 1) {
                throw invalid(task, "自动跳过接口配置重复");
            }
            if (hasTrueProperty(task, "skipNode")) {
                throw invalid(task, "接口判断跳过不能同时启用始终跳过");
            }
            if (task.getElementsByTagNameNS(BPMN_NS, "multiInstanceLoopCharacteristics").getLength() > 0) {
                throw invalid(task, "会签或多实例用户任务不支持接口判断跳过");
            }
            try {
                AutoSkipDecisionConfig config = AutoSkipDecisionConfig.parse(
                        entry.getValue().get(0).getAttribute("value"), objectMapper);
                evaluator.requireProvider(config);
                applySkipExpression(task, AutoSkipDecisionConfig.expression(nodeId));
            } catch (RuntimeException exception) {
                throw invalid(task, exception.getMessage());
            }
            changed = true;
        }
        return changed;
    }

    /** 写入唯一的受控跳过表达式，并清理旧版子元素形式的历史表达式。 */
    private void applySkipExpression(Element task, String expression) {
        List<Node> legacyChildren = new ArrayList<>();
        NamedNodeMap attributes = task.getAttributes();
        Attr skipAttribute = null;
        for (int index = 0; index < attributes.getLength(); index++) {
            Node attribute = attributes.item(index);
            if ("skipExpression".equals(attribute.getLocalName())) {
                skipAttribute = (Attr) attribute;
            }
        }
        if (skipAttribute != null) {
            skipAttribute.setValue(expression);
        } else {
            task.setAttributeNS(FLOWABLE_NS, "flowable:skipExpression", expression);
        }
        NodeList descendants = task.getElementsByTagNameNS("*", "skipExpression");
        for (int index = 0; index < descendants.getLength(); index++) {
            legacyChildren.add(descendants.item(index));
        }
        for (Node child : legacyChildren) {
            if (child.getParentNode() != null) {
                child.getParentNode().removeChild(child);
            }
        }
    }

    /** 沿父级查找配置所属的最近用户任务；位于其他元素或流程级扩展时视为非法。 */
    private Element enclosingUserTask(Element property) {
        Node current = property.getParentNode();
        while (current != null) {
            if (current instanceof Element element) {
                if ("userTask".equals(element.getLocalName())) {
                    return element;
                }
                if ("process".equals(element.getLocalName())
                        || "subProcess".equals(element.getLocalName())
                        || "definitions".equals(element.getLocalName())) {
                    return null;
                }
            }
            current = current.getParentNode();
        }
        return null;
    }

    private boolean hasTrueProperty(Element task, String propertyName) {
        NodeList properties = task.getElementsByTagNameNS("*", "property");
        for (int index = 0; index < properties.getLength(); index++) {
            Element property = (Element) properties.item(index);
            if (propertyName.equals(property.getAttribute("name"))
                    && "true".equalsIgnoreCase(property.getAttribute("value").trim())) {
                return true;
            }
        }
        return false;
    }

    private IllegalArgumentException invalid(Element element, String message) {
        String id = element.hasAttribute("id")
                ? element.getAttribute("id") : "<unknown>";
        return new IllegalArgumentException(
                "AUTO_SKIP_DECISION_INVALID: " + message + ", element=" + id);
    }
}
