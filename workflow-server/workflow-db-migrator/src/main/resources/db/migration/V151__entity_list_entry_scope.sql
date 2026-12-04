CREATE TABLE entity_list_entry_scope (
    id VARCHAR(64) NOT NULL COMMENT '入口坐标的摘要，用于并发保存和按入口读取。',
    owner_type VARCHAR(24) NOT NULL COMMENT '引用列表的配置类型，用于选择对应的运行时授权路径。',
    owner_id VARCHAR(64) NOT NULL COMMENT '入口所属配置的稳定标识。',
    entry_key VARCHAR(100) NOT NULL COMMENT '配置内的节点、按钮或关系标识。',
    entity_code VARCHAR(100) NOT NULL COMMENT '规则所属实体编码，也是授权结果的目标实体。',
    list_key VARCHAR(100) NOT NULL COMMENT '入口选择的目标列表，防止范围应用到其他列表。',
    policy_keys VARCHAR(2000) NOT NULL COMMENT '入口覆盖用的 JSON 规则编码数组；不存在入口记录则使用列表默认规则。',
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='实体列表入口数据权限配置';
