package com.workflow.entity.data.application.model;

import java.util.Locale;

/**
 * 数据查询排序项。
 *
 * <p>field 在列表配置解析阶段是字段编码，在进入 SQL 提供者前由动态查询服务转换为物理列名；
 * direction 统一规范为大写 ASC/DESC，供动态查询、系统表读取与导出逻辑共享。</p>
 */
public record SortSpec(String field, String direction) {

    public SortSpec {
        field = field == null ? null : field.trim();
        direction = direction == null || direction.isBlank()
                ? "ASC"
                : direction.trim().toUpperCase(Locale.ROOT);
    }
}
