package com.workflow.entity.list.application;

import com.workflow.core.result.PageResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EntityListPageResultNormalizerTest {

    private final EntityListPageResultNormalizer normalizer =
            new EntityListPageResultNormalizer();

    @Test
    void normalizesAliasFieldsToPlatformPageContract() {
        PageResult<?> result = normalizer.normalize(
                Map.of(
                        "rows", List.of(Map.of("id", "1")),
                        "total", 12,
                        "current", 2,
                        "size", 5),
                1,
                20);

        assertEquals(1, result.getRecords().size());
        assertEquals(12, result.getTotal());
        assertEquals(2, result.getPageNum());
        assertEquals(5, result.getPageSize());
    }

    @Test
    void slicesLegacyArrayResultsUsingRequestedPage() {
        PageResult<?> result = normalizer.normalize(
                List.of("a", "b", "c"),
                2,
                2);
        assertEquals(List.of("c"), result.getRecords());
        assertEquals(3, result.getTotal());
        assertEquals(2, result.getPageNum());
        assertEquals(2, result.getPageSize());
    }

    @Test
    void rejectsObjectWithoutListData() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> normalizer.normalize(
                        Map.of("total", 1),
                        1,
                        20));

        assertEquals(
                "列表查询结果缺少 records、list 或 rows 数组",
                exception.getMessage());
    }

    @Test
    void oversizedLegacyArrayStillPaginatesWithSourceOverload() {
        List<String> rows = java.util.stream.IntStream.range(0, 1001)
                .mapToObj(index -> "row-" + index)
                .toList();
        // 请求 500 会被规范化到上限 200：第 2 页取第 201～400 条。
        PageResult<?> result = normalizer.normalize(rows, 2, 500, "purchase:default");

        assertEquals(200, result.getRecords().size());
        assertEquals(1001, result.getTotal());
        assertEquals(2, result.getPageNum());
        assertEquals(200, result.getPageSize());
    }
}
