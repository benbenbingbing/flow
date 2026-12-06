-- 嵌入票据绑定的请求格式已变化。清理测试期票据、会话和运行快照，保留接入设置。
DELETE FROM embed_operation_receipt;
DELETE FROM embed_session;
DELETE FROM embed_launch;
DELETE FROM embed_view_release;

ALTER TABLE embed_application_grant DROP FOREIGN KEY fk_embed_grant_view;

-- 只有先前已授权整个实体的配置可延续。原先仅授权过某张页面时，由管理员重新明确选择实体。
DELETE v FROM embed_view v
JOIN embed_application_grant g ON g.view_id = v.id
WHERE g.resource_target <> '*';

-- 列表和表单继续使用各自的运行视图，两者共享同一条实体授权。
DELETE g FROM embed_application_grant g
LEFT JOIN embed_view v ON v.id = g.view_id
WHERE g.resource_target <> '*' OR v.surface_type = 'LIST';

ALTER TABLE embed_application_grant
  DROP INDEX uk_embed_grant_application_view,
  DROP INDEX idx_embed_grant_resource,
  DROP INDEX fk_embed_grant_view,
  DROP CHECK chk_embed_grant_capabilities,
  DROP COLUMN view_id,
  DROP COLUMN resource_target,
  DROP COLUMN capability_ceiling_json,
  MODIFY COLUMN entity_code VARCHAR(100) NOT NULL COMMENT '应用已授权的实体编码，用户的操作仍由 Flow 原生权限决定。',
  ADD UNIQUE KEY uk_embed_grant_application_entity (application_id, entity_code),
  COMMENT = '应用嵌入实体授权表';
