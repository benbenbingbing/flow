package com.workflow.entity.data.infrastructure.persistence.mapper;

import com.workflow.core.database.mybatis.OffsetPage;
import com.workflow.entity.data.application.model.SortSpec;
import org.apache.ibatis.annotations.*;
import org.apache.ibatis.mapping.StatementType;

import java.util.List;
import java.util.Map;

/**
 * 实体数据动态 Mapper
 * 支持动态表名和动态字段
 *
 * 注意：所有方法都需要传入 tableName 参数
 */
@Mapper
public interface EntityDataDynamicMapper {

    /** 导出使用复合游标和独立的选中 ID 条件，不能覆盖用户筛选或权限条件，也不重复 COUNT。 */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class,
            method = "selectExportBatch")
    @Options(statementType = StatementType.PREPARED, useCache = false)
    List<Map<String, Object>> selectExportBatch(
            @Param("page") OffsetPage<Map<String, Object>> page,
            @Param("tableName") String tableName,
            @Param("condition") Map<String, Object> condition,
            @Param("permissionSql") String permissionSql,
            @Param("permissionParameters") Map<String, Object> permissionParameters,
            @Param("selectedIds") List<String> selectedIds,
            @Param("cursor") com.workflow.entity.data.application.model.EntityExportBatch.Cursor cursor,
            @Param("sortColumn") String sortColumn,
            @Param("sortDirection") String sortDirection);

    /** 任务摘要只选固定展示列，可选 dataName 列由已发布字段元数据确定。 */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class,
            method = "selectTaskSummary")
    Map<String, Object> selectTaskSummary(@Param("tableName") String tableName,
                                         @Param("id") String id,
                                         @Param("dataNameColumn") String dataNameColumn);

    /**
     * 根据ID查询
     *
     * @param tableName 表名
     * @param id 数据ID
     * @return 数据Map
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectById")
    @Options(statementType = StatementType.PREPARED)
    Map<String, Object> selectById(@Param("tableName") String tableName, @Param("id") String id);

    /**
     * 在调用方事务中锁定并读取记录。
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return ID更新键值结果，供调用方继续处理
     */
    @ResultMap("entityDataRow")
    @SelectProvider(
            type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class,
            method = "selectByIdForUpdate")
    @Options(
            statementType = StatementType.PREPARED,
            useCache = false,
            flushCache = Options.FlushCachePolicy.TRUE)
    Map<String, Object> selectByIdForUpdate(
            @Param("tableName") String tableName,
            @Param("id") String id);

    /**
     * 根据ID查询（带数据权限过滤），仅返回权限校验通过且未删除的记录。
     *
     * @param tableName      数据表名
     * @param id             数据 ID
     * @param permissionSql  数据权限 SQL 片段
     * @param permissionParameters 权限参数集合，供本方法查询ID权限时使用
     * @return 数据 Map，无则返回 null
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectByIdWithPermission")
    @Options(statementType = StatementType.PREPARED)
    Map<String, Object> selectByIdWithPermission(
            @Param("tableName") String tableName,
            @Param("id") String id,
            @Param("permissionSql") String permissionSql,
            @Param("permissionParameters") Map<String, Object> permissionParameters);

    /**
     * 查询ID{@code including}已删除；查询结果供调用方展示或继续处理。
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return ID{@code including}已删除键值结果，供调用方继续处理
     */
    @ResultMap("entityDataRow")
    @SelectProvider(
            type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class,
            method = "selectByIdIncludingDeleted")
    @Options(statementType = StatementType.PREPARED)
    Map<String, Object> selectByIdIncludingDeleted(
            @Param("tableName") String tableName,
            @Param("id") String id);

    /**
     * 查询ID{@code including}已删除权限；查询结果供调用方展示或继续处理。
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param permissionSql 权限SQL，供本方法查询ID{@code including}已删除权限时使用
     * @param permissionParameters 权限参数集合，供本方法查询ID{@code including}已删除权限时使用
     * @return ID{@code including}已删除权限键值结果，供调用方继续处理
     */
    @ResultMap("entityDataRow")
    @SelectProvider(
            type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class,
            method = "selectByIdIncludingDeletedWithPermission")
    @Options(statementType = StatementType.PREPARED)
    Map<String, Object> selectByIdIncludingDeletedWithPermission(
            @Param("tableName") String tableName,
            @Param("id") String id,
            @Param("permissionSql") String permissionSql,
            @Param("permissionParameters") Map<String, Object> permissionParameters);

    /**
     * 根据流程实例ID查询
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param processInstanceId 流程实例 ID，用于定位流程及其关联任务或业务记录
     * @return 流程实例ID键值结果，供调用方继续处理
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectByProcessInstanceId")
    @Options(statementType = StatementType.PREPARED)
    Map<String, Object> selectByProcessInstanceId(@Param("tableName") String tableName,
                                                   @Param("processInstanceId") String processInstanceId);

    /**
     * 查询列表（全量未删除记录，按创建时间倒序）。
     *
     * @param tableName 数据表名
     * @return 数据 Map 列表
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectList")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectList(@Param("tableName") String tableName);

    /**
     * 以 MySQL exclusive locking read 查询全量未删除记录。
     *
     * <p>仅供已持有唯一值 gate、尚未触碰业务行的权威写前终检使用；
     * 独立 statement 并禁用缓存，保证 REPEATABLE READ 下读取当前已提交版本。</p>
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @return 实体数据集合，供调用方遍历或展示
     */
    @ResultMap("entityDataRow")
    @SelectProvider(
            type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class,
            method = "selectListForUpdate")
    @Options(
            statementType = StatementType.PREPARED,
            useCache = false,
            flushCache = Options.FlushCachePolicy.TRUE)
    List<Map<String, Object>> selectListForUpdate(
            @Param("tableName") String tableName);

    /**
     * 按表单唯一值的文本规范化语义预筛普通字符列，允许多取候选但不得漏报。
     * 完整归一化比较及条件唯一的结构化条件仍由应用层求值；大字段、数值和日期使用全量读取。
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param columnName 列名称，后续用于查询表单唯一候选集合时匹配或展示
     * @param normalizedValue 规范化值，供本方法查询表单唯一候选集合时使用
     * @param excludeRecordId 排除记录ID，后续用于查询表单唯一候选集合时定位或关联目标
     * @return 实体数据集合，供调用方遍历或展示
     */
    @ResultMap("entityDataRow")
    @SelectProvider(
            type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class,
            method = "selectFormUniqueCandidates")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectFormUniqueCandidates(
            @Param("tableName") String tableName,
            @Param("columnName") String columnName,
            @Param("normalizedValue") String normalizedValue,
            @Param("excludeRecordId") String excludeRecordId);

    /**
     * 以 MySQL exclusive locking read 按文本规范化语义查询唯一值候选。
     * 仅供 gate 后、业务写前的事务内权威终检使用。
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param columnName 列名称，后续用于查询表单唯一候选集合更新时匹配或展示
     * @param normalizedValue 规范化值，供本方法查询表单唯一候选集合更新时使用
     * @param excludeRecordId 排除记录ID，后续用于查询表单唯一候选集合更新时定位或关联目标
     * @return 实体数据集合，供调用方遍历或展示
     */
    @ResultMap("entityDataRow")
    @SelectProvider(
            type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class,
            method = "selectFormUniqueCandidatesForUpdate")
    @Options(
            statementType = StatementType.PREPARED,
            useCache = false,
            flushCache = Options.FlushCachePolicy.TRUE)
    List<Map<String, Object>> selectFormUniqueCandidatesForUpdate(
            @Param("tableName") String tableName,
            @Param("columnName") String columnName,
            @Param("normalizedValue") String normalizedValue,
            @Param("excludeRecordId") String excludeRecordId);

    /**
     * 条件查询
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @return 实体数据集合，供调用方遍历或展示
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectByCondition")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectByCondition(@Param("tableName") String tableName,
                                                 @Param("condition") Map<String, Object> condition);

    /**
     * 插入数据
     *
     * @param tableName 表名
     * @param data 数据Map（包含所有字段）
     * @return 影响行数
     */
    @InsertProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "insert")
    @Options(statementType = StatementType.PREPARED)
    int insert(@Param("tableName") String tableName, @Param("data") Map<String, Object> data);

    /**
     * 更新数据
     *
     * @param tableName 表名
     * @param data 数据Map（必须包含id字段）
     * @return 影响行数
     */
    @UpdateProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "update")
    @Options(statementType = StatementType.PREPARED)
    int update(@Param("tableName") String tableName, @Param("data") Map<String, Object> data);

    /**
     * 更新当前任务信息，允许清空任务字段
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param currentTaskId 当前任务ID，写入当前任务信息供后续待办展示和状态同步
     * @param currentTaskName 当前任务名称，写入当前任务信息供后续待办展示和状态同步
     * @param currentTaskAssignee 当前任务办理人，写入当前任务信息供后续待办展示和状态同步
     * @return 更新后的当前任务结果，供调用方继续处理
     */
    @UpdateProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "updateCurrentTask")
    @Options(statementType = StatementType.PREPARED)
    int updateCurrentTask(@Param("tableName") String tableName,
                          @Param("id") String id,
                          @Param("currentTaskId") String currentTaskId,
                          @Param("currentTaskName") String currentTaskName,
                          @Param("currentTaskAssignee") String currentTaskAssignee);

    /**
     * 逻辑删除
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 删除后的ID结果，供调用方继续处理
     */
    @UpdateProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "deleteById")
    @Options(statementType = StatementType.PREPARED)
    int deleteById(@Param("tableName") String tableName, @Param("id") String id);

    /**
     * 物理删除
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 处理后的物理删除ID结果，供调用方继续处理
     */
    @DeleteProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "physicalDeleteById")
    @Options(statementType = StatementType.PREPARED)
    int physicalDeleteById(@Param("tableName") String tableName, @Param("id") String id);

    /**
     * 查询列表（带数据权限过滤）
     */
    /**
     * 查询列表（带数据权限过滤）
     *
     * @param tableName     数据表名
     * @param permissionSql 数据权限 SQL 片段
     * @param permissionParameters 权限参数集合，供本方法查询列表权限时使用
     * @return 数据 Map 列表
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectListWithPermission")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectListWithPermission(@Param("tableName") String tableName,
                                                        @Param("permissionSql") String permissionSql,
                                                        @Param("permissionParameters") Map<String, Object> permissionParameters);

    /**
     * 分页查询（不带条件），按创建时间倒序。
     *
     * @param tableName 数据表名
     * @param offset    偏移量
     * @param limit     每页数量
     * @return 数据 Map 列表
     */
    default List<Map<String, Object>> selectPage(String tableName, long offset, long limit) {
        return selectPage(tableName, offset, limit, null, null);
    }

    default List<Map<String, Object>> selectPage(String tableName, long offset, long limit,
            String sortColumn, String sortDirection) {
        return selectPage(tableName, offset, limit, toSortSpecs(sortColumn, sortDirection));
    }

    default List<Map<String, Object>> selectPage(String tableName, long offset, long limit,
            List<SortSpec> sorts) {
        return selectPageRows(new OffsetPage<>(offset, limit), tableName, sorts);
    }

    /** 将单列旧调用参数转换为有序排序列表，空字段表示不指定排序。 */
    static List<SortSpec> toSortSpecs(String sortColumn, String sortDirection) {
        return sortColumn == null || sortColumn.isBlank()
                ? List.of() : List.of(new SortSpec(sortColumn, sortDirection));
    }

    /**
     * 复杂查询保留业务 SQL，行范围由 MyBatis-Plus 分页插件生成。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @return 实体数据集合，供调用方遍历或展示
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectPage")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectPageRows(
            @Param("page") com.baomidou.mybatisplus.core.metadata.IPage<?> page,
            @Param("tableName") String tableName,
            @Param("sorts") List<SortSpec> sorts);

    /**
     * 选择器专用：在数据库内按名称或编号过滤并计数，避免整表读入内存后再筛选分页。
     *
     * @param tableName 目标物理表名
     * @param keywordPattern 已转小写并转义通配符的包含匹配模式，可为空
     * @param permissionSql 数据权限 SQL 片段
     * @param permissionParameters 权限参数集合
     * @return 符合条件的记录总数
     */
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "countSelectorRows")
    @Options(statementType = StatementType.PREPARED)
    long countSelectorRows(@Param("tableName") String tableName,
                           @Param("keywordPattern") String keywordPattern,
                           @Param("permissionSql") String permissionSql,
                           @Param("permissionParameters") Map<String, Object> permissionParameters);

    /**
     * 选择器专用：在数据库内完成关键字过滤、排序和行范围截取。
     *
     * @param page 分页参数，限制返回行范围
     * @param tableName 目标物理表名
     * @param keywordPattern 已转小写并转义通配符的包含匹配模式，可为空
     * @param permissionSql 数据权限 SQL 片段
     * @param permissionParameters 权限参数集合
     * @return 当前页数据行
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectSelectorRows")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectSelectorRows(@Param("page") com.baomidou.mybatisplus.core.metadata.IPage<?> page,
                                                 @Param("tableName") String tableName,
                                                 @Param("keywordPattern") String keywordPattern,
                                                 @Param("permissionSql") String permissionSql,
                                                 @Param("permissionParameters") Map<String, Object> permissionParameters);

    /**
     * 分页查询（带数据权限过滤），按创建时间倒序。
     *
     * @param tableName     数据表名
     * @param permissionSql 数据权限 SQL 片段
     * @param permissionParameters 权限参数集合，供本方法查询分页权限时使用
     * @param offset        偏移量
     * @param limit         每页数量
     * @return 数据 Map 列表
     */
    default List<Map<String, Object>> selectPageWithPermission(String tableName, String permissionSql, Map<String, Object> permissionParameters, long offset, long limit) {
        return selectPageWithPermission(tableName, permissionSql, permissionParameters,
                offset, limit, null, null);
    }

    default List<Map<String, Object>> selectPageWithPermission(String tableName,
            String permissionSql, Map<String, Object> permissionParameters, long offset,
            long limit, String sortColumn, String sortDirection) {
        return selectPageWithPermission(tableName, permissionSql, permissionParameters,
                offset, limit, toSortSpecs(sortColumn, sortDirection));
    }

    default List<Map<String, Object>> selectPageWithPermission(String tableName,
            String permissionSql, Map<String, Object> permissionParameters, long offset,
            long limit, List<SortSpec> sorts) {
        return selectPageWithPermissionRows(new OffsetPage<>(offset, limit), tableName,
                permissionSql, permissionParameters, sorts);
    }

    /**
     * 复杂查询保留业务 SQL，行范围由 MyBatis-Plus 分页插件生成。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param permissionSql 权限SQL，供本方法查询分页权限行时使用
     * @param permissionParameters 权限参数集合，供本方法查询分页权限行时使用
     * @return 实体数据集合，供调用方遍历或展示
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectPageWithPermission")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectPageWithPermissionRows(
            @Param("page") com.baomidou.mybatisplus.core.metadata.IPage<?> page,
            @Param("tableName") String tableName,
            @Param("permissionSql") String permissionSql,
            @Param("permissionParameters") Map<String, Object> permissionParameters,
            @Param("sorts") List<SortSpec> sorts);

    /**
     * 条件查询（带数据权限过滤）
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @param permissionSql 权限SQL，供本方法查询条件权限时使用
     * @param permissionParameters 权限参数集合，供本方法查询条件权限时使用
     * @return 实体数据集合，供调用方遍历或展示
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectByConditionWithPermission")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectByConditionWithPermission(@Param("tableName") String tableName,
                                                               @Param("condition") Map<String, Object> condition,
                                                               @Param("permissionSql") String permissionSql,
                                                               @Param("permissionParameters") Map<String, Object> permissionParameters);

    /**
     * 分页条件查询（不带权限过滤），按创建时间倒序。
     *
     * @param tableName 数据表名
     * @param condition 查询条件
     * @param offset    偏移量
     * @param limit     每页数量
     * @return 数据 Map 列表
     */
    default List<Map<String, Object>> selectPageByCondition(String tableName, Map<String, Object> condition, long offset, long limit) {
        return selectPageByCondition(tableName, condition, offset, limit, null, null);
    }

    default List<Map<String, Object>> selectPageByCondition(String tableName,
            Map<String, Object> condition, long offset, long limit, String sortColumn,
            String sortDirection) {
        return selectPageByCondition(tableName, condition, offset, limit,
                toSortSpecs(sortColumn, sortDirection));
    }

    default List<Map<String, Object>> selectPageByCondition(String tableName,
            Map<String, Object> condition, long offset, long limit, List<SortSpec> sorts) {
        return selectPageByConditionRows(new OffsetPage<>(offset, limit), tableName,
                condition, sorts);
    }

    /**
     * 复杂查询保留业务 SQL，行范围由 MyBatis-Plus 分页插件生成。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @return 实体数据集合，供调用方遍历或展示
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectPageByCondition")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectPageByConditionRows(
            @Param("page") com.baomidou.mybatisplus.core.metadata.IPage<?> page,
            @Param("tableName") String tableName,
            @Param("condition") Map<String, Object> condition,
            @Param("sorts") List<SortSpec> sorts);

    /**
     * 分页条件查询（带数据权限过滤），按创建时间倒序。
     *
     * @param tableName     数据表名
     * @param condition     查询条件
     * @param permissionSql 数据权限 SQL 片段
     * @param permissionParameters 权限参数集合，供本方法查询分页条件权限时使用
     * @param offset        偏移量
     * @param limit         每页数量
     * @return 数据 Map 列表
     */
    default List<Map<String, Object>> selectPageByConditionWithPermission(String tableName, Map<String, Object> condition, String permissionSql, Map<String, Object> permissionParameters, long offset, long limit) {
        return selectPageByConditionWithPermission(tableName, condition, permissionSql,
                permissionParameters, offset, limit, null, null);
    }

    default List<Map<String, Object>> selectPageByConditionWithPermission(String tableName,
            Map<String, Object> condition, String permissionSql,
            Map<String, Object> permissionParameters, long offset, long limit,
            String sortColumn, String sortDirection) {
        return selectPageByConditionWithPermission(tableName, condition, permissionSql,
                permissionParameters, offset, limit, toSortSpecs(sortColumn, sortDirection));
    }

    default List<Map<String, Object>> selectPageByConditionWithPermission(String tableName,
            Map<String, Object> condition, String permissionSql,
            Map<String, Object> permissionParameters, long offset, long limit,
            List<SortSpec> sorts) {
        return selectPageByConditionWithPermissionRows(new OffsetPage<>(offset, limit),
                tableName, condition, permissionSql, permissionParameters, sorts);
    }

    /**
     * 复杂查询保留业务 SQL，行范围由 MyBatis-Plus 分页插件生成。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @param permissionSql 权限SQL，供本方法查询分页条件权限行时使用
     * @param permissionParameters 权限参数集合，供本方法查询分页条件权限行时使用
     * @return 实体数据集合，供调用方遍历或展示
     */
    @ResultMap("entityDataRow")
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "selectPageByConditionWithPermission")
    @Options(statementType = StatementType.PREPARED)
    List<Map<String, Object>> selectPageByConditionWithPermissionRows(
            @Param("page") com.baomidou.mybatisplus.core.metadata.IPage<?> page,
            @Param("tableName") String tableName,
            @Param("condition") Map<String, Object> condition,
            @Param("permissionSql") String permissionSql,
            @Param("permissionParameters") Map<String, Object> permissionParameters,
            @Param("sorts") List<SortSpec> sorts);

    /**
     * 统计数量
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @return 符合条件的实体数据动态数量
     */
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "count")
    @Options(statementType = StatementType.PREPARED)
    long count(@Param("tableName") String tableName);

    /**
     * 统计数量（根据条件）
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @return 符合条件的条件数量
     */
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "countByCondition")
    @Options(statementType = StatementType.PREPARED)
    long countByCondition(@Param("tableName") String tableName,
                          @Param("condition") Map<String, Object> condition);

    /**
     * 统计数量（带数据权限过滤）
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param permissionSql 权限SQL，供本方法统计权限时使用
     * @param permissionParameters 权限参数集合，供本方法统计权限时使用
     * @return 符合条件的权限数量
     */
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "countWithPermission")
    @Options(statementType = StatementType.PREPARED)
    long countWithPermission(@Param("tableName") String tableName,
                             @Param("permissionSql") String permissionSql,
                             @Param("permissionParameters") Map<String, Object> permissionParameters);

    /**
     * 统计数量（根据条件并带数据权限过滤）。
     *
     * @param tableName     数据表名
     * @param condition     查询条件
     * @param permissionSql 数据权限 SQL 片段
     * @param permissionParameters 权限参数集合，供本方法统计条件权限时使用
     * @return 记录总数
     */
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "countByConditionWithPermission")
    @Options(statementType = StatementType.PREPARED)
    long countByConditionWithPermission(
            @Param("tableName") String tableName,
            @Param("condition") Map<String, Object> condition,
            @Param("permissionSql") String permissionSql,
            @Param("permissionParameters") Map<String, Object> permissionParameters);

    /** 按实体查询权限和条件汇总已发布的数值列。 */
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "sumByCondition")
    @Options(statementType = StatementType.PREPARED)
    java.math.BigDecimal sumByCondition(@Param("tableName") String tableName, @Param("column") String column,
            @Param("condition") Map<String, Object> condition, @Param("permissionSql") String permissionSql,
            @Param("permissionParameters") Map<String, Object> permissionParameters);

    /** 统计已关联流程实例（process_instance_id 非空）的记录数量。 */
    @SelectProvider(type = com.workflow.entity.data.infrastructure.persistence.provider.EntityDataSqlProvider.class, method = "countProcessInstances")
    @Options(statementType = StatementType.PREPARED)
    long countProcessInstances(@Param("tableName") String tableName);
}
