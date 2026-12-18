package com.workflow.entity.list.application;

import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.entity.list.infrastructure.persistence.record.EntityListField;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * 列表展示配置的公共解析规则：列头说明仅取列级配置，
 * 不继承实体字段帮助说明；列头样式由前端按全局与列级配置合并渲染。
 */
public final class EntityListPresentationSupport {

    private EntityListPresentationSupport() {
    }

    /**
     * 解析列最终展示的列头说明，仅使用列展示配置中的 headerTooltip。
     *
     * @param field 列表字段配置
     * @param codec JSON 文档解析器
     * @return 最终列头说明，未配置或为空白返回 null
     */
    public static String resolveHeaderTooltip(EntityListField field, JsonDocumentCodec codec) {
        if (field != null && StringUtils.hasText(field.getColumnConfig())) {
            Map<String, Object> columnConfig = codec.readObject(field.getColumnConfig(), "列展示配置");
            Object tooltip = columnConfig.get("headerTooltip");
            if (tooltip instanceof String text && StringUtils.hasText(text)) {
                return text.trim();
            }
        }
        return null;
    }
}
