package com.workflow.entity.list.infrastructure.persistence.record;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 实体列表字段配置
 */
@Data
@TableName("entity_list_field")
public class EntityListField {

    /** 主键ID */
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;

    /**
     * 所属列表配置ID
     */
    @TableField("list_config_id")
    private String listConfigId;

    /**
     * 实体字段ID
     */
    @TableField("field_id")
    private String fieldId;

    /**
     * 字段编码
     */
    @TableField("field_code")
    private String fieldCode;

    /**
     * 字段名称（快照）
     */
    @TableField("field_name")
    private String fieldName;

    /**
     * 列排序号
     */
    @TableField("sort_order")
    private Integer sortOrder;

    /**
     * 稀疏排序键
     */
    private Long orderKey;

    /**
     * 字段草稿修订号
     */
    private Integer revision;

    /**
     * 列宽度（0表示自适应）
     */
    @TableField("width")
    private Integer width;

    /**
     * 是否显示在列表
     */
    @TableField(
            value = "show_in_list",
            insertStrategy = FieldStrategy.ALWAYS,
            updateStrategy = FieldStrategy.ALWAYS)
    private Boolean showInList;

    /**
     * 是否作为查询条件
     */
    @TableField(
            value = "is_query",
            insertStrategy = FieldStrategy.ALWAYS,
            updateStrategy = FieldStrategy.ALWAYS)
    private Boolean isQuery;

    /**
     * 查询方式
     */
    @TableField("query_type")
    private String queryType;

    /**
     * 对齐方式
     */
    @TableField("align")
    private String align;

    /**
     * 列取值方式：ENTITY_FIELD 读取实体字段、FIELD_TEMPLATE 组合字段、INTERFACE 调用统一扩展接口。
     * 三种方式互斥；组合与接口的结果只用于展示，不参与实体查询和排序。
     */
    @TableField("data_source_type")
    private String dataSourceType;

    /**
     * 字段组合的模板参数 JSON；扩展接口自身的参数在扩展管理中维护。
     */
    @TableField("data_source_config")
    private String dataSourceConfig;

    /** INTERFACE 取值方式必填的接口扩展 ID；其它取值方式不能绑定，避免隐式覆盖来源。 */
    @TableField("interface_extension_id")
    private String interfaceExtensionId;

    /**
     * 前端渲染组件名
     */
    @TableField("render_component")
    private String renderComponent;

    /**
     * 简单格式化表达式
     */
    @TableField("formatter")
    private String formatter;

    /**
     * 列展示配置 JSON；sortable 默认 false，显式为 true 时允许用户点击实体字段表头进行服务端排序。
     */
    @TableField("column_config")
    private String columnConfig;

    /**
     * 查询组件配置JSON
     */
    @TableField("query_config")
    private String queryConfig;

    /**
     * 单元格渲染配置JSON
     */
    @TableField("render_config")
    private String renderConfig;

    /** 字段引用的模板ID */
    private String templateId;

    /** 字段引用的模板版本号 */
    private Integer templateVersion;

    /** 模板本地覆盖配置（JSON） */
    private String localOverridesDocument;

    /**
     * 运行时解析出的列头说明（不入库）：仅取列级 headerTooltip，未配置时为 null。
     * 由运行时 Schema 组装时填充，供设计器、运行页和嵌入端共用同一展示文本。
     */
    @TableField(exist = false)
    private String resolvedHeaderTooltip;

    /**
     * 是否删除
     */
    @TableField("deleted")
    @TableLogic
    private Integer deleted;

    /**
     * 创建时间
     */
        @TableField("create_time")
    private LocalDateTime createdAt;

    /**
     * 更新时间
     */
        @TableField("update_time")
    private LocalDateTime updatedAt;
}
