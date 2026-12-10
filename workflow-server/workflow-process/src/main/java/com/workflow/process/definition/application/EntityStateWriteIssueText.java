package com.workflow.process.definition.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 连线状态并发写入的提示文案。
 *
 * <p>提示要能让管理员直接从文字里认出“哪个节点、哪几条出线、分别写了什么状态”，
 * 否则只给节点 ID 的提示等于没有提示。文案集中在此处，便于单独覆盖提示质量。</p>
 */
final class EntityStateWriteIssueText {

    /** 稳定问题码；预检问题、前端提示与日志排查都按该码识别。 */
    static final String CODE = "ENTITY_STATE_WRITE_CONFLICT";

    /** 提示里最多展开的分支数量，超出部分只给总数，避免长流程把消息撑爆。 */
    private static final int MAX_BRANCHES = 3;

    private static final Map<String, String> TYPE_LABELS = Map.ofEntries(
            Map.entry("userTask", "用户任务"),
            Map.entry("serviceTask", "服务任务"),
            Map.entry("sendTask", "发送任务"),
            Map.entry("receiveTask", "接收任务"),
            Map.entry("manualTask", "人工任务"),
            Map.entry("businessRuleTask", "规则任务"),
            Map.entry("scriptTask", "脚本任务"),
            Map.entry("callActivity", "调用活动"),
            Map.entry("subProcess", "子流程"),
            Map.entry("task", "任务"),
            Map.entry("parallelGateway", "并行网关"),
            Map.entry("inclusiveGateway", "包容网关"),
            Map.entry("exclusiveGateway", "排他网关"),
            Map.entry("startEvent", "开始事件"),
            Map.entry("endEvent", "结束事件"));

    private EntityStateWriteIssueText() { }

    /**
     * 生成可定位的问题说明。
     *
     * @param write 某个分叉节点的状态写入快照
     * @return 面向管理员的提示文本，包含节点名称、类型与各出线的状态
     */
    static String message(EntityTransitionStateValidator.SplitWrite write) {
        List<String> parts = new ArrayList<>();
        for (var branch : write.branches().stream().limit(MAX_BRANCHES).toList()) {
            parts.add(branchText(branch));
        }
        if (write.branches().size() > MAX_BRANCHES) {
            parts.add("等 " + write.branches().size() + " 条出线");
        }
        return "「" + write.elementName() + "」(" + typeLabel(write.elementType()) + ") 的 "
                + write.branches().size() + " 条出线会让同一实体写入不同状态："
                + String.join("、", parts)
                + "。这些条件同时成立时多条连线都会执行，最终状态取决于连线在流程文件中的排列顺序。";
    }

    /**
     * 生成修复建议；措辞要同时给出“改结构”和“改配置”两条可行路径。
     *
     * @return 修复建议文本
     */
    static String suggestion() {
        return "需要互斥请改用排他网关承载条件；确属并行时，把各分支状态统一为同一值，或把状态配置移到汇合之后的连线";
    }

    /**
     * 描述单条出线的状态写入；出线自身未配状态时提示冲突来自下游连线。
     *
     * @param branch 分叉节点的一条出线
     * @return 单条出线的说明片段
     */
    private static String branchText(EntityTransitionStateValidator.Branch branch) {
        String target = branch.targetName().isBlank() ? branch.flowId() : branch.targetName();
        if (!branch.statusCode().isBlank()) {
            String label = branch.statusName().isBlank() ? branch.statusCode() : branch.statusName();
            return "→「" + target + "」写「" + label + "」";
        }
        if (branch.downstreamStatusCount() > 0) {
            return "→「" + target + "」的下游连线（" + branch.downstreamStatusCount() + " 个不同状态）";
        }
        return "→「" + target + "」";
    }

    private static String typeLabel(String elementType) {
        return TYPE_LABELS.getOrDefault(elementType, elementType);
    }
}
