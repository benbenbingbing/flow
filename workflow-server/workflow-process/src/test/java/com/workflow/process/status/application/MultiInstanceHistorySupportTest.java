package com.workflow.process.status.application;

import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 多实例自动关闭记录的判定、聚合与文案规则。 */
class MultiInstanceHistorySupportTest {

    private record Item(String nodeId, Date startTime, Date endTime, String reason) {
    }

    @Test
    void summaryWordingDependsOnWhetherNodeHasRealHandledRecord() {
        assertEquals("其余 2 个并行任务自动取消（节点已完成）",
                MultiInstanceHistorySupport.summaryComment(2, true));
        assertEquals("1 个并行任务自动取消（节点已结束）",
                MultiInstanceHistorySupport.summaryComment(1, false));
        assertTrue(MultiInstanceHistorySupport.isAutoClosed("MI_END"));
        assertFalse(MultiInstanceHistorySupport.isAutoClosed("completed"));
    }

    @Test
    void groupsSiblingTasksByNodeAndCompletionMomentButKeepsReworkRoundSeparate() {
        Date firstRound = new Date(10_000);
        Date secondRound = new Date(70_000);
        List<Item> items = List.of(
                new Item("review", new Date(9_000), firstRound, "MI_END"),
                new Item("review", new Date(9_100), new Date(10_400), "MI_END"),
                new Item("review", new Date(9_000), firstRound, null),
                new Item("other", new Date(9_000), firstRound, "MI_END"),
                new Item("review", new Date(60_000), secondRound, "MI_END"));

        var groups = MultiInstanceHistorySupport.groupAutoClosed(
                items,
                Item::nodeId,
                Item::startTime,
                Item::endTime,
                item -> MultiInstanceHistorySupport.isAutoClosed(item.reason()));

        assertEquals(3, groups.size());
        var reviewFirst = groups.stream()
                .filter(group -> "review".equals(group.nodeId()))
                .filter(group -> group.count() == 2)
                .findFirst().orElseThrow();
        assertEquals(new Date(9_000), reviewFirst.startTime());
        assertEquals(new Date(10_400), reviewFirst.endTime());

        var rework = groups.stream()
                .filter(group -> secondRound.equals(group.endTime()))
                .findFirst().orElseThrow();
        assertEquals("review", rework.nodeId());
        assertEquals(1, rework.count());

        var other = groups.stream()
                .filter(group -> "other".equals(group.nodeId()))
                .findFirst().orElseThrow();
        assertEquals(1, other.count());
    }

    @Test
    void ignoresNullNodeIdAndEmptyReasonItems() {
        List<Item> items = List.of(
                new Item(null, new Date(1), new Date(2), "MI_END"),
                new Item("review", new Date(1), new Date(2), null));
        assertTrue(MultiInstanceHistorySupport.groupAutoClosed(
                items, Item::nodeId, Item::startTime, Item::endTime,
                item -> MultiInstanceHistorySupport.isAutoClosed(item.reason())).isEmpty());
    }
}
