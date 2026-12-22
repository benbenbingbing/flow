package com.workflow.process.task.domain;

/**
 * 待办优先级统一口径。
 *
 * <p>流程默认优先级与节点显式优先级只允许使用三档标准值，避免不同入口写入
 * 难以解释的任意数值；运行时展示阈值仍按 80/60 分段，兼容历史默认值 50
 * 自然落入“普通”。</p>
 */
public final class TaskPriority {

    /** 普通：未配置时的兜底档位，首页显示灰色“普通”。 */
    public static final int NORMAL = 20;
    /** 高：首页显示黄色“高”。 */
    public static final int HIGH = 60;
    /** 紧急：首页显示红色“紧急”。 */
    public static final int URGENT = 90;
    public static final int MIN = 0;
    public static final int MAX = 100;

    private TaskPriority() {
    }

    /**
     * 校验流程或节点配置中保存的标准档位。
     *
     * @param value 待校验的优先级数值
     * @param label 出错时指示的配置项名称
     * @return 合法时返回原数值
     */
    public static int requireSelectable(Integer value, String label) {
        if (value == null || (value != NORMAL && value != HIGH && value != URGENT)) {
            throw new IllegalArgumentException(
                    label + "配置无效，只能选择普通(20)、高(60)或紧急(90)");
        }
        return value;
    }

    /**
     * 校验 BPMN 节点上显式写入的优先级属性，允许 0-100 的历史数值以兼容外部流程定义。
     *
     * @param raw 节点 priority 属性原文
     * @param nodeLabel 节点名称或 ID，用于定位错误
     * @return 合法时返回整数值
     */
    public static int requireValidNodeValue(String raw, String nodeLabel) {
        try {
            int value = Integer.parseInt(raw.trim());
            if (value < MIN || value > MAX) {
                throw new NumberFormatException("out of range");
            }
            return value;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(
                    "TASK_PRIORITY_INVALID: 节点[" + nodeLabel + "]的待办优先级无效，必须为 0-100 的整数",
                    exception);
        }
    }
}
