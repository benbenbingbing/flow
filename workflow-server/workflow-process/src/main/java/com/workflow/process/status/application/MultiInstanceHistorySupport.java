package com.workflow.process.status.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 多实例节点提前结束时，Flowable 会删除其余并行任务并写入删除原因 MI_END。
 * 业务审批历史不逐条展示这些任务，而是在节点维度聚合为一条“自动关闭”汇总记录，
 * 节点有真实办理记录时标记节点已完成，否则兜底为节点已结束。
 */
public final class MultiInstanceHistorySupport {

    /** 同一次节点完成触发的并行任务关闭时间应非常接近，聚类窗口避免拆成多条汇总。 */
    private static final long COMPLETION_CLUSTER_WINDOW_MILLIS = 2000L;

    private MultiInstanceHistorySupport() {
    }

    /** 判断删除原因是否属于多实例自动关闭。 */
    public static boolean isAutoClosed(String deleteReason) {
        return ProcessEndReason.isMultiInstanceEnd(deleteReason);
    }

    /**
     * 生成聚合汇总文案。
     *
     * @param count         自动取消的并行任务数量
     * @param nodeCompleted 节点是否存在真实办理记录并已完成
     * @return 例如“其余 2 个并行任务自动取消（节点已完成）”
     */
    public static String summaryComment(int count, boolean nodeCompleted) {
        return nodeCompleted
                ? "其余 " + count + " 个并行任务自动取消（节点已完成）"
                : count + " 个并行任务自动取消（节点已结束）";
    }

    /**
     * 同一节点同一次关闭的自动关闭记录分组。
     *
     * @param nodeId    节点标识
     * @param items     组内自动关闭记录
     * @param startTime 组内最早开始时间
     * @param endTime   组内最晚结束时间
     */
    public record AutoClosedGroup<T>(String nodeId, List<T> items, Date startTime, Date endTime) {
        public int count() {
            return items.size();
        }
    }

    /**
     * 按节点与同一次关闭时刻聚合自动关闭记录，返回按结束时间升序的分组。
     * 不同轮次进入同一节点（例如驳回重办）结束时刻相隔较远，会拆成不同分组。
     *
     * @param items        候选记录
     * @param nodeIdOf     节点标识提取
     * @param startTimeOf  开始时间提取
     * @param endTimeOf    结束时间提取
     * @param autoClosedOf 是否自动关闭判定
     * @param <T>          记录类型
     * @return 聚合后的自动关闭分组
     */
    public static <T> List<AutoClosedGroup<T>> groupAutoClosed(
            List<T> items,
            Function<T, String> nodeIdOf,
            Function<T, Date> startTimeOf,
            Function<T, Date> endTimeOf,
            Predicate<T> autoClosedOf) {
        Map<String, List<T>> byNode = new LinkedHashMap<>();
        for (T item : items) {
            if (item == null || !autoClosedOf.test(item)) continue;
            String nodeId = nodeIdOf.apply(item);
            if (nodeId == null) continue;
            byNode.computeIfAbsent(nodeId, key -> new ArrayList<>()).add(item);
        }

        List<AutoClosedGroup<T>> groups = new ArrayList<>();
        for (Map.Entry<String, List<T>> entry : byNode.entrySet()) {
            List<T> nodeItems = new ArrayList<>(entry.getValue());
            nodeItems.sort(Comparator.comparing(
                    (T item) -> endTimeOf.apply(item),
                    Comparator.nullsLast(Comparator.naturalOrder())));
            List<T> current = new ArrayList<>();
            Date currentStart = null;
            Date currentEnd = null;
            for (T item : nodeItems) {
                Date start = startTimeOf.apply(item);
                Date end = endTimeOf.apply(item);
                if (!current.isEmpty() && !withinCluster(currentEnd, end)) {
                    groups.add(new AutoClosedGroup<>(entry.getKey(), List.copyOf(current), currentStart, currentEnd));
                    current = new ArrayList<>();
                    currentStart = null;
                    currentEnd = null;
                }
                current.add(item);
                currentStart = earliest(currentStart, start);
                currentEnd = latest(currentEnd, end);
            }
            if (!current.isEmpty()) {
                groups.add(new AutoClosedGroup<>(entry.getKey(), List.copyOf(current), currentStart, currentEnd));
            }
        }
        groups.sort(Comparator.comparing(
                AutoClosedGroup::endTime,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return groups;
    }

    private static boolean withinCluster(Date previousEnd, Date nextEnd) {
        if (previousEnd == null || nextEnd == null) return true;
        return Math.abs(nextEnd.getTime() - previousEnd.getTime()) <= COMPLETION_CLUSTER_WINDOW_MILLIS;
    }

    private static Date earliest(Date left, Date right) {
        if (left == null) return right;
        if (right == null) return left;
        return left.before(right) ? left : right;
    }

    private static Date latest(Date left, Date right) {
        if (left == null) return right;
        if (right == null) return left;
        return left.after(right) ? left : right;
    }
}
