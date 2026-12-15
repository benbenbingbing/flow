package com.workflow.process.definition.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.workflow.process.definition.infrastructure.persistence.record.ProcessDefinitionConfig;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 流程定义配置 Mapper
 */
@Mapper
public interface ProcessDefinitionConfigMapper extends BaseMapper<ProcessDefinitionConfig> {

    /**
     * 按期望修订号原子更新整份流程草稿。
     *
     * <p>更新条件与修订号递增必须由同一条 SQL 完成，避免“先查版本再更新”在并发请求间留下覆盖窗口。</p>
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param expectedRevision 预期修订版本，作为 {@code eq} 的输入影响后续处理
     * @param processName 流程名称，后续用于更新草稿{@code cas}时匹配或展示
     * @param description 描述，供本方法更新草稿{@code cas}时使用
     * @param category 类别，决定后续状态或结果的归类
     * @param bpmnXml BPMNXML，供本方法更新草稿{@code cas}时使用
     * @param draftHash 草稿哈希，供本方法更新草稿{@code cas}时使用
     * @return 1 表示更新成功，0 表示草稿不存在或修订号已经变化
     */
    default int updateDraftCas(String id, long expectedRevision, String processName,
            String description, String category, String bpmnXml, String draftHash) {
        return update(null, Wrappers.<ProcessDefinitionConfig>lambdaUpdate()
                .set(ProcessDefinitionConfig::getProcessName, processName)
                .set(ProcessDefinitionConfig::getDescription, description)
                .set(ProcessDefinitionConfig::getCategory, category)
                .set(ProcessDefinitionConfig::getBpmnXml, bpmnXml)
                .set(ProcessDefinitionConfig::getDraftHash, draftHash)
                // 修订号比较与递增继续在一条语句内完成，不能拆成读取后覆盖写入。
                .setIncrBy(ProcessDefinitionConfig::getDraftRevision, 1)
                .setSql("update_time = CURRENT_TIMESTAMP")
                .eq(ProcessDefinitionConfig::getId, id)
                .eq(ProcessDefinitionConfig::getDraftRevision, expectedRevision));
    }

    /**
     * Lock one process definition for a serialized publish transaction.
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 查询后的ID更新结果，供调用方继续处理
     */
    @Select("SELECT * FROM process_definition_config "
            + "WHERE id = #{id} "
            + "AND deleted = 0 FOR UPDATE")
    ProcessDefinitionConfig selectByIdForUpdate(
            @Param("id") String id);

    /**
     * 锁定流程配置的绑定门闩，包括已逻辑删除的配置。
     *
     * <p>已发布版本在配置删除后仍可能运行，因此实体绑定保护不能因 deleted=1
     * 跳过同一行锁。</p>
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 查询后的{@code any}ID绑定更新结果，供调用方继续处理
     */
    @Select("SELECT * FROM process_definition_config "
            + "WHERE id = #{id} FOR UPDATE")
    ProcessDefinitionConfig selectAnyByIdForBindingUpdate(
            @Param("id") String id);

    /**
     * 根据流程标识查询（排除已删除）
     *
     * @param processKey 流程键，后续用于授权校验、关联或幂等去重
     * @return 匹配的流程键；未找到时为空
     */
    default Optional<ProcessDefinitionConfig> findByProcessKey(String processKey) {
        return Optional.ofNullable(selectOne(Wrappers.<ProcessDefinitionConfig>lambdaQuery()
                .eq(ProcessDefinitionConfig::getProcessKey, processKey)
                .eq(ProcessDefinitionConfig::getDeleted, 0)));
    }

    /**
     * 按指定流程编码读取发布配置；空集合表示没有可选流程，不能省略范围条件。
     *
     * @param processKeys 流程键集合，供本方法查询已发布键集合时使用
     * @return 流程定义配置集合，供调用方遍历或展示
     */
    default List<ProcessDefinitionConfig> findPublishedByKeys(Collection<String> processKeys) {
        if (processKeys == null || processKeys.isEmpty()) {
            return List.of();
        }
        return selectList(Wrappers.<ProcessDefinitionConfig>lambdaQuery()
                .eq(ProcessDefinitionConfig::getStatus, "PUBLISHED")
                .in(ProcessDefinitionConfig::getProcessKey, processKeys)
                .orderByAsc(ProcessDefinitionConfig::getProcessKey));
    }

    /**
     * 检查流程标识是否存在（排除已删除）
     *
     * @param processKey 流程键，后续用于授权校验、关联或幂等去重
     * @return 流程键条件成立时为 true，否则为 false
     */
    default boolean existsByProcessKey(String processKey) {
        return selectCount(Wrappers.<ProcessDefinitionConfig>lambdaQuery()
                .eq(ProcessDefinitionConfig::getProcessKey, processKey)) > 0;
    }

    /**
     * 分页查询已发布流程，供子流程选择器按关键字在数据库内过滤和分页。
     *
     * @param page 分页参数（页码、页大小与总数统计）
     * @param excludeProcessId 需要排除的当前流程 ID，可为空
     * @param keywordPattern 已转义 LIKE 通配符并转小写的关键字模式，可为空
     * @return 当前页流程配置与总数
     */
    @Select("""
            <script>
            SELECT p.* FROM process_definition_config p
            WHERE p.deleted = 0 AND p.status = 'PUBLISHED'
            <if test="excludeProcessId != null and excludeProcessId != ''">
              AND p.id != #{excludeProcessId,jdbcType=VARCHAR}
            </if>
            <if test="keywordPattern != null">
              AND (LOWER(p.process_name) LIKE #{keywordPattern,jdbcType=VARCHAR} ESCAPE '!'
                OR LOWER(p.process_key) LIKE #{keywordPattern,jdbcType=VARCHAR} ESCAPE '!')
            </if>
            ORDER BY p.update_time DESC, p.id DESC
            </script>
            """)
    Page<ProcessDefinitionConfig> findPublishedPage(
            Page<ProcessDefinitionConfig> page,
            @Param("excludeProcessId") String excludeProcessId,
            @Param("keywordPattern") String keywordPattern);

    /**
     * 分页查询可用于绑定的流程：未绑定流程加上当前流程（若提供）。
     * 当前流程通过 SQL 条件与排序保留在首条，不依赖查询后内存插入。
     *
     * @param page 分页参数（页码、页大小与总数统计）
     * @param currentProcessId 当前已绑定流程 ID，可为空
     * @param keywordPattern 已转义 LIKE 通配符并转小写的关键字模式，可为空
     * @return 当前页可绑定流程配置与总数
     */
    @Select("""
            <script>
            SELECT p.* FROM process_definition_config p
            WHERE p.deleted = 0
              AND (NOT EXISTS (SELECT 1 FROM entity_definition e
                    WHERE e.active_process_definition_key = p.id)
                <if test="currentProcessId != null and currentProcessId != ''">
                  OR p.id = #{currentProcessId,jdbcType=VARCHAR}
                </if>)
            <if test="keywordPattern != null">
              AND (LOWER(p.process_name) LIKE #{keywordPattern,jdbcType=VARCHAR} ESCAPE '!'
                OR LOWER(p.process_key) LIKE #{keywordPattern,jdbcType=VARCHAR} ESCAPE '!')
            </if>
            <choose>
              <when test="currentProcessId != null and currentProcessId != ''">
                ORDER BY CASE WHEN p.id = #{currentProcessId,jdbcType=VARCHAR} THEN 0 ELSE 1 END,
                  p.update_time DESC, p.id DESC
              </when>
              <otherwise>
                ORDER BY p.update_time DESC, p.id DESC
              </otherwise>
            </choose>
            </script>
            """)
    Page<ProcessDefinitionConfig> findBindablePage(
            Page<ProcessDefinitionConfig> page,
            @Param("currentProcessId") String currentProcessId,
            @Param("keywordPattern") String keywordPattern);
}
