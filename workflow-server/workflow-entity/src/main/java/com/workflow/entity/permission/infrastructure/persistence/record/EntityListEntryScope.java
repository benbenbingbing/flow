package com.workflow.entity.permission.infrastructure.persistence.record;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("entity_list_entry_scope")
public class EntityListEntryScope {
    /** 对所属配置及入口标识取摘要，同一个入口只允许一条配置。 */
    @TableId(type = IdType.INPUT)
    private String id;
    private String ownerType;
    private String ownerId;
    private String entryKey;
    private String entityCode;
    private String listKey;
    /** JSON 规则编码；运行时从实体权限发布快照读取当前定义。 */
    private String policyKeys;
}
