package com.workflow.entity.list.application;

import com.workflow.entity.data.application.model.SortSpec;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 列表多列默认排序配置解析。
 *
 * <p>配置位于 viewConfig.table.defaultSorts，数组顺序即排序优先级，最多 3 项，
 * 每项只接受 field 与 direction（ASC/DESC），字段不允许重复。</p>
 */
public final class EntityListDefaultSorts {

    public static final int MAX_ITEMS = 3;

    private EntityListDefaultSorts() {
    }

    /**
     * 从列表视图配置中读取默认排序；配置缺失返回空列表，结构不合法直接拒绝。
     * 字段是否为实体字段由保存校验和查询前校验继续核验。
     */
    public static List<SortSpec> read(Map<String, Object> viewConfig) {
        if (viewConfig == null || !(viewConfig.get("table") instanceof Map<?, ?> table)) {
            return List.of();
        }
        Object raw = table.get("defaultSorts");
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> items)) {
            throw new IllegalArgumentException("默认排序格式不正确");
        }
        if (items.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("默认排序最多配置 " + MAX_ITEMS + " 项");
        }
        List<SortSpec> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> entry)) {
                throw new IllegalArgumentException("默认排序项格式不正确");
            }
            Object rawField = entry.get("field");
            if (!(rawField instanceof String field) || !StringUtils.hasText(field)) {
                throw new IllegalArgumentException("默认排序字段不能为空");
            }
            String normalizedField = field.trim();
            if (!seen.add(normalizedField.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("默认排序字段不能重复: " + normalizedField);
            }
            Object rawDirection = entry.get("direction");
            String direction = rawDirection instanceof String value
                    ? value.trim().toUpperCase(Locale.ROOT) : "";
            if (!"ASC".equals(direction) && !"DESC".equals(direction)) {
                throw new IllegalArgumentException("默认排序方向仅支持 ASC 或 DESC");
            }
            result.add(new SortSpec(normalizedField, direction));
        }
        return List.copyOf(result);
    }
}
