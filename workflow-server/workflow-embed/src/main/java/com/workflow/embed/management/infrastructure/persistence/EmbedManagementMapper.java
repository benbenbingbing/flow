package com.workflow.embed.management.infrastructure.persistence;

import com.workflow.core.database.mybatis.OffsetPage;
import com.workflow.embed.management.infrastructure.persistence.ManagementPersistenceRows.FieldRow;
import com.workflow.embed.management.infrastructure.persistence.ManagementPersistenceRows.FormTargetRow;
import com.workflow.embed.management.infrastructure.persistence.ManagementPersistenceRows.ListTargetRow;
import com.workflow.embed.management.infrastructure.persistence.ManagementPersistenceRows.ReleaseRow;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 从 Flow 发布资源构造并读取不可变的嵌入快照。 */
@Mapper
interface EmbedManagementMapper {

    /**
     * 处理下一步发布版本修订版本，并将结果传给后续步骤。
     *
     * @param viewId 视图ID，后续用于处理下一步发布版本修订版本时定位或关联目标
     * @return 处理后的下一步发布版本修订版本结果，供调用方继续处理
     */
    @Select("SELECT COALESCE(MAX(revision), 0) + 1 FROM embed_view_release WHERE view_id = #{viewId}")
    long nextReleaseRevision(@Param("viewId") String viewId);

    /**
     * 插入发布版本；后续读取或执行将使用更新后的状态。
     *
     * @param row 行，供本方法插入发布版本时使用
     * @return 插入后的发布版本结果，供调用方继续处理
     */
    @Insert("""
            INSERT INTO embed_view_release (
              id, view_id, revision, surface_type, entity_code, list_key,
              default_form_id, list_release_id, list_release_version,
              form_release_id, form_release_version, entry_modes_json,
              capabilities_json, field_policy_json, action_policy_json,
              context_schema_json, context_bindings_json, ui_config_json,
              config_json, config_hash, published_by, published_at
            ) VALUES (
              #{id}, #{viewId}, #{revision}, #{surfaceType}, #{entityCode}, #{listKey},
              #{defaultFormId}, #{listReleaseId}, #{listReleaseVersion},
              #{formReleaseId}, #{formReleaseVersion}, #{entryModesJson},
              #{capabilitiesJson}, #{fieldPolicyJson}, #{actionPolicyJson},
              #{contextSchemaJson}, #{contextBindingsJson}, #{uiConfigJson},
              #{configJson}, #{configHash}, #{publishedBy}, #{publishedAt})
            """)
    int insertRelease(ReleaseRow row);

    /**
     * 原查询仅取首行；保留数据库中的过滤语义，返回数量由分页插件限制。
     *
     * @param viewId 视图ID，后续用于查询发布版本配置哈希时定位或关联目标
     * @param configHash 配置哈希，供本方法查询发布版本配置哈希时使用
     * @return 符合条件的发布版本行结果，供调用方继续处理
     */
    default ReleaseRow findReleaseByConfigHash(String viewId, String configHash) {
        return findReleaseByConfigHashPage(new OffsetPage<>(0, 1), viewId, configHash).stream().findFirst().orElse(null);
    }

    /**
     * 保留原投影和连接，仅将外层首行限制交给 MyBatis-Plus。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param viewId 视图ID，后续用于查询发布版本配置哈希分页时定位或关联目标
     * @param configHash 配置哈希，供本方法查询发布版本配置哈希分页时使用
     * @return 发布版本行集合，供调用方遍历或展示
     */
    @Select("""
            <script>
            SELECT id, view_id, revision, surface_type, entity_code, list_key,
                   default_form_id, list_release_id, list_release_version,
                   form_release_id, form_release_version, entry_modes_json,
                   capabilities_json, field_policy_json, action_policy_json,
                   context_schema_json, context_bindings_json, ui_config_json,
                   config_json, config_hash, published_by, published_at
              FROM embed_view_release
             WHERE view_id = #{viewId} AND config_hash = #{configHash}
             ORDER BY revision DESC

            </script>
            """)
    List<ReleaseRow> findReleaseByConfigHashPage(
            @Param("page") OffsetPage<ReleaseRow> page,
            @Param("viewId") String viewId,
            @Param("configHash") String configHash);

    /**
     * 原查询仅取首行；保留数据库中的过滤语义，返回数量由分页插件限制。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param releaseId 发布版本ID，后续用于查询列表目标时定位或关联目标
     * @return 符合条件的列表目标行结果，供调用方继续处理
     */
    default ListTargetRow findListTarget(String entityCode, String listKey, String releaseId) {
        return findListTargetPage(new OffsetPage<>(0, 1), entityCode, listKey, releaseId).stream().findFirst().orElse(null);
    }

    /**
     * 保留原投影和连接，仅将外层首行限制交给 MyBatis-Plus。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param releaseId 发布版本ID，后续用于查询列表目标分页时定位或关联目标
     * @return 列表目标行集合，供调用方遍历或展示
     */
    @Select("""
            <script>
            SELECT l.id AS config_id, ${@com.workflow.integration.database.api.query.DatabaseQuerySql@integerIdentifierText(_databaseId, 'e.id')} AS entity_id,
                   l.entity_code, l.list_key,
                   r.id AS release_id, r.version AS release_version,
                   r.snapshot_document, r.content_hash
              FROM entity_list_config l
              JOIN entity_definition e
                ON ${@com.workflow.integration.database.api.query.DatabaseQuerySql@integerIdentifierText(_databaseId, 'e.id')} = l.entity_id
               AND e.entity_code = l.entity_code
              JOIN ui_config_release r ON r.id = COALESCE(#{releaseId,jdbcType=VARCHAR}, l.active_release_id)
               AND r.config_type = 'LIST' AND r.config_id = l.id
             WHERE l.entity_code = #{entityCode} AND l.list_key = #{listKey}
               AND l.deleted = 0 AND e.deleted = 0 AND e.status = 'PUBLISHED'

            </script>
            """)
    List<ListTargetRow> findListTargetPage(
            @Param("page") OffsetPage<ListTargetRow> page,
            @Param("entityCode") String entityCode,
                                 @Param("listKey") String listKey,
                                 @Param("releaseId") String releaseId);

    /**
     * 原查询仅取首行；保留数据库中的过滤语义，返回数量由分页插件限制。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param formId 表单ID，后续用于查询表单目标时定位或关联目标
     * @param releaseId 发布版本ID，后续用于查询表单目标时定位或关联目标
     * @return 符合条件的表单目标行结果，供调用方继续处理
     */
    default FormTargetRow findFormTarget(String entityCode, String formId, String releaseId) {
        return findFormTargetPage(new OffsetPage<>(0, 1), entityCode, formId, releaseId).stream().findFirst().orElse(null);
    }

    /**
     * 保留原投影和连接，仅将外层首行限制交给 MyBatis-Plus。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param formId 表单ID，后续用于查询表单目标分页时定位或关联目标
     * @param releaseId 发布版本ID，后续用于查询表单目标分页时定位或关联目标
     * @return 表单目标行集合，供调用方遍历或展示
     */
    @Select("""
            <script>
            SELECT f.id AS form_id, ${@com.workflow.integration.database.api.query.DatabaseQuerySql@integerIdentifierText(_databaseId, 'e.id')} AS entity_id,
                   r.content_hash AS release_id, 1 AS release_version,
                   r.snapshot_document, r.content_hash
              FROM entity_form f
              JOIN entity_definition e
                ON ${@com.workflow.integration.database.api.query.DatabaseQuerySql@integerIdentifierText(_databaseId, 'e.id')} = f.entity_id
              JOIN entity_form_published r ON r.form_id = f.id
             WHERE f.id = #{formId} AND e.entity_code = #{entityCode}
               AND f.deleted = 0
               AND e.deleted = 0 AND e.status = 'PUBLISHED'

            </script>
            """)
    List<FormTargetRow> findFormTargetPage(
            @Param("page") OffsetPage<FormTargetRow> page,
            @Param("entityCode") String entityCode,
                                 @Param("formId") String formId,
                                 @Param("releaseId") String releaseId);

    /** 从与运行时相同的发布表识别表单归属，避免由宿主指定实体。 */
    @Select("""
            <script>
            SELECT e.entity_code FROM entity_form f
              JOIN entity_definition e
                ON ${@com.workflow.integration.database.api.query.DatabaseQuerySql@integerIdentifierText(_databaseId, 'e.id')} = f.entity_id
              JOIN entity_form_published r ON r.form_id = f.id
             WHERE f.id = #{formId} AND f.deleted = 0
               AND e.deleted = 0 AND e.status = 'PUBLISHED'
            </script>
            """)
    String findPublishedFormEntityCode(@Param("formId") String formId);

    /**
     * 查询字段；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @return 字段行集合，供调用方遍历或展示
     */
    @Select("""
            SELECT ef.field_code, COALESCE(ef.editable, 0) AS editable, ef.field_type
              FROM entity_field ef
              JOIN entity_definition e ON e.id = ef.entity_id
             WHERE e.entity_code = #{entityCode}
               AND e.deleted = 0 AND ef.deleted = 0 AND ef.is_published = 1
             ORDER BY ef.sort_order, ef.id
            """)
    List<FieldRow> findFields(@Param("entityCode") String entityCode);

}
