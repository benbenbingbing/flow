package com.workflow.port.system.model.identity;

import java.util.List;

/**
 * 人员交接选择器分页结果。
 *
 * @param records 当前页人员身份
 * @param total 符合条件的总人数
 * @param pageNum 规范化后的页码
 * @param pageSize 规范化后的每页数量
 */
public record IdentityHandoverUserPage(
        List<IdentityHandoverUser> records,
        long total,
        long pageNum,
        long pageSize) {
}
