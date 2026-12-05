-- V152 先清空旧防重放记录并移除 Provider 外键。此处将记录改为按应用隔离。
-- 引用列读取应用 ID 的实际定义，兼容 V074 统一后的 unicode_ci 和原始 bin 排序规则。
SELECT CONCAT(COLUMN_TYPE, ' CHARACTER SET ', CHARACTER_SET_NAME, ' COLLATE ', COLLATION_NAME)
  INTO @v153_application_key_definition
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'integration_application' AND COLUMN_NAME = 'id';

SET @v153_ddl = CONCAT(
  'ALTER TABLE `embed_assertion_replay` CHANGE COLUMN `provider_id` `application_id` ',
  @v153_application_key_definition,
  ' NOT NULL COMMENT ''接入系统 ID，防重放记录按应用隔离。'', ',
  'ADD CONSTRAINT `fk_embed_replay_application` FOREIGN KEY (`application_id`) ',
  'REFERENCES `integration_application` (`id`) ON DELETE RESTRICT, ',
  'COMMENT = ''嵌入用户身份信封防重放表'''
);
PREPARE v153_ddl FROM @v153_ddl;
EXECUTE v153_ddl;
DEALLOCATE PREPARE v153_ddl;

DROP TABLE `embed_external_identity_binding`;
DROP TABLE `embed_identity_provider`;

-- 应用设置的主键也是应用外键，必须使用与防重放表相同的引用列定义。
SET @v153_ddl = CONCAT(
  'CREATE TABLE `embed_application_setting` (',
  '`application_id` ', @v153_application_key_definition,
  ' NOT NULL COMMENT ''接入系统 ID，应用级嵌入设置的主键。'', ',
  '`source_code` varchar(64) NOT NULL COMMENT ''外部身份同步来源编码，用于将宿主用户解析为 Flow 用户。'',',
  '`parent_origin` varchar(255) NOT NULL COMMENT ''获准承载嵌入页面的精确 HTTPS Origin。'',',
  '`key_ciphertext` varchar(1024) NOT NULL COMMENT ''用户身份加密密钥的密文，仅供后端签发时解密。'',',
  '`key_cipher_version` varchar(64) NOT NULL COMMENT ''保护应用密钥时使用的平台密钥版本。'',',
  '`edit_version` bigint DEFAULT 1 NOT NULL COMMENT ''编辑版本，用于阻止并发保存覆盖。'',',
  'PRIMARY KEY (`application_id`),',
  'CONSTRAINT `fk_embed_setting_application` FOREIGN KEY (`application_id`) REFERENCES `integration_application` (`id`) ON DELETE RESTRICT,',
  'CONSTRAINT `chk_embed_setting_version` CHECK (`edit_version` > 0)',
  ') ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT=''应用嵌入接入设置表'''
);
PREPARE v153_ddl FROM @v153_ddl;
EXECUTE v153_ddl;
DEALLOCATE PREPARE v153_ddl;

-- 配置权限随入口迁入开放集成，移除独立菜单及已退役权限。
UPDATE `sys_menu`
   SET `parent_id` = 'integration_management_menu_001', `menu_name` = '配置嵌入资源'
 WHERE `id` = 'embed_perm_manage';
DELETE FROM `sys_role_menu` WHERE `menu_id` IN ('embed_management_menu_001', 'embed_perm_identity_manage', 'embed_perm_publish', 'embed_perm_session_revoke', 'embed_perm_view');
DELETE FROM `sys_menu` WHERE `id` IN ('embed_management_menu_001', 'embed_perm_identity_manage', 'embed_perm_publish', 'embed_perm_session_revoke', 'embed_perm_view');
ALTER TABLE `sys_identity_source_binding` COMMENT = '外部数据对象到 Flow 身份的映射，嵌入会话按用户来源键复核身份';
