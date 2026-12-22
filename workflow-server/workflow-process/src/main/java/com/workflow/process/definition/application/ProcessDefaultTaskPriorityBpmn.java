package com.workflow.process.definition.application;

import com.workflow.process.task.domain.TaskPriority;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.ArrayList;
import java.util.List;

/**
 * 流程级默认待办优先级在 BPMN 流程扩展属性中的读写。
 *
 * <p>该值属于流程草稿/版本快照的一部分，发布时由发布清洗器展开到未显式配置
 * 优先级的用户任务；节点明确配置的值仍以节点为准。</p>
 */
final class ProcessDefaultTaskPriorityBpmn {

    static final String PROPERTY = "defaultTaskPriority";
    private static final String BPMN = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    private static final String FLOWABLE = "http://flowable.org/bpmn";

    private ProcessDefaultTaskPriorityBpmn() {
    }

    /** 读取流程默认优先级，缺失或非法时回退普通档位，兼容尚未配置的新旧流程。 */
    static int readDefault(String xml) {
        if (xml == null || xml.isBlank()) {
            return TaskPriority.NORMAL;
        }
        try {
            return readDefault(ProcessBpmnSynchronousExecutionNormalizer.parse(xml));
        } catch (Exception exception) {
            return TaskPriority.NORMAL;
        }
    }

    /** 从已解析文档读取流程默认优先级，供发布清洗器复用同一次解析结果。 */
    static int readDefault(Document document) {
        if (document == null) {
            return TaskPriority.NORMAL;
        }
        for (Element process : processes(document.getDocumentElement())) {
            for (Element property : properties(process)) {
                if (!PROPERTY.equals(property.getAttribute("name"))) continue;
                String raw = property.getAttribute("value");
                if (raw == null || raw.isBlank()) continue;
                try {
                    int value = Integer.parseInt(raw.trim());
                    if (value == TaskPriority.NORMAL || value == TaskPriority.HIGH || value == TaskPriority.URGENT) {
                        return value;
                    }
                } catch (NumberFormatException ignored) {
                    // 非法历史值不能阻断草稿读取，回退到普通档位。
                }
            }
        }
        return TaskPriority.NORMAL;
    }

    /**
     * 将流程基本信息中的默认待办优先级写入 BPMN 流程扩展属性。
     *
     * @param xml 当前流程 BPMN XML
     * @param requested 前端提交的优先级；为空时保留 XML 已有值，缺失则补普通档位
     * @return 更新后的 BPMN XML
     */
    static String withDefault(String xml, Integer requested) {
        if (xml == null || xml.isBlank()) return xml;
        int priority = requested == null
                ? readDefault(xml)
                : TaskPriority.requireSelectable(requested, "流程默认待办优先级");
        try {
            var document = ProcessBpmnSynchronousExecutionNormalizer.parse(xml);
            var processes = processes(document.getDocumentElement());
            // 草稿保存阶段沿用既有宽松解析行为；无流程节点的 XML 留给发布预检统一报错。
            if (processes.isEmpty()) return xml;
            boolean changed = false;
            // 草稿可能包含被调用流程，默认值属于整份流程定义。
            for (Element process : processes) {
                changed |= setProperty(process, String.valueOf(priority));
            }
            return changed ? ProcessBpmnSynchronousExecutionNormalizer.write(document) : xml;
        } catch (Exception error) {
            // 兼容历史草稿或测试桩中的非标准 XML，不阻断基本信息保存；发布时另行校验。
            return xml;
        }
    }

    private static boolean setProperty(Element process, String value) {
        var matching = matchingProperties(process, PROPERTY);
        if (matching.size() == 1 && value.equals(matching.get(0).getAttribute("value"))) {
            return false;
        }
        matching.forEach(property -> property.getParentNode().removeChild(property));

        var document = process.getOwnerDocument();
        var extension = children(process, BPMN, "extensionElements").stream().findFirst().orElse(null);
        if (extension == null) {
            extension = document.createElementNS(BPMN, "bpmn:extensionElements");
            // BPMN 扩展位于 documentation 后、其他流程子元素前。
            var anchor = process.getFirstChild();
            while (anchor != null && (!(anchor instanceof Element element)
                    || "documentation".equals(element.getLocalName()))) {
                anchor = anchor.getNextSibling();
            }
            process.insertBefore(extension, anchor);
        }
        var container = children(extension, FLOWABLE, "properties").stream().findFirst().orElse(null);
        if (container == null) {
            container = document.createElementNS(FLOWABLE, "flowable:properties");
            extension.appendChild(container);
        }
        var property = document.createElementNS(FLOWABLE, "flowable:property");
        property.setAttribute("name", PROPERTY);
        property.setAttribute("value", value);
        container.appendChild(property);
        return true;
    }

    private static List<Element> properties(Element process) {
        return matchingProperties(process, null);
    }

    private static List<Element> matchingProperties(Element process, String name) {
        List<Element> matches = new ArrayList<>();
        for (Element extension : children(process, BPMN, "extensionElements")) {
            var descendants = extension.getElementsByTagNameNS("*", "*");
            for (int index = 0; index < descendants.getLength(); index++) {
                Element property = (Element) descendants.item(index);
                if ("property".equalsIgnoreCase(property.getLocalName())
                        && (name == null || name.equals(property.getAttribute("name")))) {
                    matches.add(property);
                }
            }
        }
        return matches;
    }

    private static List<Element> processes(Element definitions) {
        return children(definitions, BPMN, "process");
    }

    private static List<Element> children(Element parent, String namespace, String name) {
        List<Element> elements = new ArrayList<>();
        for (var child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && name.equalsIgnoreCase(element.getLocalName())
                    && namespace.equals(element.getNamespaceURI())) {
                elements.add(element);
            }
        }
        return elements;
    }
}
