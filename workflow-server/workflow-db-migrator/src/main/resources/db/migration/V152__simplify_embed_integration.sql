-- 开放集成尚未启用，清理试用期间生成的旧嵌入记录。应用、凭据及业务数据继续使用。
DELETE FROM `integration_idempotency_record` WHERE `operation` IN ('EMBED_RECORD_CREATE', 'EMBED_RECORD_UPDATE', 'EMBED_ACTION_EXECUTE');
DELETE FROM `embed_operation_receipt`;
DELETE FROM `embed_session`;
DELETE FROM `embed_launch`;
DELETE FROM `embed_session_counter`;
DELETE FROM `embed_assertion_replay`;
DROP TABLE `embed_allowed_origin`;
DELETE FROM `embed_application_grant`;
DELETE FROM `embed_view_release`;
DELETE FROM `embed_view`;

ALTER TABLE `embed_launch`
  DROP FOREIGN KEY `fk_embed_launch_provider`,
  DROP FOREIGN KEY `fk_embed_launch_binding`,
  DROP CHECK `chk_embed_launch_versions`,
  DROP CHECK `chk_embed_launch_digests`,
  DROP CHECK `chk_embed_launch_context`;

ALTER TABLE `embed_launch`
  DROP INDEX `idx_embed_launch_binding_status`,
  DROP INDEX `fk_embed_launch_provider`;

ALTER TABLE `embed_launch`
  DROP COLUMN `binding_version`,
  DROP COLUMN `identity_binding_id`,
  DROP COLUMN `identity_provider_id`,
  DROP COLUMN `provider_security_version`,
  DROP COLUMN `subject_digest`,
  DROP COLUMN `subject_digest_key_version`,
  ADD COLUMN `identity_source_key` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '同步用户的来源键，用于换取会话时复核身份。',
  ADD CONSTRAINT `chk_embed_launch_context` CHECK ((json_valid(`context_ciphertext`) and (length(`context_ciphertext`) <= 65536) and (char_length(`context_cipher_key_version`) > 0) and (char_length(`context_digest_key_version`) > 0))),
  ADD CONSTRAINT `chk_embed_launch_digests` CHECK ((regexp_like(`context_digest`,_utf8mb4'^[0-9a-f]{64}$') and regexp_like(`launch_code_digest`,_utf8mb4'^[0-9a-f]{64}$') and ((`source_ip_digest` is null) or regexp_like(`source_ip_digest`,_utf8mb4'^[0-9a-f]{64}$')) and ((`user_agent_digest` is null) or regexp_like(`user_agent_digest`,_utf8mb4'^[0-9a-f]{64}$')))),
  ADD CONSTRAINT `chk_embed_launch_versions` CHECK (`application_version` >= 0 AND `grant_security_version` > 0 AND `view_security_version` > 0);

ALTER TABLE `embed_session`
  DROP FOREIGN KEY `fk_embed_session_provider`,
  DROP FOREIGN KEY `fk_embed_session_binding`,
  DROP CHECK `chk_embed_session_versions`;

ALTER TABLE `embed_session`
  DROP INDEX `fk_embed_session_provider`,
  DROP INDEX `fk_embed_session_binding`;

ALTER TABLE `embed_session`
  DROP COLUMN `binding_version`,
  DROP COLUMN `identity_binding_id`,
  DROP COLUMN `identity_provider_id`,
  DROP COLUMN `provider_security_version`,
  ADD COLUMN `identity_source_key` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '同步用户的来源键，用于每次会话鉴权复核身份。',
  ADD CONSTRAINT `chk_embed_session_versions` CHECK (`application_version` >= 0 AND `grant_security_version` > 0 AND `view_security_version` > 0);

ALTER TABLE `embed_application_grant`
  DROP FOREIGN KEY `fk_embed_grant_provider`,
  DROP CHECK `chk_embed_grant_trusted_subject`,
  DROP CHECK `chk_embed_grant_revision_mode`,
  DROP CHECK `chk_embed_grant_versions`,
  DROP CHECK `chk_embed_grant_revocation`;

ALTER TABLE `embed_application_grant`
  DROP INDEX `idx_embed_grant_provider_status`;

ALTER TABLE `embed_application_grant`
  DROP COLUMN `identity_provider_id`,
  DROP COLUMN `lock_version`,
  DROP COLUMN `pinned_revision`,
  DROP COLUMN `revision_mode`,
  DROP COLUMN `revoked_at`,
  DROP COLUMN `revoked_by`,
  DROP COLUMN `trusted_subject_assertion`,
  ADD COLUMN `entity_code` varchar(100) NOT NULL COMMENT '授权实体编码，指定资源必须属于该实体。',
  ADD COLUMN `resource_target` varchar(206) NOT NULL COMMENT '资源坐标，星号表示该实体下所有已发布表单和列表。',
  ADD CONSTRAINT `chk_embed_grant_versions` CHECK (`security_version` > 0),
  ADD KEY `idx_embed_grant_resource` (`application_id`,`entity_code`,`resource_target`);

ALTER TABLE `embed_view`
  DROP CHECK `chk_embed_view_draft_json`,
  DROP CHECK `chk_embed_view_versions`;

ALTER TABLE `embed_view`
  DROP INDEX `idx_embed_view_status`;

ALTER TABLE `embed_view`
  DROP COLUMN `create_by`,
  DROP COLUMN `create_time`,
  DROP COLUMN `description`,
  DROP COLUMN `draft_config_json`,
  DROP COLUMN `draft_revision`,
  DROP COLUMN `lock_version`,
  DROP COLUMN `name`,
  DROP COLUMN `published_release_id`,
  DROP COLUMN `update_by`,
  DROP COLUMN `update_time`,
  ADD CONSTRAINT `chk_embed_view_versions` CHECK (`security_version` > 0),
  ALTER COLUMN `status` SET DEFAULT 'ACTIVE',
  COMMENT = '嵌入发布快照分组表';

ALTER TABLE `embed_view_release`
  DROP COLUMN `release_note`;

ALTER TABLE `embed_assertion_replay`
  DROP FOREIGN KEY `fk_embed_assertion_replay_provider`;
