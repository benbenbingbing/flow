-- 实体字段帮助说明：同一字段出现在多个表单时只需维护一份，表单节点未单独设置即继承。
ALTER TABLE entity_field
    ADD COLUMN help_text VARCHAR(500) NULL COMMENT '字段帮助说明，表单未单独设置时继承' AFTER field_name;
