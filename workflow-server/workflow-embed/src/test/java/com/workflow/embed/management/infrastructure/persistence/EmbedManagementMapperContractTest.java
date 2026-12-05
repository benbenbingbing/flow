package com.workflow.embed.management.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.workflow.integration.database.api.DatabaseVendor;
import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

/** 不连接数据库，仅验证注解 Mapper 的动态 SQL 能被 MyBatis 完整解析。 */
class EmbedManagementMapperContractTest {

    @Test
    void allAnnotatedStatementsCanBeRegistered() {
        Configuration configuration = new Configuration();
        configuration.setDatabaseId("MYSQL");

        configuration.addMapper(EmbedManagementMapper.class);

        String namespace = EmbedManagementMapper.class.getName() + ".";
        assertTrue(configuration.hasStatement(namespace + "findListTargetPage"));
        assertTrue(configuration.hasStatement(namespace + "findReleaseByConfigHashPage"));
        configuration.addMapper(EmbedAccessMapper.class);
        String access = EmbedAccessMapper.class.getName() + ".";
        for (String query : List.of("publishedEntities", "publishedLists", "publishedForms", "findPerson", "insertGrant")) {
            assertTrue(configuration.hasStatement(access + query), query);
        }
    }

    @Test
    void directFormLookupUsesThePublishedJoinAndBindsTheFormIdForEachDialect() {
        for (DatabaseVendor vendor : DatabaseVendor.values()) {
            Configuration configuration = new Configuration();
            configuration.setDatabaseId(vendor.name());
            configuration.addMapper(EmbedManagementMapper.class);
            var parameters = Map.of("entityCode", "orders", "formId", "test-form");
            var namespace = EmbedManagementMapper.class.getName() + ".";
            var direct = configuration.getMappedStatement(namespace + "findPublishedFormEntityCode")
                    .getBoundSql(parameters);
            var regular = configuration.getMappedStatement(namespace + "findFormTargetPage")
                    .getBoundSql(parameters);
            String directSql = direct.getSql().replaceAll("\\s+", " ").trim();
            String regularSql = regular.getSql().replaceAll("\\s+", " ").trim();
            String publicationJoin = directSql.substring(directSql.indexOf("FROM "), directSql.indexOf(" WHERE "));

            assertTrue(regularSql.contains(publicationJoin), vendor.name());
            assertTrue(directSql.contains("WHERE f.id = ? AND f.deleted = 0"), vendor.name());
            assertEquals(List.of("formId"), direct.getParameterMappings().stream()
                    .map(mapping -> mapping.getProperty()).toList(), vendor.name());
        }
    }

    @Test
    void publishedResourceJoinsUseDialectTextConversionWithoutHardcodedCollations() {
        for (String methodName : new String[]{
                "findListTarget",
                "findFormTarget"}) {
            var method = Arrays.stream(EmbedManagementMapper.class.getDeclaredMethods())
                    .filter(candidate -> candidate.getName().equals(methodName + "Page")
                            || candidate.getName().equals(methodName))
                    .filter(candidate -> candidate.isAnnotationPresent(Select.class))
                    .findFirst()
                    .orElseThrow();
            String sql = String.join("\n", method.getAnnotation(Select.class).value());

            // 运行库的比较规则由结构和连接统一配置，查询不能硬编码 MySQL 排序规则。
            assertFalse(sql.contains("COLLATE"));
            assertFalse(sql.contains("CHARACTER SET"));
            assertTrue(sql.contains("DatabaseQuerySql@integerIdentifierText(_databaseId, 'e.id')"));
        }
    }

    @Test
    void annotatedSqlNeverContainsXmlComparisonEntities() {
        java.util.stream.Stream.of(EmbedManagementMapper.class, EmbedAccessMapper.class)
                .flatMap(mapper -> Arrays.stream(mapper.getDeclaredMethods()))
                .forEach(method -> Arrays.stream(method.getDeclaredAnnotations())
                        .map(EmbedManagementMapperContractTest::sqlFragments)
                        .flatMap(Arrays::stream)
                        .forEach(sql -> {
                            // 只有显式 <script> 注解会经过 XMLLanguageDriver；普通注解中的
                            // &lt;/&gt; 会原样进入 JDBC，并在真实 MySQL 查询时触发语法错误。
                            if (sql.stripLeading().startsWith("<script>")) {
                                return;
                            }
                            assertFalse(sql.contains("&lt;"), method.getName() + " 不能包含 &lt; 实体");
                            assertFalse(sql.contains("&gt;"), method.getName() + " 不能包含 &gt; 实体");
                        }));
    }

    private static String[] sqlFragments(Annotation annotation) {
        if (annotation instanceof Select select) {
            return select.value();
        }
        if (annotation instanceof Insert insert) {
            return insert.value();
        }
        if (annotation instanceof Update update) {
            return update.value();
        }
        if (annotation instanceof Delete delete) {
            return delete.value();
        }
        return new String[0];
    }
}
