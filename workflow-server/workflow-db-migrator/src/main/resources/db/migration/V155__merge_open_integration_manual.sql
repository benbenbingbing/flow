UPDATE sys_menu
   SET menu_name = '开放集成',
       remark = 'Flow 配置、Java 后端与前端嵌入接入手册',
       update_time = CURRENT_TIMESTAMP
 WHERE id = 'user_manual_open_integration_001';

-- 同时授予过两个手册的角色保留原授权。只拥有旧嵌入手册的角色迁移到合并后的入口。
INSERT INTO sys_role_menu (id, role_id, menu_id, create_time)
SELECT MD5(CONCAT(old_grant.role_id, ':user_manual_open_integration_001')),
       old_grant.role_id, 'user_manual_open_integration_001', old_grant.create_time
  FROM sys_role_menu old_grant
 WHERE old_grant.menu_id = 'user_manual_embed_integration_001'
   AND NOT EXISTS (
       SELECT 1 FROM sys_role_menu current_grant
        WHERE current_grant.role_id = old_grant.role_id
          AND current_grant.menu_id = 'user_manual_open_integration_001'
   );

DELETE FROM sys_role_menu WHERE menu_id = 'user_manual_embed_integration_001';
DELETE FROM sys_menu WHERE id = 'user_manual_embed_integration_001';
