package com.workflow.process.assignment.application;

import com.workflow.process.assignment.domain.AllEnabledUserAssignment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.contracts.process.assignment.model.PersonPrincipal;
import com.workflow.contracts.process.assignment.model.PersonPrincipalType;
import com.workflow.process.assignment.domain.AssigneeResolutionResult;
import com.workflow.process.assignment.domain.EmptyAssigneePolicy;
import lombok.RequiredArgsConstructor;
import org.flowable.bpmn.converter.BpmnXMLConverter;
import org.flowable.bpmn.model.UserTask;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.stream.XMLInputFactory;
import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 发布边界的空办理人策略校验器，运行时和预检共用同一策略解析器。 */
@Component
@RequiredArgsConstructor
public class EmptyAssigneePolicyBpmnValidator {

    private final ObjectMapper objectMapper;
    private final EmptyAssigneePolicyResolver policyResolver;
    private final AssigneeResolutionService resolutionService;

    /**
     * 校验流程默认策略、每个用户任务的有效策略、兜底身份和静态空结果。
     *
     * @param bpmnXml BPMNXML，作为 {@code parse} 的输入影响后续处理
     */
    public void validate(String bpmnXml) {
        Document document = parse(bpmnXml);
        Element process = firstElement(document, "process");
        String processDefault = property(process, EmptyAssigneePolicyResolver.PROCESS_PROPERTY);
        // 即使没有显式默认配置，也会解析为安全默认 BLOCK_PUBLISH。
        policyResolver.resolve(processDefault, Map.of());
        NodeList tasks = document.getElementsByTagNameNS("*", "userTask");
        for (int i = 0; i < tasks.getLength(); i++) {
            Element task = (Element) tasks.item(i);
            String nodeId = task.getAttribute("id");
            Map<String, Object> assigneeConfig = readMap(
                    property(task, "assigneeConfig"), nodeId);
            Map<String, Object> multiInstanceConfig = readMap(
                    property(task, "multiInstanceConfig"), nodeId);
            Map<String, Object> effectiveConfig =
                    LegacyMultiInstanceAssignmentParser.mergeConfigs(
                            assigneeConfig, multiInstanceConfig);
            EmptyAssigneePolicy policy;
            try {
                policy = policyResolver.resolve(
                        processDefault, effectiveConfig);
                validateFallbackIdentity(policy, nodeId);
                validateRetrySource(task, effectiveConfig, policy, bpmnXml);
                validateStaticAssignment(
                        task,
                        effectiveConfig,
                        policy,
                        nodeId);
            } catch (RuntimeException error) {
                throw new IllegalArgumentException(
                        "EMPTY_ASSIGNEE_POLICY_INVALID [" + nodeId + "]: "
                                + error.getMessage(), error);
            }
        }
    }

    /**
     * 自动重试只能重放已配置的人员接口，提前阻止无法执行的重试计划。
     *
     * @param task 任务，供本方法校验重试来源时使用
     * @param config 配置内容，决定后续重试来源的处理规则
     * @param policy 策略内容，决定后续重试来源的处理规则
     * @param bpmnXml BPMNXML，作为 {@code factory.createXMLStreamReader} 的输入影响后续处理
     */
    private void validateRetrySource(
            Element task, Map<String, Object> config, EmptyAssigneePolicy policy, String bpmnXml) {
        if (policy.strategy() != EmptyAssigneePolicy.Strategy.WAIT_AND_RETRY) {
            return;
        }
        boolean multiInstance = task.getElementsByTagNameNS(
                "*", "multiInstanceLoopCharacteristics").getLength() > 0;
        if (NodeAssignmentReferenceResolver.isEffectiveNodeReference(config, multiInstance)) {
            // 与任务创建边界共用引用链解析，允许引用真实人员接口；单凭当前
            // assigneeType 或残留 resolverCode 判断会误拒有效引用或误放静态来源。
            try {
                XMLInputFactory factory = XMLInputFactory.newFactory();
                factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
                factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
                var reader = factory.createXMLStreamReader(new StringReader(bpmnXml));
                try {
                    var model = new BpmnXMLConverter().convertToBpmnModel(reader);
                    var current = (UserTask) model.getMainProcess().getFlowElement(task.getAttribute("id"), true);
                    var resolved = new NodeAssignmentReferenceResolver(objectMapper).resolve(model, current, config);
                    config = resolved.assigneeConfig();
                    multiInstance = resolved.sourceTask().hasMultiInstanceLoopCharacteristics();
                } finally {
                    reader.close();
                }
            } catch (Exception error) {
                throw new IllegalArgumentException("等待并自动重试必须配置可重试的人员接口：" + error.getMessage(), error);
            }
        }
        String resolverCode = LegacyMultiInstanceAssignmentParser
                .effectiveResolver(config, multiInstance).resolverCode();
        if (!StringUtils.hasText(resolverCode)) {
            throw new IllegalArgumentException(
                    "等待并自动重试必须配置可重试的人员接口；固定人员、用户组或表达式请使用运维事件或兜底策略");
        }
    }

    /**
     * 校验兜底身份；不满足约束时阻止后续处理。
     *
     * @param policy 策略内容，决定后续兜底身份的处理规则
     * @param nodeId 节点ID，后续用于校验兜底身份时定位或关联目标
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private void validateFallbackIdentity(
            EmptyAssigneePolicy policy,
            String nodeId) {
        List<PersonPrincipal> principals = switch (policy.strategy()) {
            case FALLBACK_USER -> List.of(PersonPrincipal.user(policy.fallbackUser()));
            case FALLBACK_GROUP -> List.of(new PersonPrincipal(
                    PersonPrincipalType.GROUP, policy.fallbackGroup()));
            default -> List.of();
        };
        if (principals.isEmpty()) {
            return;
        }
        AssigneeResolutionResult result = resolutionService.resolvePrincipals(
                principals, "FALLBACK_INVALID");
        if (!result.resolved()) {
            throw new IllegalArgumentException(
                    nodeId + " 的兜底用户或用户组无有效成员：" + result.reasonMessage());
        }
    }

    /**
     * 校验{@code static}分配；不满足约束时阻止后续处理。
     *
     * @param task 任务，作为 {@code addUsers} 的输入影响后续处理
     * @param config 配置内容，决定后续{@code static}分配的处理规则
     * @param policy 策略内容，决定后续{@code static}分配的处理规则
     * @param nodeId 节点ID，后续用于校验{@code static}分配时定位或关联目标
     */
    private void validateStaticAssignment(
            Element task,
            Map<String, Object> config,
            EmptyAssigneePolicy policy,
            String nodeId) {
        if (policy.strategy() != EmptyAssigneePolicy.Strategy.BLOCK_PUBLISH) {
            return;
        }
        boolean multiInstance = task.getElementsByTagNameNS(
                "*", "multiInstanceLoopCharacteristics")
                .getLength() > 0;
        LegacyMultiInstanceAssignmentParser.LegacyAssignment legacy =
                LegacyMultiInstanceAssignmentParser.parse(config);
        if (LegacyMultiInstanceAssignmentParser
                .usesLegacyMultiInstanceAssignment(
                        config, multiInstance)) {
            if (legacy.resolver()) {
                // 动态解析器的目录、用途及参数由发布 sanitizer 校验。
                return;
            }
            List<PersonPrincipal> principals = new ArrayList<>();
            legacy.userKeys().forEach(value ->
                    principals.add(PersonPrincipal.user(value)));
            legacy.groupKeys().forEach(value ->
                    principals.add(new PersonPrincipal(
                            PersonPrincipalType.GROUP, value)));
            legacy.roleKeys().forEach(value ->
                    principals.add(new PersonPrincipal(
                            PersonPrincipalType.ROLE, value)));
            requireResolvedStatic(principals, nodeId);
            return;
        }
        String type = text(config.get("assigneeType"));
        // 全员范围在任务访问时实时判断，不在发布时生成固定候选名单。
        if (SetLike.dynamic(type) || AllEnabledUserAssignment.SOURCE.equalsIgnoreCase(type)) {
            return;
        }
        List<PersonPrincipal> principals = new ArrayList<>();
        if ("group".equalsIgnoreCase(type) || "role".equalsIgnoreCase(type)) {
            addGroups(principals, config.get("assigneeValue"), "role".equalsIgnoreCase(type));
        } else {
            addUsers(principals, config.get("assigneeValue"));
            addUsers(principals, config.get("candidateUsers"));
        }
        addUsers(principals, attribute(task, "assignee"));
        addUsers(principals, attribute(task, "candidateUsers"));
        addGroups(principals, attribute(task, "candidateGroups"), false);
        requireResolvedStatic(principals, nodeId);
    }

    /**
     * 校验并获取已解析{@code static}；不满足约束时阻止后续处理。
     *
     * @param principals {@code principals}，作为 {@code resolvePrincipals} 的输入影响后续处理
     * @param nodeId 节点ID，后续用于校验并获取已解析{@code static}时定位或关联目标
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private void requireResolvedStatic(
            List<PersonPrincipal> principals,
            String nodeId) {
        AssigneeResolutionResult result = resolutionService
                .resolvePrincipals(
                        principals, "STATIC_ASSIGNEE_EMPTY");
        if (!result.resolved()) {
            throw new IllegalArgumentException(
                    nodeId + " 使用 BLOCK_PUBLISH，但静态配置无法解析到有效办理人");
        }
    }

    /**
     * 解析空办理人策略BPMN；输出作为后续校验或处理的输入。
     *
     * @param xml XML，作为 {@code factory.setFeature} 的输入影响后续处理
     * @return 解析后的空办理人策略BPMN结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private Document parse(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            return factory.newDocumentBuilder().parse(
                    new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalArgumentException("BPMN XML 无法解析", error);
        }
    }

    /**
     * 读取键值配置，供后续规则或接口处理使用。
     *
     * @param value 待读取映射的原始输入，结果供调用方继续使用
     * @param nodeId 节点ID，后续用于读取映射时定位或关联目标
     * @return 映射键值结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> readMap(String value, String nodeId) {
        if (!StringUtils.hasText(value)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(value, Map.class);
        } catch (Exception error) {
            throw new IllegalArgumentException(nodeId + " 的 assigneeConfig 不是合法 JSON", error);
        }
    }

    /**
     * 处理首个元素，并将结果传给后续步骤。
     *
     * @param document 文档，供本方法处理首个元素时使用
     * @param localName 本地名称，后续用于处理首个元素时匹配或展示
     * @return 处理后的首个元素结果，供调用方继续处理
     */
    private Element firstElement(Document document, String localName) {
        NodeList nodes = document.getElementsByTagNameNS("*", localName);
        return nodes.getLength() == 0 ? null : (Element) nodes.item(0);
    }

    /**
     * 生成属性文本，供后续匹配或展示。
     *
     * @param owner 归属方，供本方法处理属性时使用
     * @param name 名称，后续用于处理属性时匹配或展示
     * @return 处理后的属性文本，供调用方比较或展示
     */
    private String property(Element owner, String name) {
        if (owner == null) {
            return null;
        }
        for (Node child = owner.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element extension)
                    || !"extensionElements".equals(extension.getLocalName())) {
                continue;
            }
            NodeList properties = extension.getElementsByTagNameNS("*", "property");
            for (int i = 0; i < properties.getLength(); i++) {
                Element property = (Element) properties.item(i);
                if (name.equals(property.getAttribute("name"))) {
                    return property.getAttribute("value");
                }
            }
        }
        return null;
    }

    /**
     * 生成属性文本，供后续匹配或展示。
     *
     * @param element 元素，供本方法处理属性时使用
     * @param localName 本地名称，后续用于处理属性时匹配或展示
     * @return 处理后的属性文本，供调用方比较或展示
     */
    private String attribute(Element element, String localName) {
        if (element.hasAttribute(localName)) {
            return element.getAttribute(localName);
        }
        for (int i = 0; i < element.getAttributes().getLength(); i++) {
            Node attribute = element.getAttributes().item(i);
            if (localName.equals(attribute.getLocalName())) {
                return attribute.getNodeValue();
            }
        }
        return null;
    }

    /**
     * 添加用户集合；结果供后续流程传递或持久化。
     *
     * @param target 目标，供本方法添加用户集合时使用
     * @param raw 待添加用户集合的原始输入，结果供调用方继续使用
     */
    private void addUsers(List<PersonPrincipal> target, Object raw) {
        values(raw).forEach(value -> {
            if (!value.contains("${") && !value.contains("#{")) {
                target.add(PersonPrincipal.user(value));
            }
        });
    }

    /**
     * 添加分组集合；结果供后续流程传递或持久化。
     *
     * @param target 目标，供本方法添加分组集合时使用
     * @param raw 待添加分组集合的原始输入，结果供调用方继续使用
     * @param forceRole {@code force}角色，供本方法添加分组集合时使用
     */
    private void addGroups(List<PersonPrincipal> target, Object raw, boolean forceRole) {
        values(raw).forEach(value -> {
            boolean role = forceRole || value.startsWith("ROLE_");
            target.add(new PersonPrincipal(
                    role ? PersonPrincipalType.ROLE : PersonPrincipalType.GROUP,
                    role && value.startsWith("ROLE_") ? value.substring(5) : value));
        });
    }

    /**
     * 整理值集合数据，供调用方遍历或继续处理。
     *
     * @param raw 待处理值集合的原始输入，结果供调用方继续使用
     * @return 空办理人策略BPMN校验器集合，供调用方遍历或展示
     */
    private List<String> values(Object raw) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        if (raw instanceof Iterable<?> iterable) {
            iterable.forEach(value -> add(values, value));
        } else if (raw != null) {
            for (String value : String.valueOf(raw).split(",")) {
                add(values, value);
            }
        }
        return List.copyOf(values);
    }

    /**
     * 添加空办理人策略BPMN；结果供后续流程传递或持久化。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param raw 待添加空办理人策略BPMN的原始输入，结果供调用方继续使用
     */
    private void add(LinkedHashSet<String> values, Object raw) {
        String value = raw == null ? null : String.valueOf(raw).trim();
        if (StringUtils.hasText(value)) {
            values.add(value);
        }
    }

    /**
     * 将输入转换为文本，供后续校验、映射或展示使用。
     *
     * @param value 待处理文本的原始输入，结果供调用方继续使用
     * @return 处理后的文本文本，供调用方比较或展示
     */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 负责设置{@code like}的业务处理；协调校验、状态变化及后续结果传递。
     */
    private static final class SetLike {
        /**
         * 判断动态条件是否成立，供调用方选择后续分支。
         *
         * @param type 类型标识，决定后续动态采用的处理分支
         * @return 动态条件成立时为 true，否则为 false
         */
        private static boolean dynamic(String type) {
            return java.util.Set.of("resolver", "interface", "node_reference")
                    .contains(type == null ? "" : type.toLowerCase(Locale.ROOT));
        }
    }
}
