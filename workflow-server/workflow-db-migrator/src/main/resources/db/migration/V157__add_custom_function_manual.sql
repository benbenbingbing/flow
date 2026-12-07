-- 在开发手册下登记配置入口索引，继续使用现有开发手册只读权限。
INSERT INTO sys_menu (
    id, parent_id, menu_name, menu_type, icon, sort, path, component,
    perm, status, visible, keep_alive, breadcrumb, remark, deleted,
    create_by, create_time, update_by, update_time, is_frame, is_cache, query
)
SELECT 'custom_function_guide_menu_001', parent_menu.id, '自定义功能', 'C', 'Notebook', 6,
       '/dev/manual/custom-functions', 'system/CustomFunctionGuide', 'system:dev:list',
       '0', '0', '0', '1', '查询自定义组件、函数和后端处理器的配置入口', 0,
       'migration-v157', CURRENT_TIMESTAMP, 'migration-v157', CURRENT_TIMESTAMP, '0', '0', ''
  FROM sys_menu parent_menu
 WHERE parent_menu.id = 'flow_setting_menu_001' AND parent_menu.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM sys_menu existing_menu WHERE existing_menu.id = 'custom_function_guide_menu_001');

-- 已可查看通用开发手册的角色可在同一目录看到新页面，保留已有角色授权。
INSERT INTO sys_role_menu (id, role_id, menu_id, create_time)
SELECT MD5(CONCAT(source_grant.role_id, ':custom_function_guide_menu_001')),
       source_grant.role_id, new_menu.id, CURRENT_TIMESTAMP
  FROM sys_role_menu source_grant
  JOIN sys_menu new_menu ON new_menu.id = 'custom_function_guide_menu_001' AND new_menu.deleted = 0
 WHERE source_grant.menu_id = 'dev_guide_list'
   AND NOT EXISTS (
       SELECT 1 FROM sys_role_menu existing_grant
        WHERE existing_grant.role_id = source_grant.role_id AND existing_grant.menu_id = new_menu.id
   );
