package com.workflow.entity.definition.infrastructure.persistence.record;

import com.baomidou.mybatisplus.annotation.*;
import com.workflow.entity.data.infrastructure.persistence.record.EntityFieldFileItem;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 实体字段定义
 * 定义实体的各个属性字段
 */
@Data
@TableName("entity_field")
public class EntityField {
    
    /** 主键ID */
    @TableId(type = IdType.ASSIGN_ID)
    private String id;
    
    /**
     * 所属实体ID
     */
    @TableField("entity_id")
    private String entityId;
    
    /**
     * 字段编码（英文，对应数据库列名）
     */
    @TableField("field_code")
    private String fieldCode;
    
    /**
     * 字段名称（中文显示名）
     */
    @TableField("field_name")
    private String fieldName;

    /**
     * 字段帮助说明：表单节点未单独设置时继承该说明，列表与详情也可复用。
     */
    @TableField("help_text")
    private String helpText;
    
    /**
     * 字段类型
     */
    @TableField("field_type")
    private FieldType fieldType;
    
    /**
     * 数据库字段类型
     */
    @TableField("db_type")
    private String dbType;
    
    /**
     * 字段长度
     */
    @TableField("field_length")
    private Integer fieldLength;
    
    /**
     * 数据库列名（下划线命名）
     */
    @TableField("db_column_name")
    private String dbColumnName;
    
    /**
     * 小数位数（精度），用于 DECIMAL 类型
     */
    @TableField("field_precision")
    private Integer fieldPrecision;
    
    /**
     * 是否必填
     */
    @TableField("is_required")
    private Boolean isRequired;
    
    /**
     * 是否唯一
     */
    @TableField("is_unique")
    private Boolean isUnique;
    
    /**
     * 默认值
     */
    @TableField("default_value")
    private String defaultValue;
    
    /**
     * 选项配置（JSON格式，用于下拉、单选、多选）
     */
    // 历史列保留以保护数据；不向客户端输出，也不作为候选来源。
    @TableField("options_json")
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private String optionsJson;

    /**
     * 绑定的系统数据字典编码。
     */
    @TableField(value = "dict_type", updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS)
    private String dictType;

    /** 接口型选择字段的候选来源；发布后固定，历史记录仍用原业务编码解释。 */
    @TableField(value = "options_interface_id", updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS)
    private String optionsInterfaceId;

    /** 多值字段的值存储方式（如 id/code/label 等） */
    @TableField("value_storage")
    private String valueStorage;

    /**
     * 子列表或实体引用默认使用的已发布列表编码。
     */
    @TableField("ref_list_key")
    private String refListKey;
    
    /**
     * 验证规则（JSON格式）
     */
    @TableField("validate_rules")
    private String validateRules;
    
    /**
     * 排序顺序
     */
    @TableField("sort_order")
    private Integer sortOrder;
    
    /**
     * 是否系统字段（系统自动添加的字段，不可删除）
     */
    @TableField("is_system")
    private Boolean isSystem;
    
    /**
     * 是否可编辑（系统字段中，name和code可配置，其他固定不可编辑）
     */
    @TableField("editable")
    private Boolean editable;
    
    /**
     * 是否已发布（已同步到数据库表的字段）
     */
    @TableField("is_published")
    private Boolean isPublished;

    /** 是否允许加入表单或列表配置，仅用于接口返回。 */
    @TableField(exist = false)
    private Boolean uiConfigurable;

    /** 通用运行时是否允许读取，仅用于接口返回。 */
    @TableField(exist = false)
    private Boolean runtimeReadable;
    
    /**
     * 关联实体ID（用于子表单/实体选择）
     */
    @TableField("ref_entity_id")
    private String refEntityId;

    /** 关联实体编码，仅用于接口返回和设计器判定目标类型。 */
    @TableField(exist = false)
    private String refEntityCode;
    
    /**
     * 引用实体类型（区分用户实体和系统实体）
     * CUSTOM - 用户创建的实体（对应 refEntityId）
     * USER - 系统用户
     * DEPT - 系统部门/组织
     * ROLE - 系统角色
     * GROUP - 系统用户组
     */
    @TableField("ref_entity_type")
    private RefEntityType refEntityType;
    
    /**
     * 关联字段编码（用于子表单数据关联）
     */
    @TableField("ref_field_code")
    private String refFieldCode;
    
    /**
     * 文件类型限制（用于附件类型，如：.jpg,.png,.pdf）
     */
    @TableField("file_types")
    private String fileTypes;
    
    /**
     * 文件大小限制（MB，用于附件类型）
     */
    @TableField("file_max_size")
    private Integer fileMaxSize;
    
    /**
     * 文件数量限制（用于附件类型）
     */
    @TableField("file_max_count")
    private Integer fileMaxCount;

    /**
     * 发布快照中的多组附件项规则，不映射 entity_field 表。
     */
    @TableField(exist = false)
    private List<EntityFieldFileItem> fileItems;
    

    
    /**
     * 创建时间
     */
    @TableField(value = "create_time", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    
    /**
     * 更新时间
     */
    @TableField(value = "update_time", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    
    /**
     * 定义字段类型的可选值；调用方据此选择对应的处理分支。
     */
    public enum FieldType {
        STRING,         // 字符串
        TEXT,           // 长文本
        RICH_TEXT,      // 富文本
        INTEGER,        // 整数
        LONG,           // 长整数
        DECIMAL,        // 小数
        DATE,           // 日期
        DATETIME,       // 日期时间
        BOOLEAN,        // 布尔
        SELECT,         // 下拉选择
        MULTI_SELECT,   // 多选
        RADIO,          // 单选
        CHECKBOX,       // 复选框
        FILE,           // 文件
        IMAGE,          // 图片
        USER,           // 用户选择
        DEPT,           // 部门选择
        REFERENCE,      // 引用一个目标实体中的单条记录
        MULTI_REFERENCE,// 引用一个目标实体中的多条记录
        SUB_FORM,       // 子表单（嵌入其他实体的表单）
        SUB_LIST        // 子列表（嵌入其他实体的已发布列表）
    }
    
    /**
     * 引用实体类型枚举
     */
    public enum RefEntityType {
        CUSTOM,     // 用户自定义实体（对应 refEntityId 字段）
        USER,       // 系统用户
        DEPT,       // 系统部门/组织
        ROLE,       // 系统角色
        GROUP,      // 系统用户组
        MENU,       // 系统菜单
        DICT,       // 系统字典
        DICT_ITEM   // 系统字典项
    }
}
