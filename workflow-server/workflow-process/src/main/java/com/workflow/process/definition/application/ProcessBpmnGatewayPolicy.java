package com.workflow.process.definition.application;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.Map;

/** 在 Flowable 解析前校验已下线的网关类型，避免复杂网关被转换为排他网关。 */
public final class ProcessBpmnGatewayPolicy {
    private static final String BPMN_NAMESPACE = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    private static final Map<String, String> REMOVED_GATEWAYS = Map.of(
            "eventBasedGateway", "事件网关",
            "complexGateway", "复杂网关");

    private ProcessBpmnGatewayPolicy() { }

    /**
     * 校验待保存、导入或部署的原始 BPMN。没有候选类型的草稿沿用原有解析时机。
     *
     * @param xml 流程定义 XML，可为空
     * @throws IllegalArgumentException 存在已下线网关，或含候选类型的 XML 无法解析
     */
    public static void validate(String xml) {
        if (xml == null || REMOVED_GATEWAYS.keySet().stream().noneMatch(xml::contains)) {
            return;
        }
        Document document;
        try {
            document = ProcessBpmnSynchronousExecutionNormalizer.parse(xml);
        } catch (Exception exception) {
            throw new IllegalArgumentException("BPMN_XML_INVALID: 无法解析流程定义 XML", exception);
        }
        validate(document);
    }

    /** 复用预检已解析的 XML，按实际元素类型校验，忽略节点说明和第三方扩展中的同名文本。 */
    static void validate(Document document) {
        var elements = document.getElementsByTagName("*");
        for (int index = 0; index < elements.getLength(); index++) {
            Element element = (Element) elements.item(index);
            String namespace = element.getNamespaceURI();
            if (namespace == null || BPMN_NAMESPACE.equals(namespace)) {
                String name = REMOVED_GATEWAYS.get(element.getLocalName());
                if (name != null) {
                    throw new RemovedGatewayException(element.getAttribute("id"), element.getLocalName(), name);
                }
            }
        }
    }

    /** 节点标识供发布预检直接定位，错误码供配置包预检使用。 */
    public static final class RemovedGatewayException extends IllegalArgumentException {
        public static final String CODE = "BPMN_GATEWAY_UNSUPPORTED";

        private final String elementId;
        private final String elementType;

        private RemovedGatewayException(String elementId, String elementType, String name) {
            super(CODE + ": " + name + "已下线，请删除该节点或调整流程。节点 ID=" + elementId);
            this.elementId = elementId;
            this.elementType = elementType;
        }

        String elementId() {
            return elementId;
        }

        String elementType() {
            return elementType;
        }
    }
}
