package com.workflow.entity.data.application;

import com.workflow.entity.data.application.model.EntityExportBatch;
import com.workflow.entity.data.application.model.SortSpec;

import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.admin.security.context.UserContext;
import com.workflow.contracts.entity.list.model.DataScopePlan;
import com.workflow.core.error.ForbiddenException;
import com.workflow.core.result.PageRequest;
import com.workflow.core.result.PageResult;
import com.workflow.core.logging.LogValue;
import com.workflow.entity.data.api.response.EntityDataDTO;
import com.workflow.entity.data.application.mapping.EntityRuntimeRecordMapper;
import com.workflow.entity.data.infrastructure.persistence.mapper.EntityDataDynamicMapper;
import com.workflow.entity.definition.application.EntityPublishedSnapshotService;
import com.workflow.entity.definition.application.model.EntityPublishedSnapshot;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityDefinition;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityField;
import com.workflow.entity.permission.application.model.DataPermissionResult;
import com.workflow.entity.permission.application.DataPermissionEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 动态实体聚合查询服务。
 *
 * <p>业务数据写入统一由 TrustedEntityRecordMutationPort 进入变更管道，本服务不提供写方法。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EntityDataDynamicService implements com.workflow.port.entity.EntityTaskSummaryPort {

    private final EntityDataDynamicMapper dynamicMapper;
    private final EntityDefinitionMapper definitionMapper;
    private final DynamicTableService dynamicTableService;
    private final EntityRuntimeRecordMapper recordMapper;
    private final EntityRelationRuntimeService relationRuntimeService;
    private final EntityMultiValueRuntimeService multiValueRuntimeService;
    private final DataPermissionEngine dataPermissionEngine;
    private final SysUserService sysUserService;
    private final EntityPublishedSnapshotService snapshotService;

    /**
     * 按实体编码查询实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @return 实体数据集合，供调用方遍历或展示
     */
    @Transactional(readOnly = true)
    public List<EntityDataDTO> findByEntityCode(String entityCode) {
        return findByEntityCode(entityCode, null);
    }

    /**
     * 按实体编码查询实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @return 实体数据集合，供调用方遍历或展示
     */
    @Transactional(readOnly = true)
    public List<EntityDataDTO> findByEntityCode(
            String entityCode,
            String listKey) {
        String tableName = dynamicTableService.getTableName(entityCode);
        DataPermissionResult permission =
                getDataPermission(entityCode, listKey);

        List<Map<String, Object>> dataList;
        if (!permission.isHasPermission()) {
            dataList = new ArrayList<>();
        } else if (!permission.isNeedFilter()) {
            dataList = dynamicMapper.selectList(tableName);
        } else {
            dataList = dynamicMapper.selectListWithPermission(
                    tableName,
                    permission.getSqlCondition(),
                            permission.getSqlParameters());
        }

        List<EntityField> runtimeFields = getRuntimeFields(entityCode);
        List<EntityDataDTO> records = dataList.stream()
                .map(data -> recordMapper.toDto(
                        data,
                        entityCode,
                        runtimeFields))
                .toList();
        enrichMultiValues(entityCode, records);
        return records;
    }

    /**
     * 按实体编码查询简要实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @return 实体数据集合，供调用方遍历或展示
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> findByEntityCodeSimple(
            String entityCode) {
        return findByEntityCodeSimple(entityCode, null);
    }

    /**
     * 按实体编码查询简要实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @return 实体数据集合，供调用方遍历或展示
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> findByEntityCodeSimple(
            String entityCode,
            String listKey) {
        String tableName = dynamicTableService.getTableName(entityCode);
        DataPermissionResult permission =
                getDataPermission(entityCode, listKey);

        if (!permission.isHasPermission()) {
            return new ArrayList<>();
        }
        if (!permission.isNeedFilter()) {
            return dynamicMapper.selectList(tableName);
        }
        return dynamicMapper.selectListWithPermission(
                tableName,
                permission.getSqlCondition(),
                            permission.getSqlParameters());
    }

    /**
     * 选择器专用分页：按名称或编号任一包含关键字筛选，过滤、排序、分页均在数据库完成。
     * 与旧实现保持相同的字段输出与数据权限范围，避免整表读入内存后筛选。
     *
     * @param entityCode 实体编码
     * @param keyword 搜索关键字，匹配名称或编号
     * @param pageNum 页码
     * @param pageSize 每页数量
     * @return 当前页数据行与总数
     */
    @Transactional(readOnly = true)
    public PageResult<Map<String, Object>> findSelectorPage(
            String entityCode,
            String keyword,
            Integer pageNum,
            Integer pageSize) {
        PageRequest page = PageRequest.normalize(pageNum, pageSize, 10, 100);
        DataPermissionResult permission = getDataPermission(entityCode, null);
        if (!permission.isHasPermission()) {
            return new PageResult<>(List.of(), 0, page.pageNumber(), page.pageSize());
        }
        String tableName = dynamicTableService.getTableName(entityCode);
        String permissionSql = permission.isNeedFilter() ? permission.getSqlCondition() : null;
        Map<String, Object> permissionParameters = permission.isNeedFilter()
                ? permission.getSqlParameters() : null;
        String keywordPattern = selectorPattern(keyword);
        long total = dynamicMapper.countSelectorRows(
                tableName, keywordPattern, permissionSql, permissionParameters);
        if (page.offset() >= total) {
            return new PageResult<>(List.of(), total, page.pageNumber(), page.pageSize());
        }
        List<Map<String, Object>> rows = dynamicMapper.selectSelectorRows(
                new com.workflow.core.database.mybatis.OffsetPage<>(page.offset(), page.pageSize()),
                tableName,
                keywordPattern,
                permissionSql,
                permissionParameters);
        return new PageResult<>(rows, total, page.pageNumber(), page.pageSize());
    }

    /** 转义 LIKE 通配符并统一小写，保持与旧 Java contains 一致的字面包含语义。 */
    private static String selectorPattern(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String normalized = keyword.trim().toLowerCase(java.util.Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + normalized + "%";
    }

    /**
     * 按筛选条件分页查询实体数据；结果供列表展示。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @param requestedPageNum 请求页码，后续归一化并换算为数据库查询偏移
     * @param requestedPageSize 请求页大小，后续限制单次查询和返回数量
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public PageResult<EntityDataDTO> findPage(
            String entityCode,
            String listKey,
            Map<String, Object> condition,
            long requestedPageNum,
            long requestedPageSize) {
        return findPage(entityCode, listKey, condition, requestedPageNum,
                requestedPageSize, List.of());
    }

    /**
     * 按已发布实体字段排序后分页，供配置驱动的列表使用。排序在 SQL 分页之前执行，
     * 避免只调整当前页造成跨页顺序错误；普通调用仍沿用创建时间倒序。
     *
     * @param sortField 列表配置中的字段编码；为空使用默认顺序
     * @param sortDirection ASC 或 DESC，不能包含 SQL 片段
     */
    @Transactional(readOnly = true)
    public PageResult<EntityDataDTO> findPage(
            String entityCode,
            String listKey,
            Map<String, Object> condition,
            long requestedPageNum,
            long requestedPageSize,
            String sortField,
            String sortDirection) {
        return findPage(entityCode, listKey, condition, requestedPageNum, requestedPageSize,
                toSorts(sortField, sortDirection));
    }

    /**
     * 按有序多列排序在数据库分页前执行排序，数组顺序即排序优先级。
     * 空列表沿用默认创建时间倒序；字段编码在 SQL 生成前转换为发布字段对应的物理列。
     */
    @Transactional(readOnly = true)
    public PageResult<EntityDataDTO> findPage(
            String entityCode,
            String listKey,
            Map<String, Object> condition,
            long requestedPageNum,
            long requestedPageSize,
            List<SortSpec> sorts) {
        return findPageWithPermission(
                entityCode,
                condition,
                requestedPageNum,
                requestedPageSize,
                getDataPermission(entityCode, listKey),
                sorts == null ? List.of() : sorts);
    }

    /** 使用发布字段和调用方提供的条件分页，行范围由 Port 调用方确定。 */
    @Transactional(readOnly = true)
    public PageResult<EntityDataDTO> pageForPort(String entityCode, Map<String, Object> condition,
            long pageNumber, long pageSize, String sortField, String sortDirection) {
        return findPageWithPermission(entityCode, condition, pageNumber, pageSize,
                DataPermissionResult.allowAll(), toSorts(sortField, sortDirection));
    }

    /**
     * 导出专用有界查询，不执行 COUNT，也不从头扫描已导出的记录。
     * selectedIds 为 null 表示全量导出，空集合表示无选中记录；两者不能混淆。
     * 每批重新执行数据权限和多值条件，所有条件按 AND 生效。
     */
    @Transactional(readOnly = true)
    public EntityExportBatch findExportBatch(String entityCode, String listKey, Map<String, Object> condition,
            List<String> selectedIds, EntityExportBatch.Cursor cursor, String sortField, String sortDirection) {
        DataPermissionResult permission = getDataPermission(entityCode, listKey);
        if (!permission.isHasPermission() || (selectedIds != null && selectedIds.isEmpty())) {
            return new EntityExportBatch(List.of(), null);
        }
        if (selectedIds != null && selectedIds.size() > 5_000) {
            throw new IllegalArgumentException("导出选中 ID 不能超过 5000 个");
        }
        var prepared = multiValueRuntimeService.prepareConditions(requireDefinition(entityCode), condition);
        permission.intersect(prepared.sqlCondition());
        if (!permission.isHasPermission()) return new EntityExportBatch(List.of(), null);
        List<EntityField> runtimeFields = getRuntimeFields(entityCode);
        var typed = EntityQueryConditions.fromPublishedFields(prepared.condition(), runtimeFields);
        String sortColumn = resolveSortColumn(runtimeFields, typed, sortField);
        var rows = dynamicMapper.selectExportBatch(new com.workflow.core.database.mybatis.OffsetPage<>(0, 200),
                dynamicTableService.getTableName(entityCode), typed,
                permission.isNeedFilter() ? permission.getSqlCondition() : null, permission.getSqlParameters(),
                selectedIds, cursor, sortColumn, sortDirection);
        List<EntityDataDTO> records = rows.stream()
                .map(row -> recordMapper.toDto(row, entityCode, runtimeFields)).toList();
        enrichMultiValues(entityCode, records);
        if (rows.isEmpty()) return new EntityExportBatch(records, null);
        Map<String, Object> last = rows.get(rows.size() - 1);
        return new EntityExportBatch(records,
                new EntityExportBatch.Cursor(last.get(sortColumn == null ? "create_time" : sortColumn),
                        String.valueOf(last.get("id"))));
    }

    /**
     * 按用户权限分页查询实体数据；结果供列表展示。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @param requestedPageNum 请求页码，后续归一化并换算为数据库查询偏移
     * @param requestedPageSize 请求页大小，后续限制单次查询和返回数量
     * @param user 目标用户信息，后续用于权限计算或业务规则判断
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public PageResult<EntityDataDTO> findPageForUser(
            String entityCode,
            String listKey,
            Map<String, Object> condition,
            long requestedPageNum,
            long requestedPageSize,
            SysUser user) {
        return findPageWithPermission(
                entityCode,
                condition,
                requestedPageNum,
                requestedPageSize,
                dataPermissionEngine.calculatePermission(
                        entityCode,
                        listKey,
                        user), List.of());
    }

    /**
     * 按筛选条件分页查询实体数据；结果供列表展示。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @param requestedPageNum 请求页码，后续归一化并换算为数据库查询偏移
     * @param requestedPageSize 请求页大小，后续限制单次查询和返回数量
     * @param plan 数据范围方案，后续提供 SQL 条件和参数以限制查询结果
     * @return 符合条件的实体数据结果，供调用方继续处理
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    @Transactional(readOnly = true)
    public PageResult<EntityDataDTO> findPageWithDataScopePlan(
            String entityCode,
            Map<String, Object> condition,
            long requestedPageNum,
            long requestedPageSize,
            DataScopePlan plan) {
        if (plan == null
                || plan.sqlFragment() == null
                || plan.sqlFragment().isBlank()) {
            throw new IllegalArgumentException(
                    "数据权限计划不能为空");
        }
        DataPermissionResult permission = plan.allowed()
                ? createAllowedPermission(plan)
                : DataPermissionResult.denyAll();
        permission.setMatchedRuleNames(plan.matchedPolicies());
        permission.setReleaseVersion(plan.releaseVersion());
        permission.setExplanation(plan.explanation());
        return findPageWithPermission(
                entityCode,
                condition,
                requestedPageNum,
                requestedPageSize,
                permission, List.of());
    }

    /**
     * 列表扩展计划必须将条件和参数一起传递，包含类型明确的 SQL NULL。
     *
     * @param plan 数据范围方案，后续提供 SQL 条件和参数以限制查询结果
     * @return 创建后的允许权限结果，供调用方继续处理
     */
    private DataPermissionResult createAllowedPermission(
            DataScopePlan plan) {
        if ("1=1".equals(plan.sqlFragment())) {
            return DataPermissionResult.allowAll();
        }
        return DataPermissionResult.withCondition(
                plan.sqlFragment(), plan.parameters());
    }

    /**
     * 按用户权限分页查询实体数据；结果供列表展示。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @param requestedPageNum 请求页码，后续归一化并换算为数据库查询偏移
     * @param requestedPageSize 请求页大小，后续限制单次查询和返回数量
     * @param permission 数据访问权限，后续与查询条件合并以限制可见记录
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    private PageResult<EntityDataDTO> findPageWithPermission(
            String entityCode,
            Map<String, Object> condition,
            long requestedPageNum,
            long requestedPageSize,
            DataPermissionResult permission,
            List<SortSpec> sorts) {
        long pageNum = Math.max(1, requestedPageNum);
        long pageSize = Math.max(
                1,
                Math.min(200, requestedPageSize));
        long offset = (pageNum - 1) * pageSize;
        String tableName =
                dynamicTableService.getTableName(entityCode);
        EntityDefinition definition =
                requireDefinition(entityCode);
        EntityMultiValueRuntimeService.PreparedConditions prepared =
                multiValueRuntimeService.prepareConditions(
                        definition,
                        condition);
        permission.intersect(prepared.sqlCondition());
        if (!permission.isHasPermission()) {
            return new PageResult<>(
                    List.of(),
                    0,
                    pageNum,
                    pageSize);
        }

        List<EntityField> runtimeFields = getRuntimeFields(entityCode);
        var preparedCondition = EntityQueryConditions.fromPublishedFields(prepared.condition(), runtimeFields);
        List<SortSpec> resolvedSorts = resolveSortColumns(runtimeFields, preparedCondition, sorts);
        PageRows pageRows = loadPageRows(
                tableName,
                preparedCondition,
                permission,
                offset,
                pageSize,
                resolvedSorts);
        List<EntityDataDTO> records =
                pageRows.rows().stream()
                        .map(data -> recordMapper.toDto(
                                data,
                                entityCode,
                                runtimeFields))
                        .toList();
        enrichMultiValues(entityCode, records);
        return new PageResult<>(
                records,
                pageRows.total(),
                pageNum,
                pageSize);
    }

    /**
     * 按筛选条件分页查询分页行；结果供列表展示。
     *
     * @param tableName 目标物理表名，后续用于构造查询或表结构操作
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @param permission 数据访问权限，后续与查询条件合并以限制可见记录
     * @param offset 偏移参数，用于限制后续查询范围和返回数量
     * @param pageSize 分页大小参数，用于限制后续查询范围和返回数量
     * @return 符合条件的分页行结果，供调用方继续处理
     */
    private PageRows loadPageRows(
            String tableName,
            Map<String, Object> condition,
            DataPermissionResult permission,
            long offset,
            long pageSize,
            List<SortSpec> sorts) {
        boolean hasCondition =
                condition != null && !condition.isEmpty();
        if (hasCondition && permission.isNeedFilter()) {
            return new PageRows(
                    dynamicMapper.countByConditionWithPermission(
                            tableName,
                            condition,
                            permission.getSqlCondition(),
                            permission.getSqlParameters()),
                    dynamicMapper.selectPageByConditionWithPermission(
                            tableName,
                            condition,
                            permission.getSqlCondition(),
                            permission.getSqlParameters(),
                            offset,
                            pageSize,
                            sorts));
        }
        if (hasCondition) {
            return new PageRows(
                    dynamicMapper.countByCondition(
                            tableName,
                            condition),
                    dynamicMapper.selectPageByCondition(
                            tableName,
                            condition,
                            offset,
                            pageSize,
                            sorts));
        }
        if (permission.isNeedFilter()) {
            return new PageRows(
                    dynamicMapper.countWithPermission(
                            tableName,
                            permission.getSqlCondition(),
                            permission.getSqlParameters()),
                    dynamicMapper.selectPageWithPermission(
                            tableName,
                            permission.getSqlCondition(),
                            permission.getSqlParameters(),
                            offset,
                            pageSize,
                            sorts));
        }
        return new PageRows(
                dynamicMapper.count(tableName),
                dynamicMapper.selectPage(
                        tableName,
                        offset,
                        pageSize,
                        sorts));
    }

    /**
     * 保留发布字段的既有物理列映射。内置字段可能没有独立的快照条目，此时复用查询用的建表元数据，
     * 例如「数据名称」始终存储于主表的 name 列。无法解析的字段仍会在执行 SQL 前被拒绝。
     */
    private String resolveSortColumn(List<EntityField> fields, EntityQueryConditions query, String sortField) {
        if (sortField == null || sortField.isBlank()) {
            return null;
        }
        return fields.stream()
                .filter(field -> sortField.equals(field.getFieldCode()))
                .map(EntityField::getDbColumnName)
                .filter(column -> column != null && column.matches("[A-Za-z][A-Za-z0-9_]*"))
                .findFirst()
                .orElseGet(() -> query.column(sortField).name());
    }

    /** 将排序字段编码转换为发布字段对应的物理列，保留配置顺序；未配置排序返回空列表。 */
    private List<SortSpec> resolveSortColumns(
            List<EntityField> fields,
            EntityQueryConditions query,
            List<SortSpec> sorts) {
        if (sorts == null || sorts.isEmpty()) {
            return List.of();
        }
        List<SortSpec> resolved = new ArrayList<>();
        for (SortSpec sort : sorts) {
            if (sort == null || sort.field() == null || sort.field().isBlank()) {
                continue;
            }
            String column = resolveSortColumn(fields, query, sort.field());
            if (column != null && !column.isBlank()) {
                resolved.add(new SortSpec(column, sort.direction()));
            }
        }
        return resolved;
    }

    private List<SortSpec> toSorts(String sortField, String sortDirection) {
        if (sortField == null || sortField.isBlank()) {
            return List.of();
        }
        return List.of(new SortSpec(sortField, sortDirection));
    }

    /**
     * 按ID查询实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityDataDTO findById(
            String entityCode,
            String id) {
        EntityDataDTO record = findByIdForPort(entityCode, id);
        if (record == null) {
            throw new com.workflow.port.entity.error.mutation.EntityMutationTargetNotFoundException(entityCode, id);
        }
        return record;
    }

    /** 按实体和主键读取未逻辑删除的记录，未命中返回 null。调用方负责授权。 */
    @Transactional(readOnly = true)
    public EntityDataDTO findByIdForPort(String entityCode, String id) {
        var data = dynamicMapper.selectById(dynamicTableService.getTableName(entityCode), id);
        return data == null ? null : assembleAggregate(data, entityCode);
    }

    /**
     * 任务投影内部读取：只选择当前列表字段，不展开关系或多值集合。
     * 只有来源确实不存在时返回空摘要；查询故障继续抛出，不能把失败误记为已回填。
     */
    @Override
    @Transactional(readOnly = true)
    public com.workflow.port.entity.model.EntityTaskSummary findTaskSummary(String entityCode, String recordId) {
        var empty = com.workflow.port.entity.model.EntityTaskSummary.empty();
        if (entityCode == null || recordId == null
                || definitionMapper.findByEntityCode(entityCode).isEmpty()) return empty;
        String customNameColumn = getRuntimeFields(entityCode).stream()
                .filter(field -> "name".equals(field.getFieldCode()))
                .map(field -> field.getDbColumnName())
                .filter(column -> column != null && !column.equals("name"))
                .findFirst().orElse(null);
        Map<String, Object> data = dynamicMapper.selectTaskSummary(
                dynamicTableService.getTableName(entityCode), recordId, customNameColumn);
        if (data == null) return empty;
        return new com.workflow.port.entity.model.EntityTaskSummary(
                summaryText(data.get("name")), summaryText(data.get("code")), summaryText(data.get("data_name")),
                summaryText(data.get("current_task_name")), summaryText(data.get("status")));
    }

    private String summaryText(Object value) { return value == null ? null : value.toString(); }

    /**
     * 按ID查询当前用户可访问的实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @return 符合条件的实体数据结果，供调用方继续处理
     * @throws ForbiddenException 当前用户缺少所需访问权限时抛出
     */
    @Transactional(readOnly = true)
    public EntityDataDTO findAccessibleById(
            String entityCode,
            String id,
            String listKey) {
        return assembleAggregate(findAccessibleRecord(entityCode, id, listKey), entityCode);
    }

    /** 查询记录入口时将缺失和数据范围拒绝折叠为空，避免只读探测标记外层签发事务回滚。 */
    @Transactional(readOnly = true)
    public EntityDataDTO findDetailCandidate(String entityCode, String id, String listKey) {
        Map<String, Object> row;
        try {
            row = findAccessibleRecord(entityCode, id, listKey);
        } catch (ForbiddenException denied) {
            return null;
        }
        return assembleAggregate(row, entityCode);
    }

    /** Java 目录查询区分访问被拒绝与可见范围内未命中，避免透露范围外记录是否存在。 */
    @Transactional(readOnly = true)
    public EntityDataDTO findVisibleById(String entityCode, String id) {
        return findVisibleById(entityCode, id, null);
    }

    /** 在调用方已校验列表入口权限后，按该列表的发布范围读取详情。 */
    @Transactional(readOnly = true)
    public EntityDataDTO findVisibleById(String entityCode, String id, String listKey) {
        Map<String, Object> row = findAccessibleRecord(entityCode, id, listKey, true);
        return row == null ? null : assembleAggregate(row, entityCode);
    }

    /**
     * 事件按主键取数沿用详情的行范围。只组装主记录和多值属性，回填不读取关联子表。
     * 范围内无匹配或无读取范围时返回 null，避免无权回填导致表单按钮回执事务回滚。
     */
    @Transactional(readOnly = true)
    public EntityDataDTO findVisibleMainById(String entityCode, String id) {
        Map<String, Object> row;
        try {
            row = findAccessibleRecord(entityCode, id, null, true);
        } catch (ForbiddenException unavailable) {
            return null;
        }
        if (row == null) return null;
        EntityDataDTO dto = toRuntimeDto(row, entityCode);
        enrichMultiValues(entityCode, List.of(dto));
        return dto;
    }

    /**
     * 为仅依赖主记录系统字段的按钮规则读取摘要，沿用详情相同的数据范围 SQL。
     * 不展开多值字段或关系子树；含业务字段/扩展规则的调用方必须使用完整聚合读取。
     * 返回值只供服务端能力判断，不能替代详情展示或提交授权。
     */
    @Transactional(readOnly = true)
    public EntityDataDTO findAccessibleActionSummaryById(String entityCode, String id, String listKey) {
        return toRuntimeDto(findAccessibleRecord(entityCode, id, listKey), entityCode);
    }

    /**
     * 仅校验记录仍在当前数据范围内，不展开字段多值和关系子树。
     * 用于档案摘要等只需要访问校验的读取，不能替代展示字段和按钮规则的完整解析。
     */
    @Transactional(readOnly = true)
    public void requireAccessibleById(String entityCode, String id, String listKey) {
        findAccessibleRecord(entityCode, id, listKey);
    }

    /** 授权查询共用同一行过滤条件，避免轻量路径与实体详情的数据范围发生偏差。 */
    private Map<String, Object> findAccessibleRecord(String entityCode, String id, String listKey) {
        return findAccessibleRecord(entityCode, id, listKey, false);
    }

    private Map<String, Object> findAccessibleRecord(String entityCode, String id, String listKey, boolean allowMissing) {
        String tableName =
                dynamicTableService.getTableName(entityCode);
        DataPermissionResult permission =
                getDataPermission(entityCode, listKey);
        if (!permission.isHasPermission()) {
            throw new ForbiddenException(
                    "数据不存在或无权访问");
        }
        Map<String, Object> data =
                permission.isNeedFilter()
                        ? dynamicMapper.selectByIdWithPermission(
                                tableName,
                                id,
                                permission.getSqlCondition(),
                            permission.getSqlParameters())
                        : dynamicMapper.selectById(
                                tableName,
                                id);
        if (data == null && !allowMissing) {
            throw new ForbiddenException(
                    "数据不存在或不在当前数据权限范围内");
        }
        return data;
    }

    /**
     * 历史版本访问校验专用：逻辑删除记录仍按原行级权限判断。
     * 禁止写入、固化或普通详情接口复用此方法。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityDataDTO findAccessibleIncludingDeletedById(
            String entityCode,
            String id,
            String listKey) {
        String tableName = dynamicTableService.getTableName(entityCode);
        DataPermissionResult permission = getDataPermission(entityCode, listKey);
        if (!permission.isHasPermission()) {
            throw new ForbiddenException("数据不存在或无权访问");
        }
        Map<String, Object> data = permission.isNeedFilter()
                ? dynamicMapper.selectByIdIncludingDeletedWithPermission(
                        tableName,
                        id,
                        permission.getSqlCondition(),
                        permission.getSqlParameters())
                : dynamicMapper.selectByIdIncludingDeleted(tableName, id);
        if (data == null) {
            throw new ForbiddenException("数据不存在或不在当前数据权限范围内");
        }
        return assembleAggregate(data, entityCode);
    }

    /** 按主键读取含逻辑删除的当前记录，供调用方已授权的历史恢复预演使用。 */
    @Transactional(readOnly = true)
    public EntityDataDTO findIncludingDeletedForPort(String entityCode, String recordId) {
        var row = dynamicMapper.selectByIdIncludingDeleted(dynamicTableService.getTableName(entityCode), recordId);
        if (row == null) {
            throw new com.workflow.port.entity.error.mutation.EntityMutationTargetNotFoundException(entityCode, recordId);
        }
        return assembleAggregate(row, entityCode);
    }

    /**
     * 按流程实例ID查询实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param processInstanceId 流程实例 ID，用于定位流程及其关联任务或业务记录
     * @return 符合条件的实体数据结果，供调用方继续处理
     */
    @Transactional(readOnly = true)
    public EntityDataDTO findByProcessInstanceId(
            String entityCode,
            String processInstanceId) {
        Map<String, Object> data =
                dynamicMapper.selectByProcessInstanceId(
                        dynamicTableService.getTableName(entityCode),
                        processInstanceId);
        if (data == null) {
            throw new RuntimeException(
                    "数据不存在: " + processInstanceId);
        }
        return assembleAggregate(data, entityCode);
    }

    /**
     * 按流程实例ID查询当前用户可访问的实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param processInstanceId 流程实例 ID，用于定位流程及其关联任务或业务记录
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @return 符合条件的实体数据结果，供调用方继续处理
     * @throws ForbiddenException 当前用户缺少所需访问权限时抛出
     */
    @Transactional(readOnly = true)
    public EntityDataDTO findAccessibleByProcessInstanceId(
            String entityCode,
            String processInstanceId,
            String listKey) {
        Map<String, Object> data =
                dynamicMapper.selectByProcessInstanceId(
                        dynamicTableService.getTableName(entityCode),
                        processInstanceId);
        if (data == null || data.get("id") == null) {
            throw new ForbiddenException(
                    "数据不存在或无权访问");
        }
        return findAccessibleById(
                entityCode,
                String.valueOf(data.get("id")),
                listKey);
    }

    /**
     * 按条件查询实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @return 实体数据集合，供调用方遍历或展示
     */
    @Transactional(readOnly = true)
    public List<EntityDataDTO> findByCondition(
            String entityCode,
            Map<String, Object> condition) {
        return findByCondition(entityCode, null, condition);
    }

    /**
     * 按条件查询实体数据；结果供后续展示或处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @param condition 筛选条件，后续与权限约束合并为查询条件
     * @return 实体数据集合，供调用方遍历或展示
     */
    @Transactional(readOnly = true)
    public List<EntityDataDTO> findByCondition(
            String entityCode,
            String listKey,
            Map<String, Object> condition) {
        return findByCondition(entityCode, condition, getDataPermission(entityCode, listKey));
    }

    /** 使用发布字段匹配记录，调用方以条件限定已授权的记录。 */
    @Transactional(readOnly = true)
    public List<EntityDataDTO> findByConditionForPort(String entityCode, Map<String, Object> condition) {
        return findByCondition(entityCode, condition, DataPermissionResult.allowAll());
    }

    private List<EntityDataDTO> findByCondition(String entityCode, Map<String, Object> condition,
            DataPermissionResult permission) {
        String tableName = dynamicTableService.getTableName(entityCode);
        EntityMultiValueRuntimeService.PreparedConditions prepared =
                multiValueRuntimeService.prepareConditions(
                        requireDefinition(entityCode),
                        condition);
        permission.intersect(prepared.sqlCondition());
        List<EntityField> runtimeFields = getRuntimeFields(entityCode);
        Map<String, Object> preparedCondition = EntityQueryConditions.fromPublishedFields(prepared.condition(), runtimeFields);

        List<Map<String, Object>> dataList;
        if (!permission.isHasPermission()) {
            dataList = new ArrayList<>();
        } else if (!permission.isNeedFilter()) {
            dataList = dynamicMapper.selectByCondition(
                    tableName,
                    preparedCondition);
        } else {
            dataList =
                    dynamicMapper.selectByConditionWithPermission(
                            tableName,
                            preparedCondition,
                            permission.getSqlCondition(),
                            permission.getSqlParameters());
        }

        List<EntityDataDTO> records = dataList.stream()
                .map(data -> recordMapper.toDto(
                        data,
                        entityCode,
                        runtimeFields))
                .toList();
        enrichMultiValues(entityCode, records);
        return records;
    }

    /**
     * 统计实体数据动态；结果供后续判断或展示使用。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @return 符合条件的实体数据动态数量
     */
    @Transactional(readOnly = true)
    public long count(String entityCode) {
        return count(entityCode, null);
    }

    /** 计数复用发布字段和多值条件的同一解析路径，避免分页与统计的数据范围发生偏差。 */
    @Transactional(readOnly = true)
    public long countMatching(String entityCode, Map<String, Object> condition) {
        return countMatching(entityCode, condition, getDataPermission(entityCode, null));
    }

    /** 统计调用方指定范围内的未删除记录。 */
    @Transactional(readOnly = true)
    public long countMatchingForPort(String entityCode, Map<String, Object> condition) {
        return countMatching(entityCode, condition, DataPermissionResult.allowAll());
    }

    private long countMatching(String entityCode, Map<String, Object> condition, DataPermissionResult permission) {
        var prepared = multiValueRuntimeService.prepareConditions(requireDefinition(entityCode), condition);
        permission.intersect(prepared.sqlCondition());
        if (!permission.isHasPermission()) return 0;
        String tableName = dynamicTableService.getTableName(entityCode);
        var filters = EntityQueryConditions.fromPublishedFields(prepared.condition(), getRuntimeFields(entityCode));
        return permission.isNeedFilter()
                ? dynamicMapper.countByConditionWithPermission(tableName, filters,
                        permission.getSqlCondition(), permission.getSqlParameters())
                : dynamicMapper.countByCondition(tableName, filters);
    }

    /** 使用发布结构确认汇总列真实存在，数据库只聚合当前身份可见的未删除记录。 */
    @Transactional(readOnly = true)
    public java.math.BigDecimal sumMatching(String entityCode, String fieldCode, Map<String, Object> condition) {
        return sumMatching(entityCode, fieldCode, condition, getDataPermission(entityCode, null));
    }

    /** 汇总调用方指定范围内的主表数值字段，字段必须已发布。 */
    @Transactional(readOnly = true)
    public java.math.BigDecimal sumMatchingForPort(String entityCode, String fieldCode, Map<String, Object> condition) {
        return sumMatching(entityCode, fieldCode, condition, DataPermissionResult.allowAll());
    }

    private java.math.BigDecimal sumMatching(String entityCode, String fieldCode, Map<String, Object> condition,
            DataPermissionResult permission) {
        var fields = getRuntimeFields(entityCode);
        var field = fields.stream()
                .filter(item -> item.getFieldCode().equals(fieldCode))
                .filter(EntityTableDefinitionFactory::isPhysicalDynamicField)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("汇总字段必须是已发布的主表字段"));
        var column = EntityTableDefinitionFactory.fieldColumn(field);
        switch (column.type().kind()) {
            case INTEGER, LONG, DECIMAL -> { }
            default -> throw new IllegalArgumentException("汇总字段必须是数值类型");
        }
        var prepared = multiValueRuntimeService.prepareConditions(requireDefinition(entityCode), condition);
        permission.intersect(prepared.sqlCondition());
        if (!permission.isHasPermission()) return java.math.BigDecimal.ZERO;
        return dynamicMapper.sumByCondition(dynamicTableService.getTableName(entityCode), column.name(),
                EntityQueryConditions.fromPublishedFields(prepared.condition(), fields),
                permission.getSqlCondition(), permission.getSqlParameters());
    }

    /**
     * 统计实体数据动态；结果供后续判断或展示使用。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @return 符合条件的实体数据动态数量
     */
    @Transactional(readOnly = true)
    public long count(
            String entityCode,
            String listKey) {
        String tableName =
                dynamicTableService.getTableName(entityCode);
        DataPermissionResult permission =
                getDataPermission(entityCode, listKey);
        if (!permission.isHasPermission()) {
            return 0;
        }
        if (!permission.isNeedFilter()) {
            return dynamicMapper.count(tableName);
        }
        return dynamicMapper.countWithPermission(
                tableName,
                permission.getSqlCondition(),
                            permission.getSqlParameters());
    }

    /**
     * 校验并获取定义；不满足约束时阻止后续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @return 校验并获取后的定义结果，供调用方继续处理
     */
    private EntityDefinition requireDefinition(
            String entityCode) {
        return definitionMapper.findByEntityCode(entityCode)
                .orElseThrow(() -> new RuntimeException(
                        "实体不存在: " + entityCode));
    }

    /**
     * 组装聚合对象；结果供后续流程传递或持久化。
     *
     * @param data 数据，后续用于组装聚合对象并传递处理结果
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @return 组装后的聚合对象结果，供调用方继续处理
     */
    private EntityDataDTO assembleAggregate(
            Map<String, Object> data,
            String entityCode) {
        EntityDataDTO dto = toRuntimeDto(data, entityCode);
        enrichMultiValues(entityCode, List.of(dto));
        relationRuntimeService.loadRelationData(dto);
        return dto;
    }

    /**
     * 补充多实例值集合；结果供调用方的后续步骤使用。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param records 记录集合，作为 {@code multiValueRuntimeService.enrich} 的输入影响后续处理
     */
    private void enrichMultiValues(
            String entityCode,
            Collection<EntityDataDTO> records) {
        EntityDefinition definition =
                definitionMapper.findByEntityCode(entityCode)
                        .orElse(null);
        if (definition == null
                || definition.getStorageMode()
                == EntityDefinition.StorageMode.SYSTEM) {
            return;
        }
        multiValueRuntimeService.enrich(
                definition,
                records);
    }

    /**
     * 读取当前系统用户；查询结果供调用方展示或继续处理。
     *
     * @return 符合条件的系统用户结果，供调用方继续处理
     */
    private SysUser getCurrentSysUser() {
        String userId = UserContext.getUserId();
        if (userId == null) {
            return null;
        }
        return sysUserService.getById(userId);
    }

    /**
     * 读取数据权限；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param listKey 列表配置键，后续用于确定数据权限与展示字段范围
     * @return 符合条件的数据权限结果，供调用方继续处理
     */
    private DataPermissionResult getDataPermission(
            String entityCode,
            String listKey) {
        SysUser user = getCurrentSysUser();
        if (user == null) {
            // 无身份不能借创建人为空的历史记录获得权限；空串在不同数据库中也不具有相同语义。
            return DataPermissionResult.denyAll();
        }
        return dataPermissionEngine.calculatePermission(
                entityCode,
                listKey,
                user);
    }

    /**
     * 转换为运行时DTO；输出作为后续校验或处理的输入。
     *
     * @param data 数据，后续用于转换为运行时DTO并传递处理结果
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @return 转换为后的运行时DTO结果，供调用方继续处理
     */
    private EntityDataDTO toRuntimeDto(
            Map<String, Object> data,
            String entityCode) {
        return recordMapper.toDto(
                data,
                entityCode,
                getRuntimeFields(entityCode));
    }

    /**
     * 读取运行时字段；查询结果供调用方展示或继续处理。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @return 实体字段集合，供调用方遍历或展示
     */
    private List<EntityField> getRuntimeFields(
            String entityCode) {
        try {
            EntityPublishedSnapshot snapshot =
                    snapshotService.getLatestByEntityCode(
                            entityCode);
            return snapshot.getFields() == null
                    ? List.of()
                    : snapshot.getFields();
        } catch (RuntimeException exception) {
            log.debug(
                    "读取实体发布字段失败，使用兼容字段映射: entityCode={}, reason={}",
                    LogValue.safe(entityCode),
                    LogValue.safe(exception.getMessage()));
            return List.of();
        }
    }

    /**
     * 封装分页行的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param total 总数，保存在对象中供后续校验、查询或展示
     * @param rows 行，保存在对象中供后续校验、查询或展示
     */
    private record PageRows(
            long total,
            List<Map<String, Object>> rows) {
    }
}
