-- 升级动态实体的创建人和更新人元数据。历史审计值与发布快照继续保留。
UPDATE entity_field
SET field_type = 'REFERENCE',
    ref_entity_type = 'USER',
    ref_entity_id = (SELECT id FROM entity_definition
                     WHERE entity_code = 'sys_user' AND storage_mode = 'SYSTEM' AND deleted = 0),
    editable = 0
WHERE field_code IN ('create_by', 'update_by')
  AND field_type = 'STRING'
  AND is_system = 1
  AND deleted = 0
  AND entity_id IN (SELECT id FROM entity_definition WHERE storage_mode = 'DYNAMIC' AND deleted = 0);
