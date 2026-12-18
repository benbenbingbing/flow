package com.workflow.entity.list.application;

import com.workflow.entity.data.application.model.SortSpec;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntityListDefaultSortsTest {

    @Test
    void readsOrderedSortsAndNormalizesFieldAndDirection() {
        Map<String, Object> viewConfig = Map.of("table", Map.of("defaultSorts", List.of(
                Map.of("field", "  priority  ", "direction", " desc "),
                Map.of("field", "createdAt", "direction", "asc")
        )));

        assertEquals(
                List.of(new SortSpec("priority", "DESC"), new SortSpec("createdAt", "ASC")),
                EntityListDefaultSorts.read(viewConfig));
    }

    @Test
    void missingConfigurationMeansPlatformDefault() {
        assertTrue(EntityListDefaultSorts.read(null).isEmpty());
        assertTrue(EntityListDefaultSorts.read(Map.of()).isEmpty());
        assertTrue(EntityListDefaultSorts.read(Map.of("table", Map.of())).isEmpty());
        assertTrue(EntityListDefaultSorts.read(Map.of("table", Map.of("defaultSorts", List.of()))).isEmpty());
    }

    @Test
    void rejectsMalformedShapeLimitsAndDuplicateFields() {
        assertMessage("默认排序格式不正确",
                Map.of("table", Map.of("defaultSorts", "priority DESC")));
        assertMessage("默认排序最多配置 3 项",
                Map.of("table", Map.of("defaultSorts", List.of(
                        sort("a", "ASC"), sort("b", "ASC"), sort("c", "ASC"), sort("d", "ASC")))));
        assertMessage("默认排序项格式不正确",
                Map.of("table", Map.of("defaultSorts", List.of("priority DESC"))));
        assertMessage("默认排序字段不能为空",
                Map.of("table", Map.of("defaultSorts", List.of(Map.of("direction", "DESC")))));
        assertMessage("默认排序字段不能为空",
                Map.of("table", Map.of("defaultSorts", List.of(sort("   ", "DESC")))));
        assertMessage("默认排序字段不能重复: Priority",
                Map.of("table", Map.of("defaultSorts", List.of(sort("priority", "ASC"), sort("Priority", "DESC")))));
        assertMessage("默认排序方向仅支持 ASC 或 DESC",
                Map.of("table", Map.of("defaultSorts", List.of(sort("priority", "DESC; DROP TABLE x")))));
        assertMessage("默认排序方向仅支持 ASC 或 DESC",
                Map.of("table", Map.of("defaultSorts", List.of(Map.of("field", "priority")))));
    }

    private static Map<String, Object> sort(String field, String direction) {
        Map<String, Object> sort = new LinkedHashMap<>();
        sort.put("field", field);
        sort.put("direction", direction);
        return sort;
    }

    private static void assertMessage(String expected, Map<String, Object> viewConfig) {
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> EntityListDefaultSorts.read(viewConfig));
        assertEquals(expected, error.getMessage());
    }
}
