package com.workflow.embed.management.domain;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Embed 管理上下文使用的稳定领域类型。
 *
 * <p>这些类型不携带 MyBatis 或 Web 注解，Application Service 因而可以使用内存端口独立测试。</p>
 */
public final class EmbedManagementModel {

    /**
     * 定义界面类型的可选值；调用方据此选择对应的处理分支。
     */
    public enum SurfaceType { LIST, FORM }

    /**
     * 定义能力的可选值；调用方据此选择对应的处理分支。
     */
    public enum Capability {
        LIST_QUERY,
        SELECTION_RETURN,
        RECORD_VIEW,
        RECORD_CREATE,
        RECORD_UPDATE,
        ACTION_EXECUTE,
        PROCESS_START,
        RECORD_DELETE,
        BATCH_DELETE,
        EXPORT,
        FILE_UPLOAD,
        FILE_DOWNLOAD
    }

    /**
     * Launch 内部 Runtime Snapshot；记录 canonical 完整文档以及运行时高频字段。
     *
     * @param id 对象标识，供后续引用、更新或关联
     * @param viewId 视图ID，后续用于处理发布版本状态时定位或关联目标
     * @param revision 修订版本，保存在对象中供后续校验、查询或展示
     * @param surfaceType 界面类型标识，决定后续发布版本状态采用的处理分支
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param defaultFormId 默认表单ID，后续用于处理发布版本状态时定位或关联目标
     * @param listReleaseId 列表发布版本ID，后续用于处理发布版本状态时定位或关联目标
     * @param listReleaseVersion 列表发布版本，保存在对象中供后续校验、查询或展示
     * @param formReleaseId 表单发布版本ID，后续用于处理发布版本状态时定位或关联目标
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
    public record ReleaseState(
            String id,
            String viewId,
            long revision,
            SurfaceType surfaceType,
            String entityCode,
            String listKey,
            String defaultFormId,
            String listReleaseId,
            Long listReleaseVersion,
            String formReleaseId,
            Long formReleaseVersion,
            String entryModesJson,
            String capabilitiesJson,
            String fieldPolicyJson,
            String actionPolicyJson,
            String contextSchemaJson,
            String contextBindingsJson,
            String uiConfigJson,
            String configJson,
            String configHash,
            String publishedBy,
            LocalDateTime publishedAt) {
    }

    /**
     * 发布校验解析出的不可变 UI 资源和字段能力。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param defaultFormId 默认表单ID，后续用于处理已解析资源时定位或关联目标
     * @param listReleaseId 列表发布版本ID，后续用于处理已解析资源时定位或关联目标
     * @param listReleaseVersion 列表发布版本，保存在对象中供后续校验、查询或展示
     * @param formReleaseId 表单发布版本ID，后续用于处理已解析资源时定位或关联目标
     * @param formReleaseVersion 表单发布版本，保存在对象中供后续校验、查询或展示
     * @param fields 字段集合，后续逐项校验、转换或持久化
     * @param queryableFields {@code queryable}字段，保存在对象中供后续校验、查询或展示
     * @param writableFields {@code writable}字段，保存在对象中供后续校验、查询或展示
     * @param sensitiveFields {@code sensitive}字段，保存在对象中供后续校验、查询或展示
     * @param actionKeys 动作键集合，保存在对象中供后续校验、查询或展示
     * @param trustedComponentsOnly 可信{@code components}仅，保存在对象中供后续校验、查询或展示
     */
    public record ResolvedResource(
            String entityCode,
            String listKey,
            String defaultFormId,
            String listReleaseId,
            Long listReleaseVersion,
            String formReleaseId,
            Long formReleaseVersion,
            List<String> fields,
            List<String> queryableFields,
            List<String> writableFields,
            List<String> sensitiveFields,
            List<String> actionKeys,
            boolean trustedComponentsOnly) {
    }

    /**
     * 封装冲突的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param path 路径，保存在对象中供后续校验、查询或展示
     * @param code 业务编码，供后续匹配和引用
     * @param message 消息，保存在对象中供后续校验、查询或展示
     */
    public record Violation(String path, String code, String message) {
    }

    /**
     * 封装校验的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param valid 有效，后续用于处理校验结果时定位或关联目标
     * @param resolved 已解析，保存在对象中供后续校验、查询或展示
     * @param violations 违规项，保存在对象中供后续校验、查询或展示
     * @param warnings {@code warnings}，保存在对象中供后续校验、查询或展示
     * @param canonicalConfig 规范配置内容，决定后续校验结果的处理规则
     * @param configHash 配置哈希，保存在对象中供后续校验、查询或展示
     */
    public record ValidationResult(
            boolean valid,
            ResolvedResource resolved,
            List<Violation> violations,
            List<String> warnings,
            String canonicalConfig,
            String configHash) {
    }
}
