package com.workflow.entity.list.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.entity.list.infrastructure.persistence.record.EntityListField;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EntityListPresentationSupportTest {

    private final JsonDocumentCodec codec = new JsonDocumentCodec(new ObjectMapper());

    @Test
    void resolvesTrimmedColumnTooltip() {
        EntityListField field = field("{\"headerTooltip\":\"  列表专用说明  \"}");

        assertEquals("列表专用说明",
                EntityListPresentationSupport.resolveHeaderTooltip(field, codec));
    }

    @Test
    void blankOrMissingColumnTooltipResolvesToNull() {
        assertNull(EntityListPresentationSupport.resolveHeaderTooltip(
                field("{\"headerTooltip\":\"   \"}"), codec));
        assertNull(EntityListPresentationSupport.resolveHeaderTooltip(field(null), codec));
        assertNull(EntityListPresentationSupport.resolveHeaderTooltip(
                field("{\"sortable\":true}"), codec));
        assertNull(EntityListPresentationSupport.resolveHeaderTooltip(null, codec));
    }

    private static EntityListField field(String columnConfig) {
        EntityListField field = new EntityListField();
        field.setFieldCode("amount");
        field.setColumnConfig(columnConfig);
        return field;
    }
}
