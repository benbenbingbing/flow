package com.workflow.process.task.application.nextapproval.model;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 审批人改选的相对组织规则。办理时从参照人员的当前组织归属定位候选部门或组织。
 *
 * @param subject 确定使用哪个人的组织归属
 * @param anchor 使用该人的所属部门或所属组织作为查找起点
 * @param lookup 从起点选择本级、直接上级或最近的指定业务层级
 * @param businessLevelCode 按组织业务层级查找时使用的字典编码
 */
public record RelativeOrganizationScope(
        Subject subject, Anchor anchor, Lookup lookup, String businessLevelCode) {

    public enum Subject { FIXED_USER, PROCESS_INITIATOR, APPROVAL_OPERATOR }
    public enum Anchor { DEPARTMENT, ORGANIZATION }
    public enum Lookup { SELF, PARENT, BUSINESS_LEVEL }

    /**
     * 发布和运行时共用此校验，禁止缺失配置扩大改选权限。
     *
     * @param rule 归一化后的单条人员范围，values 仅用于指定用户
     * @return 可直接用于查询组织的规则
     * @throws IllegalArgumentException 参照人员、查找规则或必要参数缺失时抛出
     */
    public static RelativeOrganizationScope read(Map<String, ?> rule) {
        Subject subject = required(Subject.class, rule.get("subject"), "参照人员");
        Anchor anchor = required(Anchor.class, rule.get("anchor"), "查找起点");
        Lookup lookup = required(Lookup.class, rule.get("lookup"), "查找方式");
        if (subject == Subject.FIXED_USER
                && (!(rule.get("values") instanceof List<?> users)
                || users.size() != 1 || text(users.get(0)).isEmpty())) {
            throw new IllegalArgumentException("相对组织人员必须选择一名指定用户");
        }
        String levelCode = lookup == Lookup.BUSINESS_LEVEL ? text(rule.get("businessLevelCode")) : "";
        if (lookup == Lookup.BUSINESS_LEVEL && levelCode.isEmpty()) {
            throw new IllegalArgumentException("相对组织人员请选择业务层级");
        }
        return new RelativeOrganizationScope(subject, anchor, lookup, levelCode);
    }

    private static <T extends Enum<T>> T required(Class<T> type, Object value, String label) {
        try {
            return Enum.valueOf(type, text(value).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("相对组织人员的" + label + "无效");
        }
    }

    private static String text(Object value) {
        return value instanceof String string ? string.trim() : "";
    }
}
