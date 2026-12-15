package com.workflow.process.definition.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证流程选择器分页 SQL 把状态、绑定关系、关键字过滤与排序都放在数据库执行。
 * 重点确认注解动态 SQL 可被 MyBatis 正常解析，且不会退化为先全量查询再内存处理。
 */
class ProcessDefinitionMapperSqlContractTest {
    private final MybatisConfiguration configuration = configuration();

    @Test
    void publishedPageFiltersStatusExcludeAndKeywordInDatabase() {
        Map<String, Object> arguments = new HashMap<>();
        arguments.put("excludeProcessId", "p-current");
        arguments.put("keywordPattern", "%leave%");

        String sql = sql("findPublishedPage", arguments);

        assertTrue(sql.contains("p.deleted = 0 and p.status = 'published'"));
        assertTrue(sql.contains("p.id != ?"));
        assertTrue(sql.contains("lower(p.process_name) like ? escape '!'"));
        assertTrue(sql.contains("lower(p.process_key) like ? escape '!'"));
        assertTrue(sql.endsWith("order by p.update_time desc, p.id desc"));
    }

    @Test
    void publishedPageOmitsOptionalConditionsWhenParametersAreEmpty() {
        Map<String, Object> arguments = new HashMap<>();
        arguments.put("excludeProcessId", null);
        arguments.put("keywordPattern", null);

        String sql = sql("findPublishedPage", arguments);

        assertTrue(sql.contains("p.deleted = 0 and p.status = 'published'"));
        assertFalse(sql.contains("p.id !="));
        assertFalse(sql.contains("like ?"));
        assertTrue(sql.endsWith("order by p.update_time desc, p.id desc"));
    }

    @Test
    void bindablePageIncludesCurrentProcessAndSortsItFirst() {
        Map<String, Object> arguments = new HashMap<>();
        arguments.put("currentProcessId", "p-current");
        arguments.put("keywordPattern", null);

        String sql = sql("findBindablePage", arguments);

        assertTrue(sql.contains("or p.id = ?"));
        assertTrue(sql.contains("case when p.id = ? then 0 else 1 end"));
        assertTrue(sql.contains("p.update_time desc, p.id desc"));
    }

    @Test
    void bindablePageWithoutCurrentProcessOnlyReturnsUnboundRows() {
        Map<String, Object> arguments = new HashMap<>();
        arguments.put("currentProcessId", null);
        arguments.put("keywordPattern", null);

        String sql = sql("findBindablePage", arguments);

        assertTrue(sql.contains("not exists (select 1 from entity_definition e where e.active_process_definition_key = p.id)"));
        assertFalse(sql.contains("or p.id ="));
        assertFalse(sql.contains("case when"));
        assertTrue(sql.endsWith("order by p.update_time desc, p.id desc"));
    }

    private String sql(String method, Map<String, Object> arguments) {
        return configuration.getMappedStatement(ProcessDefinitionConfigMapper.class.getName() + "." + method)
                .getBoundSql(arguments).getSql().toLowerCase().replaceAll("\\s+", " ").trim();
    }

    private static MybatisConfiguration configuration() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.addMapper(ProcessDefinitionConfigMapper.class);
        return configuration;
    }
}
