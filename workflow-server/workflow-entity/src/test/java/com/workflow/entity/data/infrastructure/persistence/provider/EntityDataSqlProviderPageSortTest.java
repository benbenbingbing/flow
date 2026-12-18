package com.workflow.entity.data.infrastructure.persistence.provider;

import com.workflow.entity.data.application.model.SortSpec;
import org.apache.ibatis.builder.annotation.ProviderContext;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntityDataSqlProviderPageSortTest {
    private final EntityDataSqlProvider provider = new EntityDataSqlProvider();
    private final ProviderContext context = mysqlContext();

    @Test
    void allPageBranchesSortOnThePhysicalDecimalColumnBeforePagination() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("tableName", "d_expense");
        params.put("condition", Map.of("name", "QA"));
        params.put("permissionSql", "create_by = #{permissionParameters.userId}");
        params.put("sortColumn", "amount");
        params.put("sortDirection", "DESC");

        for (String sql : new String[] {
                provider.selectPage(params, context),
                provider.selectPageWithPermission(params, context),
                provider.selectPageByCondition(params, context),
                provider.selectPageByConditionWithPermission(params, context)}) {
            // 直接排序 DECIMAL 物理列，不能 CAST 为文本或只对当前页的 DTO 排序。
            assertTrue(sql.endsWith("ORDER BY `amount` DESC, id DESC"), sql);
        }
    }

    @Test
    void noConfigurationKeepsStableCreationOrderAndUnsafeValuesFailClosed() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("tableName", "d_expense");
        assertTrue(provider.selectPage(params, context)
                .endsWith("ORDER BY create_time DESC, id DESC"));

        params.put("sortColumn", "amount; DROP TABLE d_expense");
        params.put("sortDirection", "DESC");
        assertThrows(IllegalArgumentException.class,
                () -> provider.selectPage(params, context));

        params.put("sortColumn", "amount");
        params.put("sortDirection", "DESC; DROP TABLE d_expense");
        assertThrows(IllegalArgumentException.class,
                () -> provider.selectPage(params, context));
    }

    @Test
    void multiColumnSortsKeepConfiguredPriorityAndAppendStableId() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("tableName", "d_expense");
        params.put("sorts", List.of(
                new SortSpec("priority", "desc"),
                new SortSpec("created_at", "asc")));

        for (String sql : new String[] {
                provider.selectPage(params, context),
                provider.selectPageWithPermission(params, context),
                provider.selectPageByCondition(params, context),
                provider.selectPageByConditionWithPermission(params, context)}) {
            assertTrue(sql.endsWith("ORDER BY `priority` DESC, `created_at` ASC, id DESC"), sql);
        }

        params.put("sorts", List.of(
                new SortSpec("id", "DESC"),
                new SortSpec("amount", "ASC")));
        assertTrue(provider.selectPage(params, context)
                .endsWith("ORDER BY `id` DESC, `amount` ASC"), "已显式包含主键时不再追加 id DESC");
    }

    @Test
    void multiColumnSortsRejectUnsafeColumnsDirectionsAndItemTypes() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("tableName", "d_expense");
        params.put("sorts", List.of(new SortSpec("amount; DROP TABLE d_expense", "DESC")));
        assertThrows(IllegalArgumentException.class, () -> provider.selectPage(params, context));

        params.put("sorts", List.of(new SortSpec("amount", "DESC; DROP TABLE d_expense")));
        assertThrows(IllegalArgumentException.class, () -> provider.selectPage(params, context));

        params.put("sorts", List.of("amount DESC"));
        assertThrows(IllegalArgumentException.class, () -> provider.selectPage(params, context));
    }

    /** MyBatis ParamMap 读取未声明键会抛 BindingException，分页/选择器参数不含旧排序键时必须回退默认排序。 */
    @Test
    void missingOptionalSortParametersFallBackToDefaultOrder() {
        org.apache.ibatis.binding.MapperMethod.ParamMap<Object> pageParams =
                new org.apache.ibatis.binding.MapperMethod.ParamMap<>();
        pageParams.put("page", null);
        pageParams.put("tableName", "d_expense");
        pageParams.put("sorts", List.of());
        assertTrue(provider.selectPage(pageParams, context)
                .endsWith("ORDER BY create_time DESC, id DESC"));

        org.apache.ibatis.binding.MapperMethod.ParamMap<Object> selectorParams =
                new org.apache.ibatis.binding.MapperMethod.ParamMap<>();
        selectorParams.put("page", null);
        selectorParams.put("tableName", "d_project");
        selectorParams.put("keywordPattern", null);
        selectorParams.put("permissionSql", null);
        selectorParams.put("permissionParameters", Map.of());
        assertTrue(provider.selectSelectorRows(selectorParams, context)
                .endsWith("ORDER BY create_time DESC, id DESC"));
        assertTrue(provider.countSelectorRows(selectorParams, context).startsWith("SELECT COUNT(*)"));
    }

    @Test
    void selectorKeywordFilterAndPermissionRunInDatabaseQuery() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("tableName", "d_project");
        params.put("permissionSql", "owner_id = #{permissionParameters.userId}");
        params.put("keywordPattern", "%a!_b%");

        String count = provider.countSelectorRows(params, context);
        String page = provider.selectSelectorRows(params, context);

        assertTrue(count.startsWith(
                "SELECT COUNT(*) FROM `d_project` WHERE deleted = 0 AND (owner_id = #{permissionParameters.userId})"));
        assertTrue(count.contains("AND (CAST(LOWER(name) AS BINARY) LIKE #{keywordPattern} ESCAPE '!'"
                + " OR CAST(LOWER(code) AS BINARY) LIKE #{keywordPattern} ESCAPE '!')"), count);
        assertTrue(page.endsWith("ORDER BY create_time DESC, id DESC"), page);
    }

    private static ProviderContext mysqlContext() {
        try {
            var constructor = ProviderContext.class.getDeclaredConstructor(
                    Class.class, java.lang.reflect.Method.class, String.class);
            constructor.setAccessible(true);
            return constructor.newInstance(Object.class,
                    Object.class.getMethod("toString"), "MYSQL");
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
