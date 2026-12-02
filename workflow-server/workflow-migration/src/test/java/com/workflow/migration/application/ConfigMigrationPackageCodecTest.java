package com.workflow.migration.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import com.workflow.admin.setting.application.GlobalSettingService;
import static com.workflow.admin.setting.application.GlobalSettingRegistry.MIGRATION_SIGNING_KEY;
import static org.mockito.Mockito.*;
import com.workflow.migration.infrastructure.persistence.record.ConfigMigrationAsset;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 配置迁移包编解码器测试。
 *
 * <p>被测对象：{@link ConfigMigrationPackageCodec}，覆盖签名迁移包的编解码往返、
 * 不同环境签名密钥下返回待确认状态等场景。
 */
class ConfigMigrationPackageCodecTest {

    /** 测试签名迁移包编解码往返：验证解码后的包号、迁移标签、资产快照与校验和与编码一致 */
    @Test
    void signedPackageRoundTripsSelectedSnapshot() {
        ConfigMigrationPackageCodec codec = codec("test-signing-key");
        ConfigMigrationAsset asset = entityAsset();

        ConfigMigrationPackageCodec.EncodedPackage encoded = codec.encode(
                "WFP-TEST-001",
                "REL-20260716-001",
                List.of(asset),
                Map.of(asset.getId(), Map.of(
                        "full", false,
                        "sections", List.of("forms"))));

        ConfigMigrationPackageCodec.DecodedPackage decoded = codec.decode(encoded.data());

        assertEquals("WFP-TEST-001", decoded.packageNo());
        assertEquals("REL-20260716-001", decoded.migrationTag());
        assertEquals(1, decoded.assets().size());
        Map<String, Object> snapshot = decoded.assets().get(0).snapshot();
        assertTrue(snapshot.containsKey("definition"));
        assertTrue(snapshot.containsKey("forms"));
        assertFalse(snapshot.containsKey("fields"));
        assertEquals(
                Map.of("full", false, "sections", List.of("forms")),
                snapshot.get(ConfigMigrationPackageCodec.SELECTION_METADATA));
        assertEquals(encoded.checksum(), decoded.checksum());
    }

    @Test
    void selectingOneFormKeepsOnlyThatFormAndItsActualDependencies() {
        ConfigMigrationPackageCodec codec = codec("test-signing-key");
        ConfigMigrationAsset asset = entityAsset();

        Map<String, Object> snapshot = codec.selectSnapshot(
                asset.getSnapshotJson(),
                Map.of(
                        "full", false,
                        "sections", List.of("forms"),
                        "formKeys", List.of("default")));

        List<Map<String, Object>> forms = (List<Map<String, Object>>) snapshot.get("forms");
        List<Map<String, Object>> dependencies =
                (List<Map<String, Object>>) snapshot.get("dependencies");
        Map<String, Object> definition =
                (Map<String, Object>) snapshot.get("definition");

        assertEquals(List.of("default"), forms.stream()
                .map(value -> String.valueOf(value.get("formKey")))
                .toList());
        assertFalse(definition.containsKey("processKey"));
        assertTrue(dependencies.stream().anyMatch(value ->
                ConfigMigrationAssetService.ENTITY.equals(value.get("type"))
                        && "expense".equals(value.get("key"))
                        && Boolean.TRUE.equals(value.get(
                                ConfigMigrationPackageCodec.TARGET_ONLY_DEPENDENCY))));
        assertTrue(dependencies.stream().anyMatch(value ->
                "CUSTOM_COMPONENT".equals(value.get("type"))
                        && "expense-default-form".equals(value.get("key"))));
        assertFalse(dependencies.stream().anyMatch(value ->
                ConfigMigrationAssetService.PROCESS.equals(value.get("type"))));
        assertFalse(dependencies.stream().anyMatch(value ->
                "expense-review-form".equals(value.get("key"))));
    }

    @Test
    void selectedFormCarriesDictionaryPickerDependencyThroughPackageRoundTrip() throws Exception {
        ObjectMapper json = new ObjectMapper();
        ConfigMigrationPackageCodec codec = codec("test-signing-key");
        ConfigMigrationAsset asset = entityAsset();
        var snapshot = new LinkedHashMap<String, Object>(json.readValue(asset.getSnapshotJson(),
                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { }));
        String props = json.writeValueAsString(Map.of("componentType", "data_picker", "componentProps",
                json.writeValueAsString(Map.of("pickerSource", "DICTIONARY", "pickerDict", Map.of("dictCode", "unit_codes")))));
        snapshot.put("forms", List.of(Map.of("formKey", "default", "nodes", List.of(Map.of("propsDocument", props))),
                Map.of("formKey", "review")));
        var assetService = mock(ConfigMigrationAssetService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(assetService, "objectMapper", json);
        var dependencies = new ArrayList<Map<String, Object>>();
        ReflectionTestUtils.invokeMethod(assetService, "collectExtensionDependencies", snapshot, dependencies);
        assertTrue(dependencies.stream().anyMatch(value -> "DICTIONARY".equals(value.get("type"))
                && "unit_codes".equals(value.get("key")) && Boolean.TRUE.equals(value.get("required"))));
        snapshot.put("dependencies", dependencies);
        asset.setSnapshotJson(json.writeValueAsString(snapshot));

        var selections = Map.<String, Object>of(asset.getId(), Map.of("full", false, "sections", List.of("forms"), "formKeys", List.of("default")));
        var decoded = codec.decode(codec.encode("WFP-TEST-UNITS", "REL-DICTIONARY-PICKER", List.of(asset), selections).data()).assets().get(0);
        assertTrue(decoded.dependencies().containsAll(dependencies));
        assertEquals(List.of(Map.of("formKey", "default", "nodes", List.of(Map.of("propsDocument", props)))), decoded.snapshot().get("forms"));
        var unreferenced = codec.selectSnapshot(snapshot, Map.of("full", false, "sections", List.of("forms"), "formKeys", List.of("review")));
        assertFalse(String.valueOf(unreferenced.get("dependencies")).contains("unit_codes"));
    }

    @Test
    void mergingFormDependenciesUnionsExactFormKeysWithoutExpandingToFullEntity() {
        ConfigMigrationPackageCodec codec = codec("test-signing-key");

        Map<String, Object> merged = codec.mergeSelections(
                Map.of(
                        "full", false,
                        "sections", List.of("forms"),
                        "formKeys", List.of("default")),
                Map.of(
                        "full", false,
                        "sections", List.of("forms"),
                        "formKeys", List.of("review")));

        assertEquals(false, merged.get("full"));
        assertEquals(List.of("forms"), merged.get("sections"));
        assertEquals(List.of("default", "review"), merged.get("formKeys"));
    }

    @Test
    void individualFormsUseIndependentMigrationBaselineScopes() {
        ConfigMigrationPackageCodec codec = codec("test-signing-key");
        ConfigMigrationAsset asset = entityAsset();

        Map<String, Object> defaultForm = codec.selectSnapshot(
                asset.getSnapshotJson(),
                Map.of(
                        "full", false,
                        "sections", List.of("forms"),
                        "formKeys", List.of("default")));
        Map<String, Object> reviewForm = codec.selectSnapshot(
                asset.getSnapshotJson(),
                Map.of(
                        "full", false,
                        "sections", List.of("forms"),
                        "formKeys", List.of("review")));
        Map<String, Object> fullEntity = codec.selectSnapshot(
                asset.getSnapshotJson(),
                Map.of("full", true));

        String defaultScope = codec.selectionScopeKey(defaultForm);
        String reviewScope = codec.selectionScopeKey(reviewForm);
        assertTrue(defaultScope.startsWith("PARTIAL:"));
        assertTrue(reviewScope.startsWith("PARTIAL:"));
        assertFalse(defaultScope.equals(reviewScope));
        assertEquals("FULL", codec.selectionScopeKey(fullEntity));
    }

    @Test
    void targetComparisonAllowsASelectedFormThatDoesNotExistYet() {
        ConfigMigrationPackageCodec codec = codec("test-signing-key");
        ConfigMigrationAsset asset = entityAsset();
        Map<String, Object> selection = Map.of(
                "full", false,
                "sections", List.of("forms"),
                "formKeys", List.of("new-form"));

        assertThrows(IllegalArgumentException.class, () ->
                codec.selectSnapshot(asset.getSnapshotJson(), selection));

        Map<String, Object> targetSnapshot =
                codec.selectSnapshotAllowingMissingKeys(
                        asset.getSnapshotJson(), selection);
        assertTrue(((List<?>) targetSnapshot.get("forms")).isEmpty());
        assertFalse(codec.hashSelectedSnapshot(
                asset.getSnapshotJson(), selection).isBlank());
    }

    /** 不同密钥不阻止包体解析，由导入服务按返回的验签状态要求人工确认。 */
    @Test
    void packageSignedByDifferentEnvironmentRequiresConfirmation() {
        ConfigMigrationPackageCodec source = codec("source-key");
        ConfigMigrationPackageCodec target = codec("target-key");
        byte[] data = source.encode(
                "WFP-TEST-002",
                "REL-20260716-002",
                List.of(entityAsset()),
                Map.of()).data();

        assertFalse(target.decode(data).signatureVerified());
    }

    @Test
    void systemEntityUiUsesDedicatedAssetPathAndSections() {
        ConfigMigrationPackageCodec codec = codec("test-signing-key");
        ConfigMigrationAsset asset = systemEntityUiAsset();

        ConfigMigrationPackageCodec.DecodedPackage decoded =
                codec.decode(codec.encode(
                        "WFP-SYSTEM-UI-001",
                        "REL-20260730-SYSTEM-UI",
                        List.of(asset),
                        Map.of(asset.getId(), Map.of(
                                "full", false,
                                "sections", List.of("forms"))))
                        .data());

        Map<String, Object> manifestAsset =
                (Map<String, Object>) ((List<?>) decoded
                        .manifest()
                        .get("assets")).get(0);
        assertTrue(String.valueOf(manifestAsset.get("path"))
                .startsWith("assets/system-entity-ui/"));
        assertEquals(
                ConfigMigrationAssetService.SYSTEM_ENTITY_UI,
                decoded.assets().get(0).assetType());
        assertTrue(decoded.assets().get(0).snapshot()
                .containsKey("forms"));
        assertFalse(decoded.assets().get(0).snapshot()
                .containsKey("lists"));
        assertFalse(decoded.assets().get(0).snapshot()
                .containsKey("fields"));
    }

    @Test
    void slaAssetsUseDedicatedPackagePaths() {
        ConfigMigrationPackageCodec codec = codec("test-signing-key");
        ConfigMigrationAsset calendar = workCalendarAsset();
        ConfigMigrationAsset policy = taskSlaPolicyAsset();

        ConfigMigrationPackageCodec.DecodedPackage decoded =
                codec.decode(codec.encode(
                        "WFP-SLA-001",
                        "REL-20260731-SLA",
                        List.of(calendar, policy),
                        Map.of())
                        .data());

        Map<String, String> pathsByType =
                ((List<?>) decoded.manifest().get("assets"))
                        .stream()
                        .map(value -> (Map<String, Object>) value)
                        .collect(java.util.stream.Collectors.toMap(
                                value -> String.valueOf(
                                        value.get("assetType")),
                                value -> String.valueOf(
                                        value.get("path"))));
        assertTrue(pathsByType.get(
                        ConfigMigrationAssetService.WORK_CALENDAR)
                .startsWith("assets/work-calendars/"));
        assertTrue(pathsByType.get(
                        ConfigMigrationAssetService.TASK_SLA_POLICY)
                .startsWith("assets/task-sla-policies/"));
        assertEquals(
                List.of(
                        ConfigMigrationAssetService.WORK_CALENDAR,
                        ConfigMigrationAssetService.TASK_SLA_POLICY),
                decoded.assets().stream()
                        .map(ConfigMigrationPackageCodec.DecodedAsset::assetType)
                        .toList());
    }

    /** 使用模拟的数据库全局设置提供密钥，环境名仅用于包来源标注。 */
    private ConfigMigrationPackageCodec codec(String signingKey) {
        GlobalSettingService settings = mock(GlobalSettingService.class);
        when(settings.readSystemValue(MIGRATION_SIGNING_KEY)).thenReturn(TextNode.valueOf(signingKey));
        ConfigMigrationPackageCodec codec = new ConfigMigrationPackageCodec(
                new ObjectMapper().findAndRegisterModules(), settings);
        ReflectionTestUtils.setField(codec, "environmentName", "TEST");
        return codec;
    }

    /** 构造实体资产测试对象，含定义、字段、表单等快照 JSON */
    private ConfigMigrationAsset entityAsset() {
        ConfigMigrationAsset asset = new ConfigMigrationAsset();
        asset.setId("asset-1");
        asset.setAssetType(ConfigMigrationAssetService.ENTITY);
        asset.setBusinessKey("expense");
        asset.setAssetName("费用申请");
        asset.setSourceVersion(3);
        asset.setContentHash("full-hash");
        asset.setSnapshotSchemaVersion(1);
        asset.setSnapshotJson("""
                {
                  "schemaVersion": 1,
                  "assetType": "ENTITY",
                  "businessKey": "expense",
                  "definition": {
                    "entityCode": "expense",
                    "entityName": "费用申请",
                    "storageMode": "DYNAMIC",
                    "processKey": "expense_approval"
                  },
                  "fields": [{"fieldCode": "amount", "fieldType": "DECIMAL"}],
                  "forms": [
                    {
                      "formKey": "default",
                      "formName": "默认表单",
                      "customComponent": "expense-default-form"
                    },
                    {
                      "formKey": "review",
                      "formName": "审批表单",
                      "customComponent": "expense-review-form"
                    }
                  ],
                  "dependencies": [
                    {
                      "type": "PROCESS",
                      "key": "expense_approval",
                      "required": true,
                      "source": "实体绑定流程"
                    },
                    {
                      "type": "CUSTOM_COMPONENT",
                      "key": "expense-default-form",
                      "required": true,
                      "source": "customComponent"
                    },
                    {
                      "type": "CUSTOM_COMPONENT",
                      "key": "expense-review-form",
                      "required": true,
                      "source": "customComponent"
                    }
                  ]
                }
                """);
        asset.setDependenciesJson("""
                [
                  {
                    "type": "PROCESS",
                    "key": "expense_approval",
                    "required": true,
                    "source": "实体绑定流程"
                  }
                ]
                """);
        return asset;
    }

    private ConfigMigrationAsset systemEntityUiAsset() {
        ConfigMigrationAsset asset = new ConfigMigrationAsset();
        asset.setId("system-ui-asset-1");
        asset.setAssetType(
                ConfigMigrationAssetService.SYSTEM_ENTITY_UI);
        asset.setBusinessKey("sys_user");
        asset.setAssetName("系统用户 UI");
        asset.setSourceVersion(2);
        asset.setContentHash("system-ui-full-hash");
        asset.setSnapshotSchemaVersion(1);
        asset.setSnapshotJson("""
                {
                  "schemaVersion": 1,
                  "assetType": "SYSTEM_ENTITY_UI",
                  "businessKey": "sys_user",
                  "assetName": "系统用户 UI",
                  "definition": {
                    "entityCode": "sys_user",
                    "entityName": "系统用户",
                    "storageMode": "SYSTEM"
                  },
                  "referencedFields": ["id", "username", "nickname"],
                  "forms": [{"formKey": "detail", "formName": "用户详情"}],
                  "lists": [{"listKey": "all", "listName": "用户列表"}],
                  "dataSources": [],
                  "extensions": [],
                  "dependencies": []
                }
                """);
        asset.setDependenciesJson("[]");
        return asset;
    }

    private ConfigMigrationAsset workCalendarAsset() {
        ConfigMigrationAsset asset = new ConfigMigrationAsset();
        asset.setId("calendar-asset-1");
        asset.setAssetType(
                ConfigMigrationAssetService.WORK_CALENDAR);
        asset.setBusinessKey("CN_STANDARD");
        asset.setAssetName("中国标准工作日历");
        asset.setSourceVersion(1);
        asset.setContentHash("calendar-full-hash");
        asset.setSnapshotSchemaVersion(1);
        asset.setSnapshotJson("""
                {
                  "schemaVersion": 1,
                  "assetType": "WORK_CALENDAR",
                  "businessKey": "CN_STANDARD",
                  "configuration": {
                    "calendarCode": "CN_STANDARD",
                    "timezoneId": "Asia/Shanghai"
                  },
                  "dependencies": []
                }
                """);
        asset.setDependenciesJson("[]");
        return asset;
    }

    private ConfigMigrationAsset taskSlaPolicyAsset() {
        ConfigMigrationAsset asset = new ConfigMigrationAsset();
        asset.setId("sla-policy-asset-1");
        asset.setAssetType(
                ConfigMigrationAssetService.TASK_SLA_POLICY);
        asset.setBusinessKey("STANDARD_APPROVAL");
        asset.setAssetName("标准审批 SLA");
        asset.setSourceVersion(1);
        asset.setContentHash("sla-policy-full-hash");
        asset.setSnapshotSchemaVersion(1);
        asset.setSnapshotJson("""
                {
                  "schemaVersion": 1,
                  "assetType": "TASK_SLA_POLICY",
                  "businessKey": "STANDARD_APPROVAL",
                  "configuration": {
                    "policyCode": "STANDARD_APPROVAL",
                    "completionTargetMinutes": 480
                  },
                  "dependencies": []
                }
                """);
        asset.setDependenciesJson("[]");
        return asset;
    }
}
