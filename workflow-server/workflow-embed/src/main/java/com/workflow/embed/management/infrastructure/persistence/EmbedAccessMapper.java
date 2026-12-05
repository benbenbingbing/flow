package com.workflow.embed.management.infrastructure.persistence;

import com.baomidou.mybatisplus.core.metadata.IPage;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 应用接入设置和实体、资源授权。授权保留安全版本，用于撤销已经签发的会话。 */
@Mapper
public interface EmbedAccessMapper {
    @Select("SELECT id FROM integration_application WHERE id = #{id} AND status <> 'REVOKED'")
    String findApplication(@Param("id") String id);

    @Select("SELECT id FROM integration_application WHERE id = #{id} AND status <> 'REVOKED' FOR UPDATE")
    String lockApplication(@Param("id") String id);

    @Select("""
            SELECT application_id, source_code, parent_origin, key_ciphertext, key_cipher_version, edit_version
              FROM embed_application_setting WHERE application_id = #{id}
            """)
    Setting findSetting(@Param("id") String id);

    @Select("""
            SELECT application_id, source_code, parent_origin, key_ciphertext, key_cipher_version, edit_version
              FROM embed_application_setting WHERE application_id = #{id} FOR UPDATE
            """)
    Setting lockSetting(@Param("id") String id);

    @Insert("""
            INSERT INTO embed_application_setting
              (application_id, source_code, parent_origin, key_ciphertext, key_cipher_version, edit_version)
            VALUES (#{applicationId}, #{sourceCode}, #{parentOrigin}, #{keyCiphertext}, #{keyCipherVersion}, #{editVersion})
            """)
    void insertSetting(Setting setting);

    @Update("""
            UPDATE embed_application_setting SET source_code = #{sourceCode}, parent_origin = #{parentOrigin},
                key_ciphertext = #{keyCiphertext}, key_cipher_version = #{keyCipherVersion}, edit_version = #{editVersion}
            WHERE application_id = #{applicationId}
            """)
    void updateSetting(Setting setting);

    @Select("""
            SELECT g.id, g.entity_code, g.resource_target, v.surface_type AS surface, g.status
              FROM embed_application_grant g JOIN embed_view v ON v.id = g.view_id
             WHERE g.application_id = #{id}
             ORDER BY g.entity_code, g.resource_target, v.surface_type
            """)
    List<Grant> grants(@Param("id") String id);

    @Select("""
            <script>
            SELECT e.entity_code, e.entity_name, g.resource_target, v.surface_type AS surface
              FROM embed_application_grant g
              JOIN integration_application a ON a.id = g.application_id
              JOIN embed_application_setting s ON s.application_id = a.id
              JOIN embed_view v ON v.id = g.view_id
              JOIN entity_definition e ON e.entity_code = g.entity_code
             WHERE a.id = #{id} AND a.version = #{version} AND a.status = 'ACTIVE'
               AND (a.expires_at IS NULL OR a.expires_at > #{now})
               AND g.status = 'ACTIVE' AND (g.expires_at IS NULL OR g.expires_at > #{now})
               AND v.status = 'ACTIVE' AND e.deleted = 0 AND e.status = 'PUBLISHED'
            <if test="entityCode != null">
               AND e.entity_code = #{entityCode}
            </if>
             ORDER BY e.entity_name, e.entity_code, v.surface_type, g.resource_target
            </script>
            """)
    List<CatalogGrant> activeCatalogGrants(@Param("id") String id, @Param("version") long version,
            @Param("now") LocalDateTime now, @Param("entityCode") String entityCode);

    @Insert("""
            INSERT INTO embed_view (id, view_key, surface_type, status)
            VALUES (#{key}, #{key}, #{surface}, 'ACTIVE')
            """)
    void insertView(@Param("key") String key, @Param("surface") String surface);

    @Insert("""
            INSERT INTO embed_application_grant
              (id, application_id, view_id, entity_code, resource_target, status, capability_ceiling_json,
               max_session_seconds, create_by, update_by)
            VALUES (#{key}, #{id}, #{key}, #{entity}, #{resource}, 'ACTIVE', #{capabilities}, 3600, #{actor}, #{actor})
            """)
    void insertGrant(@Param("key") String key, @Param("id") String id, @Param("entity") String entity,
                     @Param("resource") String resource, @Param("capabilities") String capabilities,
                     @Param("actor") String actor);

    @Update("""
            UPDATE embed_application_grant
               SET status = #{status}, security_version = security_version + 1, update_by = #{actor},
                   update_time = CURRENT_TIMESTAMP
             WHERE id = #{key}
            """)
    void updateGrant(@Param("key") String key, @Param("status") String status, @Param("actor") String actor);

    @Select("""
            <script>
            SELECT id, entity_code, entity_name, lifecycle_mode, storage_mode, status
              FROM entity_definition
             WHERE deleted = 0 AND status = 'PUBLISHED'
            <if test="entityCode != null">
               AND entity_code = #{entityCode}
            </if>
            <if test="keyword != null">
               AND (LOWER(entity_name) LIKE #{keyword} ESCAPE '!' OR LOWER(entity_code) LIKE #{keyword} ESCAPE '!')
            </if>
            <if test="lifecycleMode != null">
               AND lifecycle_mode = #{lifecycleMode}
            </if>
             ORDER BY entity_name, entity_code
            </script>
            """)
    List<EntityOption> publishedEntities(@Param("page") IPage<EntityOption> page,
            @Param("entityCode") String entityCode, @Param("keyword") String keyword,
            @Param("lifecycleMode") String lifecycleMode);

    @Select("""
            SELECT entity_code FROM entity_definition
             WHERE entity_code = #{entity} AND deleted = 0 AND status = 'PUBLISHED'
            """)
    String publishedEntity(@Param("entity") String entity);

    String PUBLISHED_LISTS = """
              FROM entity_list_config l
              JOIN entity_definition e
                ON ${@com.workflow.integration.database.api.query.DatabaseQuerySql@integerIdentifierText(_databaseId, 'e.id')} = l.entity_id
               AND e.entity_code = l.entity_code
              JOIN ui_config_release r ON r.id = l.active_release_id AND r.config_type = 'LIST' AND r.config_id = l.id
             WHERE l.deleted = 0 AND e.deleted = 0 AND e.status = 'PUBLISHED'
            """;

    @Select("""
            <script>
            SELECT l.list_key AS id, l.list_name AS name
            """ + PUBLISHED_LISTS + """
               AND l.entity_code = #{entity}
             ORDER BY l.list_name, l.list_key
            </script>
            """)
    List<Option> publishedLists(@Param("entity") String entity);

    String PUBLISHED_FORMS = """
              FROM entity_form f
              JOIN entity_definition e
                ON ${@com.workflow.integration.database.api.query.DatabaseQuerySql@integerIdentifierText(_databaseId, 'e.id')} = f.entity_id
              JOIN entity_form_published r ON r.form_id = f.id
             WHERE f.deleted = 0 AND e.deleted = 0 AND e.status = 'PUBLISHED'
            """;

    @Select("""
            <script>
            SELECT f.id, f.form_name AS name
            """ + PUBLISHED_FORMS + """
               AND e.entity_code = #{entity}
             ORDER BY f.form_name, f.id
            </script>
            """)
    List<Option> publishedForms(@Param("entity") String entity);

    String CATALOG_ENTITIES = """
              AND e.entity_code IN
              <foreach item="code" collection="entities" open="(" separator="," close=")">
                #{code}
              </foreach>
            """;

    @Select("""
            <script>
            SELECT e.entity_code, l.list_key AS id, l.list_name AS name
            """ + PUBLISHED_LISTS + CATALOG_ENTITIES + """
             ORDER BY l.list_name, l.list_key
            </script>
            """)
    List<CatalogOption> catalogLists(@Param("entities") List<String> entities);

    @Select("""
            <script>
            SELECT e.entity_code, f.id, f.form_name AS name
            """ + PUBLISHED_FORMS + CATALOG_ENTITIES + """
             ORDER BY f.form_name, f.id
            </script>
            """)
    List<CatalogOption> catalogForms(@Param("entities") List<String> entities);

    @Select("""
            SELECT source_key, local_id, source_code, external_id
              FROM sys_identity_source_binding
             WHERE source_key = #{key} AND object_type = 'USER'
               AND binding_status = 'ACTIVE' AND source_enabled = 1 AND local_allowed = 1
            """)
    Person findPerson(@Param("key") String key);

    record Setting(String applicationId, String sourceCode, String parentOrigin, String keyCiphertext,
                   String keyCipherVersion, long editVersion) {
        @Override
        public String toString() {
            return "Setting[applicationId=" + applicationId + ", editVersion=" + editVersion + "]";
        }
    }

    record EntityOption(String id, String entityCode, String entityName, String lifecycleMode, String storageMode,
            String status) {}

    record Grant(String id, String entityCode, String resourceTarget, String surface, String status) {}
    record Option(String id, String name) {}
    record CatalogGrant(String entityCode, String entityName, String resourceTarget, String surface) {}
    record CatalogOption(String entityCode, String id, String name) {}
    record Person(String sourceKey, String localId, String sourceCode, String externalId) {
        @Override
        public String toString() {
            return "Person[localId=" + localId + "]";
        }
    }
}
