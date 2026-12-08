package com.workflow.migration.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 验证真实 BPMN/JSON 的定点转换、动态规则保留和人员引用图，不执行人员接口。 */
class ConfigMigrationAssignmentSupportTest {
    @Test
    void mapsNodeSlaRecipientsAndPreservesProviderParameters() {
        String recipients = ConfigMigrationAssignmentSupport.write(Map.of(
                "userIds", List.of("source-user"), "personResolver", Map.of(
                        "resolverCode", "sla-on-call", "extraParams", Map.of("userId", "business-key"))));
        String slaConfig = ConfigMigrationAssignmentSupport.write(Map.of(
                "enabled", true, "policyCode", "standard", "escalationSteps", List.of(
                        Map.of("recipientConfigJson", recipients))));
        String xml = bpmn("""
                <bpmn:userTask id="review">
                  <bpmn:extensionElements><flowable:properties>
                    <flowable:property name="slaConfig" value="%s"/>
                  </flowable:properties></bpmn:extensionElements>
                </bpmn:userTask>
                """.formatted(slaConfig.replace("\"", "&quot;")));
        List<String> mappedKeys = new ArrayList<>();
        String result = ConfigMigrationAssignmentSupport.rewriteBpmn(xml, "workflow", (type, key, context) -> {
            mappedKeys.add(type + ":" + key);
            if ("PERSON_RESOLVER".equals(type)) assertEquals("SLA_RECIPIENT", context.get("usage"));
            return "target-" + key;
        });
        assertEquals(List.of("USER_ID:source-user", "PERSON_RESOLVER:sla-on-call"), mappedKeys);
        assertTrue(result.contains("target-source-user"));
        assertTrue(result.contains("target-sla-on-call"));
        assertTrue(result.contains("business-key"));
    }

    @Test
    void mapsFixedUserAndBusinessLevelInRelativeCandidateScope() {
        var rule = Map.of("type", "RELATIVE_ORGANIZATION", "subject", "FIXED_USER", "values", List.of("alice"),
                "anchor", "DEPARTMENT", "lookup", "BUSINESS_LEVEL", "businessLevelCode", "COMPANY");
        var selection = Map.of("visible", true, "editable", true,
                "source", Map.of("type", "SCOPE", "rules", List.of(rule)));
        List<String> refs = new ArrayList<>();
        String result = ConfigMigrationAssignmentSupport.rewriteNodeConfig(ConfigMigrationAssignmentSupport.write(
                Map.of("assigneeConfig", Map.of("nextApproverSelection", selection))), Map.of(), (type, key, context) -> {
                    refs.add(type + ":" + key);
                    return "target-" + key;
                });
        assertEquals(List.of("USER:alice", "ORG_BUSINESS_LEVEL:COMPANY"), refs);
        assertTrue(result.contains("\"values\":[\"target-alice\"]"));
        assertTrue(result.contains("\"businessLevelCode\":\"target-COMPANY\""));
    }

    @Test
    void relativePositionMapsTheUserFieldCoordinate() {
        var params = Map.<String, Object>of(
                "subject", "ENTITY_USER_FIELD", "entityCode", "expense", "fieldCode", "manager",
                "positionCode", "UNIT_LEADER", "hierarchy", Map.of("mode", "SELF"));
        var result = ConfigMigrationAssignmentSupport.rewriteNodeConfig(ConfigMigrationAssignmentSupport.write(
                Map.of("assigneeConfig", resolver("relativeOrgPosition", params))), Map.of(), (type, key, context) -> {
                    if ("ENTITY_USER_FIELD".equals(type) && "expense/manager".equals(key)) return "claim/reviewer";
                    return key;
                });
        assertTrue(result.contains("\"entityCode\":\"claim\""));
        assertTrue(result.contains("\"fieldCode\":\"reviewer\""));
    }

    @Test
    void relationPathMapsEveryCoordinateAndDropsEnvironmentSpecificVersions() {
        Map<String, Object> params = Map.of("schemaVersion", 2, "entityCode", "expense", "path", List.of(
                Map.of("type", "REFERENCE_FIELD", "code", "project", "sourceEntityCode", "expense", "targetEntityCode", "project"),
                Map.of("type", "REFERENCE_FIELD", "code", "owner", "sourceEntityCode", "project", "targetEntityCode", "sys_user")),
                "versions", List.of(Map.of("historyId", "source-only")));
        List<String> references = new ArrayList<>();
        String result = ConfigMigrationAssignmentSupport.rewriteNodeConfig(ConfigMigrationAssignmentSupport.write(
                Map.of("assigneeConfig", resolver("entityUserReferenceField", params))), Map.of(), (type, key, context) -> {
                    references.add(type + ":" + key);
                    return type.equals("ENTITY") && !key.startsWith("sys_") ? "target_" + key : key;
                });
        assertTrue(references.contains("ENTITY_PATH_FIELD:expense/project"));
        assertTrue(references.contains("ENTITY_PATH_FIELD:project/owner"));
        assertTrue(result.contains("target_project"));
        assertTrue(result.contains("target_expense"));
        assertFalse(result.contains("source-only"));
        assertFalse(result.contains("versions"));
    }

    @Test
    void mapsUsersGroupsAndRolesWithoutReplacingDocumentationOrLoopBinding() {
        String xml = bpmn("""
                <bpmn:userTask id="review" flowable:assignee="source-login"
                    flowable:candidateUsers="source-login,other-login"
                    flowable:candidateGroups="finance,ROLE_manager">
                  <bpmn:documentation>source-login finance ROLE_manager</bpmn:documentation>
                </bpmn:userTask>
                <bpmn:userTask id="joint" flowable:assignee="${participant}">
                  <bpmn:multiInstanceLoopCharacteristics flowable:elementVariable="participant" />
                </bpmn:userTask>
                """);
        List<String> refs = new ArrayList<>();
        String mapped = ConfigMigrationAssignmentSupport.rewriteBpmn(xml, "approval", (type, key, context) -> {
            refs.add(type + ":" + key);
            return "target-" + key;
        });
        assertTrue(mapped.contains("assignee=\"target-source-login\""));
        assertTrue(mapped.contains("target-finance,ROLE_target-manager"));
        assertTrue(mapped.contains(">source-login finance ROLE_manager</bpmn:documentation>"));
        assertTrue(mapped.contains("${participant}"));
        assertDoesNotThrow(() -> ConfigMigrationAssignmentSupport.validateBpmn(mapped));
        assertTrue(refs.containsAll(List.of("USER:source-login", "USER:other-login", "GROUP:finance", "ROLE:manager")));
        assertFalse(refs.contains("ROLE:finance"));
        assertFalse(refs.contains("USER:participant"));
    }

    @Test
    void preservesMultiInstanceOrderAndMapsScopeRulesInBothDocuments() {
        Map<String, Object> config = Map.of("assignmentConfigVersion", 2, "assigneeType", "user",
                "assigneeValue", "bob", "candidateUsers", "bob,alice",
                "multiInstanceDecision", "countersign", "nextApproverSelection", Map.of(
                        "visible", true, "source", Map.of("type", "SCOPE", "rules", List.of(
                                Map.of("type", "USER", "values", List.of("alice")),
                                Map.of("type", "GROUP", "values", List.of("finance")),
                                Map.of("type", "ROLE", "values", List.of("manager")),
                                Map.of("type", "ORGANIZATION", "values", List.of("hq"))))));
        var mapper = (ConfigMigrationAssignmentSupport.ReferenceMapper) (type, key, context) -> "target-" + key;
        String json = ConfigMigrationAssignmentSupport.rewriteNodeConfig(
                ConfigMigrationAssignmentSupport.write(Map.of("assigneeConfig", config)), Map.of(), mapper);
        assertTrue(json.contains("bob") && json.contains("countersign"));
        assertTrue(json.contains("target-bob,target-alice"));
        assertTrue(json.contains("target-finance") && json.contains("target-hq"));
        String rewritten = ConfigMigrationAssignmentSupport.rewriteBpmn(
                bpmn(task("review", config, true)), "approval", mapper);
        String roundTrip = ConfigMigrationAssignmentSupport.rewriteBpmn(rewritten, "approval",
                (type, key, context) -> key.substring("target-".length()));
        assertTrue(roundTrip.contains("bob,alice"));
        assertFalse(roundTrip.contains("target-"));
        assertTrue(roundTrip.contains("multiInstanceLoopCharacteristics"));
    }

    @Test
    void extractsTypedResolverParametersAndEveryUseWithoutResolvingMembers() {
        Map<String, Object> relative = resolver("relativeOrgPosition", Map.of(
                "positionCode", "MANAGER", "hierarchy", Map.of("mode", "BUSINESS_LEVEL", "businessLevelCode", "COMPANY")));
        Map<String, Object> entity = resolver("entityUserReferenceField", Map.of("entityCode", "expense", "fieldCode", "reviewers"));
        Map<String, Object> custom = resolver("customPeople", Map.of("businessText", "admin"));
        List<Map<String, Object>> dependencies = new ArrayList<>();
        ConfigMigrationAssignmentSupport.rewriteBpmn(bpmn(task("a", relative, false)
                + task("b", entity, false) + task("c", custom, true)
                + task("d", custom, false)), "approval", (type, key, context) -> {
                    dependencies.add(Map.of("type", type, "key", key, "references", List.of(context)));
                    return key;
                });
        List<String> refs = dependencies.stream().map(value -> value.get("type") + ":" + value.get("key")).toList();
        assertTrue(refs.containsAll(List.of("POSITION:MANAGER", "ORG_BUSINESS_LEVEL:COMPANY",
                "ENTITY_USER_FIELD:expense/reviewers", "ENTITY:expense", "PERSON_RESOLVER:customPeople")));
        assertFalse(refs.contains("USER:admin"));
        var customDependency = ConfigMigrationAssignmentSupport.mergeDependencies(dependencies).stream()
                .filter(value -> "customPeople".equals(value.get("key"))).findFirst().orElseThrow();
        var usages = ConfigMigrationAssignmentSupport.maps(customDependency.get("references")).stream()
                .map(value -> value.get("usage")).toList();
        assertEquals(List.of("MULTI_INSTANCE", "ASSIGNEE"), usages);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "a"})
    void rejectsMissingAndCyclicNodeReferences(String referencedNode) {
        assertThrows(IllegalArgumentException.class, () -> ConfigMigrationAssignmentSupport.validateBpmn(
                bpmn(task("a", Map.of("assigneeType", "node_reference", "referencedNodeId", referencedNode), false))));
    }

    @Test
    void rejectsDynamicAssignmentOnImport() {
        assertThrows(IllegalArgumentException.class, () -> ConfigMigrationAssignmentSupport.validateBpmn(
                bpmn("<bpmn:userTask id=\"a\" flowable:assignee=\"${owner}\" />")));
        assertThrows(IllegalArgumentException.class, () -> ConfigMigrationAssignmentSupport.validateBpmn(
                bpmn(task("a", Map.of("assigneeType", "expression", "assigneeValue", "${owner}"), false))));
    }

    @Test
    void scopedOwnerOverrideRetainsAllReferenceLocations() {
        var merged = ConfigMigrationAssignmentSupport.mergeDependencies(List.of(
                Map.of("type", "ENTITY", "key", "expense", "required", true,
                        "references", List.of(Map.of("nodeId", "review"))),
                Map.of("type", "ENTITY", "key", "expense", "required", true, "targetOnly", true)));
        assertEquals(true, merged.get(0).get("targetOnly"));
        assertEquals(1, ConfigMigrationAssignmentSupport.maps(merged.get(0).get("references")).size());
    }

    @Test
    void rejectsExternalEntityDocuments() {
        assertThrows(IllegalArgumentException.class, () -> ConfigMigrationAssignmentSupport.rewriteBpmn(
                "<!DOCTYPE x [<!ENTITY external SYSTEM 'file:///tmp/never-read'>]><x>&external;</x>",
                "approval", (type, key, context) -> key));
    }

    static Map<String, Object> resolver(String code, Map<String, Object> params) {
        return Map.of("assignmentConfigVersion", 2, "assigneeType", "interface", "resolverCode", code,
                "assignmentMode", "DIRECT", "extraParams", params);
    }

    static String task(String id, Map<String, Object> config, boolean multi) {
        String value = ConfigMigrationAssignmentSupport.write(config).replace("&", "&amp;").replace("\"", "&quot;");
        return "<bpmn:userTask id=\"" + id + "\" name=\"审核\"><bpmn:extensionElements><flowable:properties>"
                + "<flowable:property name=\"assigneeConfig\" value=\"" + value + "\" />"
                + "</flowable:properties></bpmn:extensionElements>"
                + (multi ? "<bpmn:multiInstanceLoopCharacteristics isSequential=\"true\"/>" : "")
                + "</bpmn:userTask>";
    }

    static String bpmn(String tasks) {
        return "<bpmn:definitions xmlns:bpmn=\"http://www.omg.org/spec/BPMN/20100524/MODEL\""
                + " xmlns:flowable=\"http://flowable.org/bpmn\"><bpmn:process id=\"approval\">"
                + tasks + "</bpmn:process></bpmn:definitions>";
    }
}
