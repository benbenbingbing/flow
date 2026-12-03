package com.workflow.entity.form.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormField;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EntityFormFieldProjectionTest {
    private final JsonDocumentCodec codec = new JsonDocumentCodec(new ObjectMapper());
    private final EntityFormFieldProjection projection = new EntityFormFieldProjection(codec);

    /** 自定义校验随复制/发布节点投影保留，显式清空优先于历史字段快照。 */
    @Test
    void customValidatorsRoundTripAndExplicitClearOverridesSnapshot() {
        EntityFormField previous = field();
        previous.setValidationRules("""
                {"customValidators":{"version":1,"rules":[{"name":"amount","version":1,"params":{"maxAmount":1000},"triggers":["BLUR"]}]}}
                """);
        var copiedNodes = projection.materialize("copy-form", List.of(previous), List.of());
        var copy = projection.derive("copy-form", copiedNodes).get(0);
        assertEquals(codec.readObject(previous.getValidationRules(), "原规则"), codec.readObject(copy.getValidationRules(), "复制规则"));
        EntityFormNode clear = node();
        clear.setRulesDocument("{\"validation\":{\"customValidators\":{\"version\":1,\"rules\":[]}}}");
        var restored = projection.derive("form-1", projection.materialize("form-1", List.of(previous), List.of(clear))).get(0);
        var config = (java.util.Map<?, ?>) codec.readObject(restored.getValidationRules(), "清空规则").get("customValidators");
        assertEquals(List.of(), config.get("rules"));
    }

    @Test
    void newFormProjectsPropertiesAndValidationFromNodes() {
        EntityFormNode node = node();
        node.setPropsDocument("""
                {"fieldId":"amount-id","fieldCode":"amount","label":"金额",
                 "fieldType":"DECIMAL","componentType":"number","required":true,"gridSpan":12,
                 "componentProps":{"precision":2}}
                """);
        node.setRulesDocument("{\"validation\":[{\"min\":1}],\"extension\":{\"edit\":true}}");
        node.setDataSourceBindingsDocument("{\"FIELD_OPTIONS\":{\"serviceId\":\"source-1\"}}");

        EntityFormField field = projection.derive("form-1", List.of(node)).get(0);

        assertEquals("node-1", field.getId());
        assertEquals("amount-id", field.getFieldId());
        assertEquals("金额", field.getFieldLabel());
        assertEquals(1, field.getIsRequired());
        assertEquals(12, field.getGridSpan());
        assertEquals(2, codec.readObject(field.getComponentProps(), "组件").get("precision"));
        assertEquals(1, codec.readArray(field.getValidationRules(), "校验").size());
        assertTrue(field.getDataSourceBindings().containsKey("FIELD_OPTIONS"));
        assertTrue(projection.derive("new-form", List.of()).isEmpty());
    }

    @Test
    void explicitNodeClearsAndFalseValuesWinOverSnapshotFields() {
        EntityFormField previous = field();
        previous.setIsRequired(1);
        previous.setPlaceholder("旧提示");
        previous.setValidationRules("[{\"min\":1}]");
        EntityFormNode node = node();
        node.setPropsDocument("{\"fieldCode\":\"amount\",\"required\":false,\"placeholder\":null}");
        node.setRulesDocument("{\"validation\":null}");

        List<EntityFormNode> restored = projection.materialize("form-1", List.of(previous), List.of(node));
        EntityFormField actual = projection.derive("form-1", restored).get(0);

        assertEquals(0, actual.getIsRequired());
        assertNull(actual.getPlaceholder());
        assertNull(actual.getValidationRules());
        assertEquals("旧提示", previous.getPlaceholder());
        assertFalse(node.getPropsDocument().contains("fieldName"));
    }

    @Test
    void importingFieldOnlySubFormProducesStableNodeAndKeepsRules() {
        EntityFormField field = field();
        field.setId("published-node-id");
        field.setFieldType("SUB_FORM");
        field.setComponentType("sub_form");
        field.setComponentProps("{\"childEntityId\":\"child\",\"refFieldCode\":\"parentId\"}");
        field.setExtensionConfig("{\"modePermissions\":{\"create\":true}}");

        List<EntityFormNode> nodes = projection.materialize("form-1", List.of(field), List.of());
        EntityFormField result = projection.derive("form-1", nodes).get(0);

        assertEquals("published-node-id", nodes.get(0).getId());
        assertEquals("SUB_FORM", nodes.get(0).getNodeType());
        assertEquals("SUB_FORM", result.getFieldType());
        assertEquals("child", codec.readObject(result.getComponentProps(), "组件").get("childEntityId"));
        assertTrue(codec.readObject(result.getExtensionConfig(), "扩展").containsKey("modePermissions"));
    }

    @Test
    void removedFieldIsNotReintroducedIntoAnExistingNodeTree() {
        EntityFormNode node = node();
        node.setNodeKey("another");
        node.setPropsDocument("{\"fieldCode\":\"another\"}");
        EntityFormField removed = field();
        removed.setId("removed");

        List<EntityFormNode> result = projection.materialize("form-1", List.of(removed), List.of(node));

        assertEquals(1, result.size());
        assertEquals("another", projection.derive("form-1", result).get(0).getFieldCode());
    }

    /** 复制/恢复通过节点投影往返规则；清空后不得从旧发布字段重新继承。 */
    @Test
    void crossFieldRulesRoundTripAndExplicitClearOverridesSnapshot() {
        EntityFormField previous = field();
        previous.setValidationRules("{\"customValidators\":{\"version\":1,\"rules\":[{\"name\":\"compare_fields\",\"version\":1,\"triggers\":[\"CHANGE\"],\"params\":{\"rules\":[{\"id\":\"range\",\"operator\":\"GE\",\"targetFieldCode\":\"minimum\"}]}}]}}");
        var copiedNodes = projection.materialize("copy-form", List.of(previous), List.of());
        var copy = projection.derive("copy-form", copiedNodes).get(0);
        assertEquals(codec.readObject(previous.getValidationRules(), "旧规则"), codec.readObject(copy.getValidationRules(), "复制规则"));
        EntityFormNode clear = node();
        clear.setRulesDocument("{\"validation\":{\"customValidators\":{\"version\":1,\"rules\":[{\"name\":\"compare_fields\",\"version\":1,\"triggers\":[\"CHANGE\"],\"params\":{\"rules\":[]}}]}}}");
        var restored = projection.derive("form-1", projection.materialize("form-1", List.of(previous), List.of(clear))).get(0);
        var config = (java.util.Map<?, ?>) FormCustomValidatorRulePolicy.comparison(codec.readObject(restored.getValidationRules(), "清空规则"));
        assertEquals(List.of(), config.get("rules"));
    }

    private EntityFormNode node() {
        EntityFormNode node = new EntityFormNode();
        node.setId("node-1");
        node.setFormId("form-1");
        node.setNodeKey("amount");
        node.setNodeType("FIELD");
        return node;
    }
    private EntityFormField field() {
        EntityFormField field = new EntityFormField();
        field.setId("node-1");
        field.setFormId("form-1");
        field.setFieldCode("amount");
        field.setFieldName("金额");
        field.setFieldLabel("金额");
        return field;
    }
}
