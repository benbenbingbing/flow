package com.workflow.embed.management.infrastructure.persistence;

import java.time.LocalDateTime;

/** MyBatis 行模型，仅由管理持久化适配器使用。 */
final class ManagementPersistenceRows {

    /**
     * 封装发布版本行的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param id 对象标识，供后续引用、更新或关联
     * @param viewId 视图ID，后续用于处理发布版本行时定位或关联目标
     * @param revision 修订版本，保存在对象中供后续校验、查询或展示
     * @param surfaceType 界面类型标识，决定后续发布版本行采用的处理分支
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param defaultFormId 默认表单ID，后续用于处理发布版本行时定位或关联目标
     * @param listReleaseId 列表发布版本ID，后续用于处理发布版本行时定位或关联目标
     * @param listReleaseVersion 列表发布版本，保存在对象中供后续校验、查询或展示
     * @param formReleaseId 表单发布版本ID，后续用于处理发布版本行时定位或关联目标
     * @param formReleaseVersion 表单发布版本，保存在对象中供后续校验、查询或展示
     * @param entryModesJson 入口模式集合JSON，保存在对象中供后续校验、查询或展示
     * @param capabilitiesJson 能力集合JSON，保存在对象中供后续校验、查询或展示
     * @param fieldPolicyJson 字段策略JSON，保存在对象中供后续校验、查询或展示
     * @param actionPolicyJson 动作策略JSON，保存在对象中供后续校验、查询或展示
     * @param contextSchemaJson 上下文结构JSON，保存在对象中供后续校验、查询或展示
     * @param contextBindingsJson 上下文绑定集合JSON，保存在对象中供后续校验、查询或展示
     * @param uiConfigJson 界面配置JSON，保存在对象中供后续校验、查询或展示
     * @param configJson 配置JSON，保存在对象中供后续校验、查询或展示
     * @param configHash 配置哈希，保存在对象中供后续校验、查询或展示
     * @param publishedBy 已发布，保存在对象中供后续校验、查询或展示
     * @param publishedAt 已发布时间，后续用于判断有效期或展示该事件的发生时间
     */
    record ReleaseRow(
            String id, String viewId, long revision, String surfaceType,
            String entityCode, String listKey, String defaultFormId,
            String listReleaseId, Long listReleaseVersion,
            String formReleaseId, Long formReleaseVersion,
            String entryModesJson, String capabilitiesJson, String fieldPolicyJson,
            String actionPolicyJson, String contextSchemaJson,
            String contextBindingsJson, String uiConfigJson, String configJson,
            String configHash, String publishedBy,
            LocalDateTime publishedAt) {
    }

    /**
     * 封装列表目标行的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param configId 配置ID，后续用于处理列表目标行时定位或关联目标
     * @param entityId 实体ID，后续用于处理列表目标行时定位或关联目标
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param releaseId 发布版本 ID，后续用于解析固定配置
     * @param releaseVersion 发布版本号，后续用于校验快照一致性
     * @param snapshotDocument 快照文档，保存在对象中供后续校验、查询或展示
     * @param contentHash 内容哈希，保存在对象中供后续校验、查询或展示
     */
    record ListTargetRow(
            String configId, String entityId, String entityCode, String listKey,
            String releaseId, Long releaseVersion,
            String snapshotDocument, String contentHash) {
    }

    /**
     * 封装表单目标行的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param formId 表单 ID，后续用于定位已发布表单
     * @param entityId 实体ID，后续用于处理表单目标行时定位或关联目标
     * @param releaseId 发布版本 ID，后续用于解析固定配置
     * @param releaseVersion 发布版本号，后续用于校验快照一致性
     * @param snapshotDocument 快照文档，保存在对象中供后续校验、查询或展示
     * @param contentHash 内容哈希，保存在对象中供后续校验、查询或展示
     */
    record FormTargetRow(
            String formId, String entityId, String releaseId, Long releaseVersion,
            String snapshotDocument, String contentHash) {
    }

    /**
     * 封装字段行的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param fieldCode 字段编码，后续用于处理字段行时定位或关联目标
     * @param editable 可编辑，保存在对象中供后续校验、查询或展示
     * @param fieldType 字段类型标识，决定后续字段行采用的处理分支
     */
    record FieldRow(
            String fieldCode, boolean editable, String fieldType) {
    }
}
