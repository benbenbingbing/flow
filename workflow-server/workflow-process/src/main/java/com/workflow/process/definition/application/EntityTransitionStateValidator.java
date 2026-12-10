package com.workflow.process.definition.application;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * 发布时检查并发分支写实体状态和字段。
 *
 * <p>状态冲突只作为发布提示输出，不再阻断发布：分叉是否真的并发取决于连线条件，
 * 而条件里可以嵌业务接口调用，静态分析无法证明条件互斥，一律阻断会让正常的互斥配置
 * 永远发不出去。字段赋值仍按原规则抛出，因为同一字段被两条并行分支写入不同值是确定的数据错误。</p>
 */
public final class EntityTransitionStateValidator {
    private static final String BPMN = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    private static final String FLOWABLE = "http://flowable.org/bpmn";

    /**
     * 封装一条连线的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param flowId 连线 ID，用于在提示里定位具体是哪一条出线
     * @param target 连线目标节点 ID，保存在对象中供后续校验、查询或展示
     * @param values 该连线写入的值集合，供并行分支之间比较是否存在竞争
     */
    private record Edge<T>(String flowId, String target, Set<T> values) { }

    /**
     * 分支图索引；状态检查需要同时读取节点、连线元素和入线计数。
     *
     * @param nodes 节点 ID 到 BPMN 元素的索引，用于读取节点类型与名称
     * @param flows 连线 ID 到 BPMN 元素的索引，用于读取连线名称和状态展示名
     * @param outgoing 源节点 ID 到出线的索引
     * @param incoming 目标节点 ID 到入线数量的索引，用于识别同步汇合点
     */
    private record Graph(Map<String, Element> nodes,
                         Map<String, Element> flows,
                         Map<String, List<Edge<String>>> outgoing,
                         Map<String, Integer> incoming) { }

    /** 固定值用规范化 JSON 比较（含清空的 null）；动态写入由每条分支触发时的上下文决定。 */
    public record FieldWrite(String fixedValue, boolean dynamic) { }

    /**
     * 一条分叉出线会造成的状态写入；用于把冲突定位到具体连线。
     *
     * @param flowId 分叉节点直接出线的 ID，提示里据此定位需要修改的连线
     * @param flowName 连线名称，设计器未命名时为空
     * @param targetId 该出线的目标节点 ID
     * @param targetName 该出线的目标节点名称，为空时回退为 ID，便于用户按节点名找到位置
     * @param statusCode 该出线自身配置的状态码，未配置时为空
     * @param statusName 该出线自身的状态展示名，未配置时为空
     * @param downstreamStatusCount 该出线下游（含子流程内部）另有几个不同状态参与竞争
     */
    public record Branch(String flowId, String flowName, String targetId, String targetName,
                         String statusCode, String statusName, int downstreamStatusCount) { }

    /**
     * 一个分叉节点的状态并发写入提示。
     *
     * @param elementId 分叉节点 ID，作为预检问题的定位元素
     * @param elementType 分叉节点 BPMN 类型，用于区分用户任务、并行网关等载体
     * @param elementName 分叉节点名称，为空时回退为 ID
     * @param branches 参与竞争的分支；至少两条
     */
    public record SplitWrite(String elementId, String elementType, String elementName,
                             List<Branch> branches) { }

    /**
     * 初始化实体状态校验器；工具类不允许实例化。
     */
    private EntityTransitionStateValidator() { }

    /**
     * 检查并发分支是否会把同一实体写成不同状态，返回可定位到分叉节点的提示数据。
     *
     * <p>本方法不抛出业务异常：状态并发写入在运行期是否发生取决于连线条件，
     * 静态分析无法判定，因此结果交由发布预检降级为提示，而不是阻断发布。</p>
     *
     * @param bpmnXml 待检查的 BPMN XML，通常为净化后的部署 XML
     * @return 冲突列表；无冲突时返回空列表，解析失败抛 {@link IllegalArgumentException}
     */
    public static List<SplitWrite> inspect(String bpmnXml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            return inspect(factory.newDocumentBuilder().parse(new InputSource(new StringReader(bpmnXml))));
        } catch (Exception exception) {
            throw new IllegalArgumentException("无法解析流程 XML 以检查连线状态", exception);
        }
    }

    /**
     * 检查并发分支的状态写入冲突，输入为已解析的 BPMN 文档。
     *
     * @param document BPMN 文档，供本方法读取节点、连线和状态配置
     * @return 冲突列表；无冲突时返回空列表
     */
    public static List<SplitWrite> inspect(Document document) {
        Graph graph = graph(document);
        List<SplitWrite> findings = new ArrayList<>();
        for (var entry : graph.outgoing().entrySet()) {
            Element split = graph.nodes().get(entry.getKey());
            // 排他网关按顺序只命中最先成立的一条，不会同时出多条令牌，天然没有并发写。
            if (entry.getValue().size() < 2 || split == null
                    || "exclusiveGateway".equals(split.getLocalName())) continue;
            Set<String> joins = joins(entry.getValue(), graph);
            List<Set<String>> branchStatuses = new ArrayList<>();
            List<Branch> branches = new ArrayList<>();
            for (Edge<String> edge : entry.getValue()) {
                Set<String> statuses = collect(edge, graph, joins);
                branchStatuses.add(statuses);
                branches.add(branch(edge, graph, statuses));
            }
            if (!hasConflict(branchStatuses)) continue;
            findings.add(new SplitWrite(entry.getKey(), split.getLocalName(),
                    name(split, entry.getKey()), branches));
        }
        return findings;
    }

    /**
     * 按字段分别比较并发分支上的写入；相同固定值可并行，不同字段互不冲突。
     * 同一字段涉及动态赋值时无法保证各分支取值一致，需移至汇合后。
     *
     * <p>字段赋值是确定的数据错误，因此保持抛出异常的阻断语义。</p>
     */
    public static void validateFieldAssignments(Document document, Map<String, Map<String, Set<FieldWrite>>> writes) {
        Set<String> fields = new HashSet<>();
        writes.values().forEach(values -> fields.addAll(values.keySet()));
        for (String field : fields) validate(document,
                flow -> writes.getOrDefault(flow.getAttribute("id"), Map.of()).getOrDefault(field, Set.of()),
                (left, right) -> left.dynamic() || right.dynamic() || !Objects.equals(left.fixedValue(), right.fixedValue()),
                "并行分支字段赋值冲突（" + field + "）");
    }

    private static <T> void validate(Document document, Function<Element, Set<T>> values,
                                     BiPredicate<T, T> conflicts, String conflictMessage) {
        Map<String, Element> nodes = new HashMap<>();
        Map<String, List<Edge<T>>> outgoing = new HashMap<>();
        Map<String, Integer> incoming = new HashMap<>();
        NodeList all = document.getElementsByTagNameNS(BPMN, "*");
        for (int i = 0; i < all.getLength(); i++) {
            Element element = (Element) all.item(i);
            String id = element.getAttribute("id");
            nodes.put(id, element);
            if ("sequenceFlow".equals(element.getLocalName())) {
                String target = element.getAttribute("targetRef");
                outgoing.computeIfAbsent(element.getAttribute("sourceRef"), k -> new ArrayList<>())
                        .add(new Edge<>(id, target, values.apply(element)));
                incoming.merge(target, 1, Integer::sum);
            }
        }
        for (var entry : outgoing.entrySet()) {
            Element split = nodes.get(entry.getKey());
            if (entry.getValue().size() < 2 || split == null
                    || "exclusiveGateway".equals(split.getLocalName())) continue;
            // 连到所有分支共同可达的同步网关后，状态写入已回到顺序区域。
            // 不能遇到任意 join 就停，否则嵌套并行中会漏检外层竞争。
            Set<String> common = null;
            for (Edge<T> edge : entry.getValue()) {
                Set<String> reachable = reachable(edge.target(), outgoing, Set.of());
                if (common == null) common = reachable; else common.retainAll(reachable);
            }
            Set<String> joins = new HashSet<>();
            if (common != null) for (String id : common) {
                Element node = nodes.get(id);
                if (node != null && incoming.getOrDefault(id, 0) > 1
                        && Set.of("parallelGateway", "inclusiveGateway").contains(node.getLocalName())) joins.add(id);
            }
            List<Set<T>> branchStates = new ArrayList<>();
            for (Edge<T> edge : entry.getValue()) {
                Set<T> states = new HashSet<>();
                states.addAll(edge.values());
                for (String id : reachable(edge.target(), outgoing, joins)) {
                    if (joins.contains(id)) continue;
                    Element node = nodes.get(id);
                    if (node != null && "subProcess".equals(node.getLocalName())) {
                        NodeList innerFlows = node.getElementsByTagNameNS(BPMN, "sequenceFlow");
                        for (int inner = 0; inner < innerFlows.getLength(); inner++) {
                            states.addAll(values.apply((Element) innerFlows.item(inner)));
                        }
                    }
                    for (Edge<T> downstream : outgoing.getOrDefault(id, List.of())) {
                        states.addAll(downstream.values());
                    }
                }
                branchStates.add(states);
            }
            for (int i = 0; i < branchStates.size(); i++) for (int j = i + 1; j < branchStates.size(); j++) {
                for (T left : branchStates.get(i)) for (T right : branchStates.get(j)) {
                    if (conflicts.test(left, right)) throw new IllegalArgumentException(
                            conflictMessage + ": " + entry.getKey() + "，请把冲突回写移至汇合后的连线");
                }
            }
        }
    }

    /**
     * 为状态检查建立分支图索引，状态值直接从连线的扩展属性读取。
     *
     * @param document BPMN 文档，供本方法收集节点与连线
     * @return 分支图索引，供可达性与冲突计算复用
     */
    private static Graph graph(Document document) {
        Map<String, Element> nodes = new HashMap<>();
        Map<String, Element> flows = new HashMap<>();
        Map<String, List<Edge<String>>> outgoing = new HashMap<>();
        Map<String, Integer> incoming = new HashMap<>();
        NodeList all = document.getElementsByTagNameNS(BPMN, "*");
        for (int i = 0; i < all.getLength(); i++) {
            Element element = (Element) all.item(i);
            String id = element.getAttribute("id");
            nodes.put(id, element);
            if (!"sequenceFlow".equals(element.getLocalName())) continue;
            flows.put(id, element);
            String status = status(element);
            outgoing.computeIfAbsent(element.getAttribute("sourceRef"), k -> new ArrayList<>())
                    .add(new Edge<>(id, element.getAttribute("targetRef"),
                            status.isBlank() ? Set.of() : Set.of(status)));
            incoming.merge(element.getAttribute("targetRef"), 1, Integer::sum);
        }
        return new Graph(nodes, flows, outgoing, incoming);
    }

    /**
     * 找出各分支共同可达的同步汇合网关；其后的连线已回到顺序区域，不参与并发比较。
     *
     * @param outflows 分叉节点的全部出线
     * @param graph 分支图索引
     * @return 同步汇合网关 ID 集合，可能为空
     */
    private static Set<String> joins(List<Edge<String>> outflows, Graph graph) {
        Set<String> common = null;
        for (Edge<String> edge : outflows) {
            Set<String> reachable = reachable(edge.target(), graph.outgoing(), Set.of());
            if (common == null) common = reachable; else common.retainAll(reachable);
        }
        Set<String> joins = new HashSet<>();
        if (common == null) return joins;
        for (String id : common) {
            Element node = graph.nodes().get(id);
            if (node != null && graph.incoming().getOrDefault(id, 0) > 1
                    && Set.of("parallelGateway", "inclusiveGateway").contains(node.getLocalName())) joins.add(id);
        }
        return joins;
    }

    /**
     * 收集一条分支沿途可能写入的状态；子流程内部连线整体计入外层分支。
     *
     * @param edge 分叉节点的一条出线
     * @param graph 分支图索引
     * @param joins 同步汇合网关集合，遇到即停止向下收集
     * @return 该分支可能写入的状态码集合，供分支之间比较
     */
    private static Set<String> collect(Edge<String> edge, Graph graph, Set<String> joins) {
        Set<String> statuses = new HashSet<>(edge.values());
        for (String id : reachable(edge.target(), graph.outgoing(), joins)) {
            if (joins.contains(id)) continue;
            Element node = graph.nodes().get(id);
            if (node != null && "subProcess".equals(node.getLocalName())) {
                NodeList innerFlows = node.getElementsByTagNameNS(BPMN, "sequenceFlow");
                for (int inner = 0; inner < innerFlows.getLength(); inner++) {
                    String innerStatus = status((Element) innerFlows.item(inner));
                    if (!innerStatus.isBlank()) statuses.add(innerStatus);
                }
            }
            for (Edge<String> downstream : graph.outgoing().getOrDefault(id, List.of())) {
                statuses.addAll(downstream.values());
            }
        }
        return statuses;
    }

    /**
     * 判断分支之间是否存在状态差异；任一分支对存在不相等的状态即视为冲突。
     *
     * <p>只比较不同分支之间的值，单条分支自身写入多个状态不算冲突，
     * 这与运行时“同一令牌顺序经过多条连线”的语义一致。</p>
     *
     * @param branches 各分支可能写入的状态集合
     * @return 存在跨分支的不相等状态时为 true
     */
    private static boolean hasConflict(List<Set<String>> branches) {
        for (int i = 0; i < branches.size(); i++) for (int j = i + 1; j < branches.size(); j++) {
            for (String left : branches.get(i)) for (String right : branches.get(j)) {
                if (!left.equals(right)) return true;
            }
        }
        return false;
    }

    /**
     * 把一条出线整理成可展示的分支信息，供提示里定位到具体连线与目标节点。
     *
     * @param edge 分叉节点的一条出线
     * @param graph 分支图索引
     * @param statuses 该分支可能写入的状态集合
     * @return 分支展示数据
     */
    private static Branch branch(Edge<String> edge, Graph graph, Set<String> statuses) {
        Element flow = graph.flows().get(edge.flowId());
        Element target = graph.nodes().get(edge.target());
        String own = edge.values().stream().findFirst().orElse("");
        // 该出线自身没配状态时，冲突来自下游连线；此时用剩余状态数量提示用户往下游找。
        int downstream = Math.max(statuses.size() - (own.isBlank() ? 0 : 1), 0);
        return new Branch(edge.flowId(),
                flow == null ? "" : text(flow.getAttribute("name")),
                edge.target(),
                target == null ? edge.target() : name(target, edge.target()),
                own,
                flow == null || own.isBlank() ? "" : property(flow, "entityStatusName"),
                downstream);
    }

    /**
     * 有环流程也只访问一次节点；终点和同步网关作为遍历边界。
     *
     * @param start 遍历起点
     * @param graph 分支图索引
     * @param stops 需要停止继续下探的节点集合
     * @return 可达节点 ID 集合，含起点自身
     */
    private static <T> Set<String> reachable(String start, Map<String, List<Edge<T>>> graph, Set<String> stops) {
        Set<String> visited = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        queue.add(start);
        while (!queue.isEmpty()) {
            String id = queue.removeFirst();
            if (!visited.add(id) || stops.contains(id)) continue;
            for (Edge<T> edge : graph.getOrDefault(id, List.of())) queue.addLast(edge.target());
        }
        return visited;
    }

    /**
     * 读取连线写入的实体状态码；未配置状态时返回空串。
     *
     * @param flow 连线元素
     * @return 状态码，供后续比较或展示
     */
    private static String status(Element flow) {
        return property(flow, "entityStatusCode");
    }

    /**
     * 读取连线扩展属性值，用于状态码、状态展示名等发布期配置。
     *
     * @param flow 连线元素
     * @param propertyName 扩展属性名
     * @return 属性值；不存在时返回空串
     */
    private static String property(Element flow, String propertyName) {
        NodeList properties = flow.getElementsByTagNameNS(FLOWABLE, "property");
        for (int i = 0; i < properties.getLength(); i++) {
            Element property = (Element) properties.item(i);
            if (propertyName.equals(property.getAttribute("name"))) {
                return text(property.getAttribute("value"));
            }
        }
        return "";
    }

    /**
     * 读取节点展示名称；BPMN 未命名时回退为 ID，保证提示里始终能定位到节点。
     *
     * @param element BPMN 节点元素
     * @param fallback 名称为空时使用的 ID
     * @return 节点展示名
     */
    private static String name(Element element, String fallback) {
        String name = text(element.getAttribute("name"));
        return name.isBlank() ? fallback : name;
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }
}
