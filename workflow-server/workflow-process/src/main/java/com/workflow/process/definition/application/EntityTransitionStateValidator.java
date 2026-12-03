package com.workflow.process.definition.application;

import org.w3c.dom.*;
import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** 发布时检查并发写状态；互斥网关允许不同结果，汇合后的顺序状态也允许不同。 */
public final class EntityTransitionStateValidator {
    private static final String BPMN = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    /**
     * 封装边的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param target 目标，保存在对象中供后续校验、查询或展示
     * @param values 当前边写入的值集合，供并行分支之间比较是否存在竞争
     */
    private record Edge<T>(String target, Set<T> values) { }

    /** 固定值用规范化 JSON 比较（含清空的 null）；动态写入由每条分支触发时的上下文决定。 */
    public record FieldWrite(String fixedValue, boolean dynamic) { }
    /**
     * 初始化实体{@code transition}状态校验器，保存构造参数供后续方法使用。
     */
    private EntityTransitionStateValidator() { }

    /**
     * 校验实体{@code transition}状态；不满足约束时阻止后续处理。
     *
     * @param document 文档，供本方法校验实体{@code transition}状态时使用
     */
    static void validate(Document document) {
        validate(document, flow -> {
            String value = status(flow);
            return value.isBlank() ? Set.of() : Set.of(value);
        }, (left, right) -> !left.equals(right), "并行分支业务状态冲突");
    }

    /**
     * 按字段分别比较并发分支上的写入；相同固定值可并行，不同字段互不冲突。
     * 同一字段涉及动态赋值时无法保证各分支取值一致，需移至汇合后。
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
            nodes.put(element.getAttribute("id"), element);
            if ("sequenceFlow".equals(element.getLocalName())) {
                String target = element.getAttribute("targetRef");
                outgoing.computeIfAbsent(element.getAttribute("sourceRef"), k -> new ArrayList<>())
                        .add(new Edge<>(target, values.apply(element)));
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
     * 有环流程也只访问一次节点；终点和同步网关作为遍历边界。
     *
     * @param start 启动，作为 {@code queue.add} 的输入影响后续处理
     * @param graph 图，供本方法处理{@code reachable}时使用
     * @param stops {@code stops}，供本方法处理{@code reachable}时使用
     * @return 实体{@code transition}状态校验器集合，供调用方遍历或展示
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
     * 生成状态文本，供后续匹配或展示。
     *
     * @param flow 流程，供本方法处理状态时使用
     * @return 处理后的状态文本，供调用方比较或展示
     */
    private static String status(Element flow) {
        NodeList properties = flow.getElementsByTagNameNS("http://flowable.org/bpmn", "property");
        for (int i = 0; i < properties.getLength(); i++) {
            Element property = (Element) properties.item(i);
            if ("entityStatusCode".equals(property.getAttribute("name"))) return property.getAttribute("value").trim();
        }
        return "";
    }
}
