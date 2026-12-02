package com.workflow.entity.ui.application;

import com.workflow.entity.form.application.EntityFormNodeService;
import com.workflow.entity.form.application.EntityFormService;
import com.workflow.entity.form.application.FormSubmissionTraceService;
import com.workflow.entity.form.application.model.ResolvedEntityFormRelease;
import com.workflow.entity.form.application.validation.EntityFormConfigurationValidator;
import com.workflow.entity.list.application.EntityListConfigService;
import com.workflow.entity.ui.application.validation.UiConfigInterfaceReferenceValidator;
import com.workflow.entity.ui.application.UiConfigSnapshotSupport;
import com.workflow.entity.ui.application.UiConfigReleaseService;
import com.workflow.entity.ui.application.UiEventBindingSnapshotService;
import com.workflow.entity.ui.application.UiConfigSemanticPatchService;
import com.workflow.entity.ui.application.UiConfigurationAccessService;
import com.workflow.entity.ui.application.UiInterfaceExtensionService;
import com.workflow.entity.ui.application.UiExtensionDefinitionService;
import com.workflow.entity.ui.application.UiViewCompositionService;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.core.error.BusinessConflictException;
import com.workflow.port.entity.model.ui.UiRuntimePurpose;
import com.workflow.port.entity.context.ui.UiRuntimeResolutionContext;
import com.workflow.port.migration.ConfigMigrationAssetPort;
import com.workflow.port.platform.context.audit.OperationContext;
import com.workflow.port.platform.context.audit.OperationContextHolder;
import com.workflow.port.platform.model.audit.SystemAuditEvent;
import com.workflow.port.platform.SystemOperationLogPort;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityFieldMapper;
import com.workflow.port.system.SysDictPort;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityDefinition;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityField;
import com.workflow.entity.list.api.response.EntityListConfigDTO;
import com.workflow.entity.list.application.EntityListRelationalConfigService;
import com.workflow.entity.permission.application.EntityListActionConfigService;
import com.workflow.entity.permission.application.EntityListActionRulePolicy;
import com.workflow.entity.ui.api.response.UiConfigDiffDTO;
import com.workflow.entity.ui.api.response.UiConfigDraftDiscardResultDTO;
import com.workflow.entity.ui.api.response.UiConfigPublishPreviewDTO;
import com.workflow.entity.ui.api.request.UiConfigDraftDiscardRequest;
import com.workflow.entity.ui.api.request.UiConfigPublishRequest;
import com.workflow.entity.form.infrastructure.persistence.record.EntityForm;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormField;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormNode;
import com.workflow.entity.ui.infrastructure.persistence.record.UiComponentTemplate;
import com.workflow.entity.ui.infrastructure.persistence.record.UiConfigRelease;
import com.workflow.entity.ui.infrastructure.persistence.record.UiConfigReleaseAudit;
import com.workflow.entity.ui.infrastructure.persistence.record.UiExtensionDefinition;
import com.workflow.entity.ui.infrastructure.persistence.record.UiEventBinding;
import com.workflow.entity.form.infrastructure.persistence.mapper.EntityFormMapper;
import com.workflow.entity.list.infrastructure.persistence.mapper.EntityListConfigMapper;
import com.workflow.entity.list.infrastructure.persistence.record.EntityListConfig;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiComponentTemplateMapper;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiComponentTemplateVersionMapper;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiConfigReleaseAuditMapper;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiConfigReleaseMapper;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiExtensionDefinitionMapper;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiEventBindingMapper;
import com.workflow.entity.list.application.validation.EntityListConfigurationValidator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * UI 配置发布服务测试。
 *
 * <p>被测对象：{@link UiConfigReleaseService}，覆盖草稿与发布快照的差分比较、
 * 发布激活时的完整性校验、节点结构校验、跨表单嵌套校验、模板兼容性校验等场景。
 */
class UiConfigReleaseServiceTest {

    /** 首次与更新发布由当前发布记录决定，两个类型都返回可供业务界面展示的语义明细。 */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"FORM", "LIST"})
    void publishPreviewExposesFirstPublishAndSemanticDetails(String type) {
        TestContext context = context();
        String id = "FORM".equals(type) ? "form-1" : "list-1";
        EntityForm draftForm = form();
        draftForm.setDataSourceBindingsDocument(null);
        when(context.formService().getById("form-1")).thenReturn(draftForm);
        EntityListConfigDTO draftList = listConfig(3);
        when(context.listConfigService().findById("list-1")).thenReturn(draftList);
        UiConfigPublishRequest request = new UiConfigPublishRequest();
        request.setReleaseMode("STANDARD");

        UiConfigPublishPreviewDTO first = context.service().publishPreview(type, id, request);
        assertTrue(first.isFirstPublish());
        assertFalse(first.getChangeDetails().isEmpty());
        assertTrue(first.getChangeDetails().stream().allMatch(item -> item.getItemLabel() != null));
        assertFalse(first.getRiskItems().isEmpty());

        UiConfigRelease active = configRelease(context.codec(), "active", type, id,
                context.service().draftSnapshot(type, id));
        when(context.releaseMapper().findActive(type, id)).thenReturn(active);
        draftForm.setFormName("更新表单");
        draftList.setListName("更新列表");
        UiConfigPublishPreviewDTO updated = context.service().publishPreview(type, id, request);
        assertFalse(updated.isFirstPublish());
        String path = "FORM".equals(type) ? "/formName" : "/listName";
        assertTrue(updated.getChangeDetails().stream().anyMatch(item -> path.equals(item.getPath())
                && item.getBeforeValue() != null && item.getAfterValue() != null));
    }

    /** 已删除字段的坏接口绑定必须在草稿、统一发布预检中统一排除。 */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"STANDARD"})
    void publishPreviewExcludesOrphanFieldInterfaceBeforeResolvingIt(String mode) {
        TestContext context = context();
        EntityForm draft = form();
        draft.setDataSourceBindingsDocument(null);
        when(context.formService().getById("form-1")).thenReturn(draft);
        Map<String, Object> oldSnapshot = context.service().draftSnapshot("FORM", "form-1");
        UiConfigRelease active = release(context.codec(), "release-1", oldSnapshot);
        active.setStatus("ACTIVE");
        String historicalDocument = active.getSnapshotDocument();
        when(context.releaseMapper().findActive("FORM", "form-1")).thenReturn(active);
        // 删除最后一个字段：兼容字段投影和节点树都为空，不能借旧字段补回目标。
        draft.setNodes(List.of());
        draft.setFields(List.of());
        UiEventBinding orphan = new UiEventBinding();
        orphan.setId("orphan-field-binding");
        orphan.setOwnerType("FORM");
        orphan.setOwnerId("form-1");
        orphan.setTargetType("FIELD");
        orphan.setTargetKey("name");
        orphan.setEventCode("ENTITY_SELECTED");
        orphan.setStepsDocument("[{\"extensionId\":\"removed-list-interface\"}]");
        when(context.eventBindingMapper().findForSnapshot("FORM", "form-1", "entity-1"))
                .thenReturn(List.of(orphan));

        assertEquals(List.of(), context.service().draftSnapshot("FORM", "form-1").get("eventBindings"));
        UiConfigPublishRequest request = new UiConfigPublishRequest();
        request.setReleaseMode(mode);
        assertDoesNotThrow(() -> context.service().publishPreview("FORM", "form-1", request));
        org.mockito.Mockito.verifyNoInteractions(context.dataSourceService());
        verify(context.dataSourceDefinitionMapper(), never()).selectById("removed-list-interface");
        assertEquals(historicalDocument, active.getSnapshotDocument());
    }

    @Test
    void listActivationRejectsV1AndAcceptsCompleteV2ActionRules() {
        TestContext context = context();
        EntityListConfigDTO list = listConfig(3);
        Map<String, Object> rowButton = new LinkedHashMap<>(
                list.getRowActionConfig().get(0));
        rowButton.put("availabilityRule", Map.of(
                "version", 1));
        list.setRowActionConfig(List.of(rowButton));
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("list", list);

        assertThrows(IllegalArgumentException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        context.service(),
                        "validateSnapshotForActivation",
                        UiConfigReleaseService.LIST,
                        "list-1",
                        snapshot));

        rowButton.put("availabilityRule", Map.of(
                "version", 2,
                "visibleWhen", Map.of(
                        "type", "STATUS_CATEGORY",
                        "operator", "EQ",
                        "value", "NEW"),
                "enabledWhen", Map.of(
                        "type", "STATUS_CODE",
                        "operator", "IN",
                        "value", List.of("DRAFT", "RETURNED")),
                "disabledMessage", "当前状态不可编辑"));
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(
                context.service(),
                "validateSnapshotForActivation",
                UiConfigReleaseService.LIST,
                "list-1",
                snapshot));
    }

    @Test
    void formReleaseManagementResponseRedactsPinnedProviderDefinition() {
        TestContext context = context();
        UiConfigRelease release = new UiConfigRelease();
        release.setId("release-secret");
        release.setConfigType(UiConfigReleaseService.FORM);
        release.setConfigId("form-1");
        release.setPatchDocument("secret-patch-config");
        release.setSnapshotDocument(context.codec().write(
                Map.of(
                        "configType", "FORM",
                        "form", Map.of(
                                "id", "form-1",
                                "entityId", "entity-1"),
                        "eventBindings", List.of(Map.of(
                                "eventCode", "FORM_BUTTON_CLICK",
                                "steps", List.of(Map.of(
                                        "serviceId", "source-1",
                                        "operationCode", "query",
                                        "executableSnapshot",
                                        "secret-provider-config")))),
                        "viewCompositions", List.of(Map.of(
                                "key", "legacy-composition",
                                "nested", Map.of(
                                        "executableSnapshot",
                                        Map.of("configDocument",
                                                "secret-view-config"))))),
                "测试表单发布管理快照"));
        when(context.releaseMapper().findReleases(
                UiConfigReleaseService.FORM, "form-1"))
                .thenReturn(List.of(release));

        UiConfigRelease result = context.service().releases(
                UiConfigReleaseService.FORM, "form-1").get(0);

        assertFalse(result.getSnapshotDocument().contains(
                "secret-provider-config"));
        assertFalse(result.getSnapshotDocument().contains(
                "secret-view-config"));
        assertFalse(result.getSnapshotDocument().contains(
                "executableSnapshot"));
        assertNull(result.getPatchDocument());
        assertTrue(release.getSnapshotDocument().contains(
                "secret-provider-config"));
        assertTrue(release.getSnapshotDocument().contains(
                "secret-view-config"));
        assertEquals("secret-patch-config", release.getPatchDocument());
    }

    @Test
    void diffReadsInvalidCompositionDraftWithoutInvokingPublicationValidation() {
        TestContext context = context();
        EntityForm draft = form();
        draft.setDataSourceBindingsDocument(null);
        when(context.formService().getById("form-1")).thenReturn(draft);
        Map<String, Object> baseline = context.service().draftSnapshot("FORM", "form-1");
        UiConfigRelease active = configRelease(context.codec(), "release-active", "FORM", "form-1", baseline);
        when(context.releaseMapper().findActive("FORM", "form-1")).thenReturn(active);
        Map<String, Object> unfinished = Map.of(
                "id", "composition-1", "compositionKey", "related", "anchorType", "OWNER", "anchorKey", "",
                "orderKey", 1000, "config", Map.of("actions", List.of("UNKNOWN_ACTION"),
                        "actionSettings", Map.of("unknownSetting", true)));
        when(context.viewCompositionService().draftSnapshot("FORM", "form-1"))
                .thenReturn(List.of(unfinished));
        when(context.viewCompositionService().snapshot("FORM", "form-1"))
                .thenThrow(new IllegalArgumentException("动作配置不完整"));

        UiConfigDiffDTO diff = context.service().diff("FORM", "form-1");

        assertTrue(diff.isChanged());
        assertTrue(diff.getChangedSections().contains("viewCompositions"));
        assertEquals(snapshotHash(context.codec(), context.service().draftSnapshot("FORM", "form-1")),
                diff.getDraftHash());
        verify(context.viewCompositionService(), never()).snapshot(any(), any());
        assertThrows(IllegalArgumentException.class, () -> context.service().publishPreview(
                "FORM", "form-1", new UiConfigPublishRequest()));
    }

    @Test
    void diffRemainsReadableWhenPublishedCompositionDependenciesCannotBeRestored() {
        TestContext context = context();
        EntityForm draft = form();
        draft.setDataSourceBindingsDocument(null);
        when(context.formService().getById("form-1")).thenReturn(draft);
        UiConfigRelease active = configRelease(context.codec(), "release-active", "FORM", "form-1",
                context.service().draftSnapshot("FORM", "form-1"));
        when(context.releaseMapper().findActive("FORM", "form-1")).thenReturn(active);
        draft.setFormName("未发布修改");
        when(context.viewCompositionService().normalizeSnapshotForCurrentDependencies(any()))
                .thenThrow(new BusinessConflictException("TARGET_MISSING", "目标列表已删除"));

        UiConfigDiffDTO diff = context.service().diff("FORM", "form-1");

        assertTrue(diff.isChanged());
        assertFalse(diff.isCanDiscardDraft());
        assertTrue(diff.getDiscardBlockedReason().contains("目标列表已删除"));
    }

    @Test
    void formDraftSnapshotRedactsPinnedViewCompositionProviderDefinition() {
        TestContext context = context();
        EntityForm draft = form();
        draft.setDataSourceBindingsDocument(null);
        when(context.formService().getById("form-1"))
                .thenReturn(draft);
        Map<String, Object> executable = new LinkedHashMap<>();
        executable.put("configDocument", Map.of(
                "apiToken", "draft-provider-secret"));
        Map<String, Object> composition = new LinkedHashMap<>();
        composition.put("key", "project_requirements");
        composition.put("nested", Map.of(
                "executableSnapshot", executable));
        when(context.viewCompositionService().draftSnapshot(
                UiConfigReleaseService.FORM, "form-1"))
                .thenReturn(List.of(composition));

        Map<String, Object> result = context.service().draftSnapshot(
                UiConfigReleaseService.FORM, "form-1");

        assertFalse(String.valueOf(result).contains(
                "draft-provider-secret"));
        assertFalse(String.valueOf(result).contains(
                "executableSnapshot"));
        // 脱敏必须只修改出站深拷贝，发布依赖原件仍可继续固定与执行。
        assertTrue(String.valueOf(composition).contains(
                "draft-provider-secret"));
    }

    @Test
    void formPublishRejectsOrphanButtonBindingIncludingDisableOverride() {
        TestContext context = context();
        EntityForm form = form();
        form.setViewConfig("""
                {"actionBar":{"version":1,"customButtons":[{
                  "key":"generate_report",
                  "label":"生成报告",
                  "enabled":false,
                  "placement":"FOOTER"
                }]}}
                """);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("form", form);
        snapshot.put("nodes", List.of());
        snapshot.put("eventBindings", List.of(Map.of(
                "ownerType", "FORM",
                "ownerId", "form-1",
                "targetType", "BUTTON",
                "targetKey", "deleted_button",
                "eventCode", "FORM_BUTTON_CLICK",
                "inheritanceMode", "DISABLE",
                "steps", List.of())));

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        context.service(),
                        "validateFormActions",
                        snapshot));

        assertTrue(error.getMessage().contains("deleted_button"));
        assertTrue(error.getMessage().contains("customButtons"));
    }

    @Test
    void formPublishDoesNotTreatDisableOverrideAsExecutableButtonBinding() {
        TestContext context = context();
        EntityForm form = form();
        form.setViewConfig("""
                {"actionBar":{"version":1,"customButtons":[{
                  "key":"generate_report",
                  "label":"生成报告",
                  "enabled":true,
                  "placement":"FOOTER",
                  "perm":"entity:expense:generate-report"
                }]}}
                """);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("form", form);
        snapshot.put("nodes", List.of());
        snapshot.put("eventBindings", List.of(Map.of(
                "ownerType", "FORM",
                "ownerId", "form-1",
                "targetType", "BUTTON",
                "targetKey", "generate_report",
                "eventCode", "FORM_BUTTON_CLICK",
                "inheritanceMode", "DISABLE",
                "steps", List.of())));

        BusinessConflictException error = assertThrows(
                BusinessConflictException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        context.service(),
                        "validateFormActions",
                        snapshot));

        assertEquals("UI_EVENT_FORM_BUTTON_MAIN_STEP_REQUIRED",
                error.getErrorCode());
        assertTrue(error.getMessage().contains("0 个"));
    }

    @Test
    void formPublishAcceptsButtonInheritingNonEmptyOwnerChain() {
        TestContext context = context();
        EntityForm form = form();
        form.setViewConfig("""
                {"actionBar":{"version":1,"customButtons":[{
                  "key":"generate_report","label":"生成报告",
                  "enabled":true,"placement":"FOOTER",
                  "perm":"entity:expense:generate-report"
                }]}}
                """);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("form", form);
        snapshot.put("nodes", List.of());
        snapshot.put("eventBindings", List.of(
                Map.of(
                        "ownerType", "ENTITY",
                        "ownerId", "entity-1",
                        "targetType", "OWNER",
                        "targetKey", "",
                        "eventCode", "FORM_BUTTON_CLICK",
                        "inheritanceMode", "INHERIT",
                        "steps", List.of(
                                Map.of(
                                        "name", "shared-prepare-a",
                                        "strategy", "BEFORE",
                                        "condition", Map.of(
                                                "path", "input.form.status",
                                                "equals", "DRAFT")),
                                Map.of(
                                        "name", "shared-prepare-b",
                                        "strategy", "BEFORE"),
                                Map.of(
                                        "name", "shared-main",
                                        "strategy", "REPLACE"),
                                Map.of(
                                        "name", "shared-finish-a",
                                        "strategy", "AFTER",
                                        "condition", Map.of(
                                                "path", "result.ok",
                                                "truthy", true)),
                                Map.of(
                                        "name", "shared-finish-b",
                                        "strategy", "AFTER"))),
                Map.of(
                        "ownerType", "FORM",
                        "ownerId", "form-1",
                        "targetType", "BUTTON",
                        "targetKey", "generate_report",
                        "eventCode", "FORM_BUTTON_CLICK",
                        "inheritanceMode", "INHERIT",
                        "steps", List.of())));

        ReflectionTestUtils.invokeMethod(
                context.service(), "validateFormActions", snapshot);
    }

    @Test
    void formPublishRejectsTrulyEmptyEffectiveButtonChain() {
        TestContext context = context();
        EntityForm form = form();
        form.setViewConfig("""
                {"actionBar":{"version":1,"customButtons":[{
                  "key":"generate_report","label":"生成报告",
                  "enabled":true,"placement":"FOOTER",
                  "perm":"entity:expense:generate-report"
                }]}}
                """);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("form", form);
        snapshot.put("nodes", List.of());
        snapshot.put("eventBindings", List.of(Map.of(
                "ownerType", "FORM",
                "ownerId", "form-1",
                "targetType", "BUTTON",
                "targetKey", "generate_report",
                "eventCode", "FORM_BUTTON_CLICK",
                "inheritanceMode", "INHERIT",
                "steps", List.of())));

        BusinessConflictException error = assertThrows(
                BusinessConflictException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        context.service(),
                        "validateFormActions",
                        snapshot));

        assertEquals("UI_EVENT_FORM_BUTTON_MAIN_STEP_REQUIRED",
                error.getErrorCode());
        assertTrue(error.getMessage().contains("0 个"));
    }

    @Test
    void formPublishRejectsNonEmptyButtonChainWithoutMainStep() {
        TestContext context = context();
        Map<String, Object> snapshot = formButtonActionSnapshot(List.of(
                Map.of("name", "prepare", "strategy", "BEFORE"),
                Map.of("name", "finish", "strategy", "AFTER")));

        BusinessConflictException error = assertThrows(
                BusinessConflictException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        context.service(), "validateFormActions", snapshot));

        assertEquals("UI_EVENT_FORM_BUTTON_MAIN_STEP_REQUIRED",
                error.getErrorCode());
        assertTrue(error.getMessage().contains("generate_report（0 个）"));
    }

    @Test
    void formPublishRejectsMultipleButtonMainSteps() {
        TestContext context = context();
        Map<String, Object> snapshot = formButtonActionSnapshot(List.of(
                Map.of("name", "main-a", "strategy", "REPLACE"),
                Map.of("name", "main-b", "strategy", "REPLACE")));

        BusinessConflictException error = assertThrows(
                BusinessConflictException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        context.service(), "validateFormActions", snapshot));

        assertEquals("UI_EVENT_FORM_BUTTON_MAIN_STEP_REQUIRED",
                error.getErrorCode());
        assertTrue(error.getMessage().contains("generate_report（2 个）"));
    }

    @Test
    void formPublishRejectsConditionalInheritedMainStep() {
        TestContext context = context();
        Map<String, Object> snapshot = formButtonActionSnapshotWithBindings(
                List.of(
                        Map.of(
                                "ownerType", "FORM",
                                "ownerId", "form-1",
                                "targetType", "OWNER",
                                "targetKey", "",
                                "eventCode", "FORM_BUTTON_CLICK",
                                "inheritanceMode", "INHERIT",
                                "steps", List.of(Map.of(
                                        "name", "conditional-main",
                                        "strategy", "REPLACE",
                                        "condition", Map.of(
                                                "path", "input.form.status",
                                                "equals", "DRAFT")))),
                        Map.of(
                                "ownerType", "FORM",
                                "ownerId", "form-1",
                                "targetType", "BUTTON",
                                "targetKey", "generate_report",
                                "eventCode", "FORM_BUTTON_CLICK",
                                "inheritanceMode", "INHERIT",
                                "steps", List.of())));

        BusinessConflictException error = assertThrows(
                BusinessConflictException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        context.service(), "validateFormActions", snapshot));

        assertEquals(
                "UI_EVENT_FORM_BUTTON_MAIN_STEP_CONDITION_UNSUPPORTED",
                error.getErrorCode());
        assertTrue(error.getMessage().contains("必须无条件执行"));
        assertTrue(error.getMessage().contains("generate_report"));
    }

    @Test
    void formPublishAcceptsButtonMainAfterFormOwnerClearsInheritedChain() {
        TestContext context = context();
        for (String formMode : List.of("REPLACE", "DISABLE")) {
            Map<String, Object> snapshot = formButtonActionSnapshotWithBindings(
                    List.of(
                            Map.of(
                                    "ownerType", "ENTITY",
                                    "ownerId", "entity-1",
                                    "targetType", "OWNER",
                                    "targetKey", "",
                                    "eventCode", "FORM_BUTTON_CLICK",
                                    "inheritanceMode", "INHERIT",
                                    "steps", List.of(Map.of(
                                            "name", "entity-main",
                                            "strategy", "REPLACE"))),
                            Map.of(
                                    "ownerType", "FORM",
                                    "ownerId", "form-1",
                                    "targetType", "OWNER",
                                    "targetKey", "",
                                    "eventCode", "FORM_BUTTON_CLICK",
                                    "inheritanceMode", formMode,
                                    "steps", List.of()),
                            Map.of(
                                    "ownerType", "FORM",
                                    "ownerId", "form-1",
                                    "targetType", "BUTTON",
                                    "targetKey", "generate_report",
                                    "eventCode", "FORM_BUTTON_CLICK",
                                    "inheritanceMode", "INHERIT",
                                    "steps", List.of(Map.of(
                                            "name", "button-main",
                                            "strategy", "REPLACE")))));

            assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(
                    context.service(), "validateFormActions", snapshot));
        }
    }

    @Test
    void formPublishRejectsTwoInheritedMainStepsAcrossLevels() {
        TestContext context = context();
        Map<String, Object> snapshot = formButtonActionSnapshotWithBindings(
                List.of(
                        Map.of(
                                "ownerType", "ENTITY",
                                "ownerId", "entity-1",
                                "targetType", "OWNER",
                                "targetKey", "",
                                "eventCode", "FORM_BUTTON_CLICK",
                                "inheritanceMode", "INHERIT",
                                "steps", List.of(Map.of(
                                        "name", "entity-main",
                                        "strategy", "REPLACE"))),
                        Map.of(
                                "ownerType", "FORM",
                                "ownerId", "form-1",
                                "targetType", "OWNER",
                                "targetKey", "",
                                "eventCode", "FORM_BUTTON_CLICK",
                                "inheritanceMode", "INHERIT",
                                "steps", List.of(Map.of(
                                        "name", "form-main",
                                        "strategy", "REPLACE"))),
                        Map.of(
                                "ownerType", "FORM",
                                "ownerId", "form-1",
                                "targetType", "BUTTON",
                                "targetKey", "generate_report",
                                "eventCode", "FORM_BUTTON_CLICK",
                                "inheritanceMode", "INHERIT",
                                "steps", List.of())));

        BusinessConflictException error = assertThrows(
                BusinessConflictException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        context.service(), "validateFormActions", snapshot));

        assertEquals("UI_EVENT_FORM_BUTTON_MAIN_STEP_REQUIRED",
                error.getErrorCode());
        assertTrue(error.getMessage().contains("generate_report（2 个）"));
    }

    @Test
    void publicationOverwritesOneCurrentRowAndDoesNotCreateVersionHistory() {
        TestContext context = context();
        EntityForm draft = form(); draft.setDataSourceBindingsDocument(null);
        when(context.formService().getById("form-1")).thenReturn(draft);
        var mapper = (com.workflow.entity.form.infrastructure.persistence.mapper.EntityFormPublishedMapper)
                ReflectionTestUtils.getField(context.service(), "formPublishedMapper");
        UiConfigRelease first = context.service().publish("FORM", "form-1", (String) null);
        when(context.releaseMapper().findActive("FORM", "form-1")).thenReturn(first);
        draft.setFormName("新布局名称");
        UiConfigRelease second = context.service().publish("FORM", "form-1", (String) null);
        assertFalse(first.getContentHash().equals(second.getContentHash()));
        assertEquals(first.getConfigId(), second.getConfigId());
        verify(mapper).insert(any(com.workflow.entity.form.infrastructure.persistence.record.EntityFormPublished.class));
        verify(mapper).updateById(any(com.workflow.entity.form.infrastructure.persistence.record.EntityFormPublished.class));
        verify(context.releaseMapper(), never()).insert(any(UiConfigRelease.class));
    }

    @Test
    void unchangedStandardFormPublishReusesRelease() {
        TestContext context = context();
        EntityForm draft = form();
        draft.setDataSourceBindingsDocument(null);
        when(context.formService().getById("form-1"))
                .thenReturn(draft);
        Map<String, Object> snapshot = context.service().draftSnapshot(
                UiConfigReleaseService.FORM,
                "form-1");
        UiConfigRelease active = configRelease(
                context.codec(),
                "form-release-active",
                UiConfigReleaseService.FORM,
                "form-1",
                snapshot);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(active);
        UiConfigRelease reused = context.service().publish(
                UiConfigReleaseService.FORM,
                "form-1",
                (String) null);

        assertEquals(active.getId(), reused.getId());
        verify(context.releaseMapper(), never()).insert(
                any(UiConfigRelease.class));
    }

    @Test
    void standardPublishPreviewValidatesEveryViewCompositionDependency() {
        TestContext context = context();
        EntityForm draft = form();
        draft.setDataSourceBindingsDocument(null);
        when(context.formService().getById("form-1"))
                .thenReturn(draft);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(null);

        UiConfigPublishRequest request = new UiConfigPublishRequest();
        request.setReleaseMode(UiConfigReleaseService.STANDARD);
        context.service().publishPreview(
                UiConfigReleaseService.FORM,
                "form-1",
                request);

        verify(context.viewCompositionService())
                .validateReleaseSnapshot(
                        org.mockito.ArgumentMatchers.eq(
                                UiConfigReleaseService.FORM),
                        org.mockito.ArgumentMatchers.eq("form-1"),
                        any());
    }

    @Test
    void standardPublishPreviewExplainsPinnedRelatedContentDependencies() {
        TestContext context = context();
        UiExtensionDefinition serviceDefinition = executableInterface(
                "service-1", "query");
        when(context.dataSourceDefinitionMapper().selectById("service-1"))
                .thenReturn(serviceDefinition);
        when(context.dataSourceDefinitionMapper().selectById(
                "service-action-1"))
                .thenReturn(executableInterface(
                        "service-action-1", "recalculate"));
        when(context.dataSourceDefinitionMapper().selectOne(any()))
                .thenReturn(executableInterface(
                        "legacy-interface", "check"));
        EntityForm draft = form();
        draft.setDataSourceBindingsDocument(null);
        when(context.formService().getById("form-1"))
                .thenReturn(draft);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(null);
        when(context.viewCompositionService().snapshot(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(List.of(Map.of(
                        "id", "composition-1",
                        "compositionKey", "projectRequirements",
                        "anchorType", "OWNER",
                        "anchorKey", "",
                        "orderKey", 1000L,
                        "config", Map.of(
                                "name", "项目需求",
                                "relation", Map.of("type", "INTERFACE_SERVICE"),
                                "source", Map.of(
                                        "entityId", "entity-project",
                                        "entityCode", "project",
                                        "entityName", "项目"),
                                "target", Map.of(
                                        "entityId", "entity-requirement",
                                        "entityCode", "requirement",
                                        "entityName", "需求",
                                        "contentType", "LIST",
                                        "contentId", "list-target",
                                        "contentKey", "requirement-list",
                                        "contentName", "需求列表",
                                        "releaseId", "release-list-7",
                                        "releaseVersion", 7),
                                "entitySnapshots", Map.of(
                                        "source", Map.of(
                                                "historyId", "entity-history-project-4",
                                                "entityId", "entity-project",
                                                "entityCode", "project",
                                                "version", 4,
                                                "schemaHash", "a".repeat(64)),
                                        "target", Map.of(
                                                "historyId", "entity-history-requirement-6",
                                                "entityId", "entity-requirement",
                                                "entityCode", "requirement",
                                                "version", 6,
                                                "schemaHash", "b".repeat(64))),
                                "specialHandling", Map.of(
                                        "interfaceService", Map.of(
                                                "extensionId", "service-1",
                                                "extensionKey", "REQ_AGG.query",
                                                "extensionRevision", 3),
                                        "actionServices", List.of(
                                                Map.of(
                                                        "actionKey", "recalculate",
                                                        "extensionId", "service-action-1",
                                                        "extensionKey", "REQ_AGG.recalculate",
                                                        "extensionRevision", 5),
                                                Map.of(
                                                        "actionKey", "legacyCheck",
                                                        "serviceId", "legacy-service",
                                                        "operationCode", "check",
                                                        "serviceRevision", 2)),
                                        "customComponent", Map.of(
                                                "name", "requirement-board",
                                                "displayName", "需求看板",
                                                "version", 2))))));

        UiConfigPublishRequest request = new UiConfigPublishRequest();
        request.setReleaseMode(UiConfigReleaseService.STANDARD);
        UiConfigPublishPreviewDTO preview = context.service().publishPreview(
                UiConfigReleaseService.FORM,
                "form-1",
                request);

        assertEquals(7, preview.getDependencies().size());
        assertTrue(preview.getDependencies().stream().anyMatch(item ->
                "ENTITY_SCHEMA".equals(item.get("type"))
                        && "project".equals(item.get("key"))
                        && Integer.valueOf(4).equals(item.get("version"))));
        assertTrue(preview.getDependencies().stream().anyMatch(item ->
                "ENTITY_SCHEMA".equals(item.get("type"))
                        && "requirement".equals(item.get("key"))
                        && Integer.valueOf(6).equals(item.get("version"))));
        assertTrue(preview.getDependencies().stream().anyMatch(item ->
                "LIST".equals(item.get("type"))
                        && Integer.valueOf(7).equals(item.get("version"))));
        assertTrue(preview.getDependencies().stream().anyMatch(item ->
                "INTERFACE_SERVICE".equals(item.get("type"))
                        && "REQ_AGG.query".equals(item.get("key"))
                        && Integer.valueOf(3).equals(item.get("version"))));
        assertTrue(preview.getDependencies().stream().anyMatch(item ->
                "INTERFACE_SERVICE".equals(item.get("type"))
                        && "REQ_AGG.recalculate".equals(item.get("key"))
                        && Integer.valueOf(5).equals(item.get("version"))));
        assertTrue(preview.getDependencies().stream().anyMatch(item ->
                "INTERFACE_SERVICE".equals(item.get("type"))
                        && "check".equals(item.get("key"))
                        && Integer.valueOf(2).equals(item.get("version"))));
        assertTrue(preview.getDependencies().stream().anyMatch(item ->
                "CUSTOM_COMPONENT".equals(item.get("type"))
                        && Integer.valueOf(2).equals(item.get("version"))));
    }

    @Test
    void publicationDependenciesIgnoreOrdinaryRetiredPresentationButKeepIndependentExtensions() {
        TestContext context = context();
        for (String relation : List.of("ENTITY_RELATION", "REFERENCE_FIELD", "REVERSE_REFERENCE", "FIELD_MATCH",
                "SAME_RECORD", "INTERFACE_SERVICE")) {
            Map<String, Object> special = Map.of("mode", "CUSTOM_COMPONENT",
                    "customComponent", Map.of("name", "legacy-board", "version", 2));
            Map<String, Object> snapshot = Map.of("viewCompositions", List.of(Map.of("compositionKey", "details",
                    "config", Map.of("relation", Map.of("type", relation), "specialHandling", special))));
            List<Map<String, Object>> dependencies = ReflectionTestUtils.invokeMethod(context.service(),
                    "publishDependencies", snapshot);
            boolean independent = List.of("SAME_RECORD", "INTERFACE_SERVICE").contains(relation);
            assertEquals(independent ? 1 : 0, dependencies.size(), relation);
            if (independent) assertEquals("CUSTOM_COMPONENT", dependencies.get(0).get("type"));
            assertTrue(special.containsKey("customComponent"));
            assertEquals("CUSTOM_COMPONENT", special.get("mode"));
        }
    }

    @Test
    void publicationValidatesViewCompositionsBeforeWritingCurrentConfiguration() {
        TestContext context = context();
        UiConfigRelease target = release(
                context.codec(),
                "release-target",
                formSnapshot(List.of()));
        target.setPublishedBy("admin-1");
        when(context.releaseMapper().selectById("release-target"))
                .thenReturn(target);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(null);
        when(context.releaseMapper().update(any(), any()))
                .thenReturn(1);
        validateCurrentCandidate(context, target);

        verify(context.viewCompositionService())
                .validateReleaseSnapshot(
                        org.mockito.ArgumentMatchers.eq(
                                UiConfigReleaseService.FORM),
                        org.mockito.ArgumentMatchers.eq("form-1"),
                        any());
    }

    @Test
    void publicationUsesPinnedProviderDefinitionAfterCurrentServiceDrifts() {
        TestContext context = context();
        Map<String, Object> snapshot = pinnedFormButtonSnapshot();
        UiConfigRelease target = release(
                context.codec(), "release-pinned-button", snapshot);
        target.setPublishedBy("admin-1");
        when(context.releaseMapper().selectById(
                "release-pinned-button")).thenReturn(target);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM, "form-1"))
                .thenReturn(null);
        when(context.releaseMapper().update(any(), any()))
                .thenReturn(1);
        // 当前服务已删除/改名；完整 v1 制品不允许再触碰该可变记录。
        when(context.dataSourceDefinitionMapper().selectById(
                "service-removed"))
                .thenThrow(new AssertionError(
                        "pinned activation reread current service"));

        UiConfigRelease activated = validateCurrentCandidate(context, target);

        assertEquals("release-pinned-button", activated.getId());
        verify(context.dataSourceDefinitionMapper(), never())
                .selectById("service-removed");
        verify(context.dataSourceService()).validatePinnedReadOperation(
                "pinned-operation-document",
                "a".repeat(64),
                "service-removed",
                "REPORT_PROVIDER",
                7,
                "generate",
                "FORM");
    }

    @Test
    void publicationRejectsPartiallyPinnedProviderWithoutLegacyFallback() {
        TestContext context = context();
        Map<String, Object> snapshot = pinnedFormButtonSnapshot();
        @SuppressWarnings("unchecked")
        Map<String, Object> step = (Map<String, Object>) ((List<?>)
                ((Map<?, ?>) ((List<?>) snapshot.get("eventBindings"))
                        .get(0)).get("steps")).get(0);
        step.remove("definitionHash");
        UiConfigRelease target = release(
                context.codec(), "release-damaged-pin", snapshot);
        when(context.releaseMapper().selectById(
                "release-damaged-pin")).thenReturn(target);

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> validateCurrentCandidate(context, target));

        assertTrue(error.getMessage().contains("钉版操作版本或字段不完整"));
        verify(context.dataSourceDefinitionMapper(), never())
                .selectById("service-removed");
        verify(context.dataSourceService(), never())
                .validatePinnedReadOperation(
                        any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void invalidCompositionStopsPublicationBeforeStateChange() {
        TestContext context = context();
        UiConfigRelease target = release(
                context.codec(),
                "release-invalid-composition",
                formSnapshot(List.of()));
        when(context.releaseMapper().selectById(
                "release-invalid-composition"))
                .thenReturn(target);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(null);
        org.mockito.Mockito.doThrow(new IllegalArgumentException(
                        "关联内容“project_requirements”挂载的表单节点不存在"))
                .when(context.viewCompositionService())
                .validateReleaseSnapshot(
                        org.mockito.ArgumentMatchers.eq(
                                UiConfigReleaseService.FORM),
                        org.mockito.ArgumentMatchers.eq("form-1"),
                        any());

        IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> validateCurrentCandidate(context, target));

        assertTrue(failure.getMessage().contains("挂载的表单节点不存在"));
        verify(context.releaseMapper(), never()).update(any(), any());
    }

    @Test
    void publishedSnapshotUsesTheSameViewCompositionValidation() {
        TestContext context = context();
        Map<String, Object> effective = formSnapshot(List.of());

        ReflectionTestUtils.invokeMethod(
                context.service(),
                "validateSnapshotForActivation",
                UiConfigReleaseService.FORM,
                "form-1",
                effective);

        verify(context.viewCompositionService())
                .validateReleaseSnapshot(
                        UiConfigReleaseService.FORM,
                        "form-1",
                        effective);
    }

    @Test
    void missingViewCompositionServiceFailsSnapshotAndRestoreClosed() {
        TestContext context = context();
        when(context.formService().getById("form-1"))
                .thenReturn(form());
        ReflectionTestUtils.setField(
                context.service(),
                "viewCompositionService",
                null);

        IllegalStateException snapshotFailure = assertThrows(
                IllegalStateException.class,
                () -> context.service().draftSnapshot(
                        UiConfigReleaseService.FORM,
                        "form-1"));
        IllegalStateException restoreFailure = assertThrows(
                IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(
                        context.service(),
                        "restoreViewCompositions",
                        UiConfigReleaseService.FORM,
                        "form-1",
                        List.of()));

        assertTrue(snapshotFailure.getMessage().contains("关联内容服务未装配"));
        assertTrue(restoreFailure.getMessage().contains("关联内容服务未装配"));
    }

    @Test
    void formDiscardDraftRestoresActiveSnapshotAndAlignsHash() {
        TestContext context = context();
        EntityForm published = form();
        published.setFormName("已发布表单");
        published.setRevision(10);
        published.setActiveReleaseId("release-active");
        when(context.formService().getById("form-1"))
                .thenReturn(published);
        Map<String, Object> activeSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.FORM, "form-1");
        UiConfigRelease active = configRelease(
                context.codec(),
                "release-active",
                UiConfigReleaseService.FORM,
                "form-1",
                activeSnapshot);

        EntityForm current = form();
        current.setFormName("未发布表单");
        current.setRevision(9);
        current.setActiveReleaseId(active.getId());
        when(context.formService().getById("form-1"))
                .thenReturn(current);
        Map<String, Object> currentSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.FORM, "form-1");
        String currentHash = snapshotHash(
                context.codec(), currentSnapshot);

        when(context.formMapper().selectByIdForUpdate("form-1"))
                .thenReturn(current);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(active);
        when(context.formService().getById("form-1"))
                .thenReturn(current, published);
        when(context.formService().restoreFormForRelease(
                any(EntityForm.class),
                org.mockito.ArgumentMatchers.eq(9)))
                .thenReturn(published);

        UiConfigDraftDiscardResultDTO result = context.service()
                .discardDraft(
                        UiConfigReleaseService.FORM,
                        "form-1",
                        discardRequest(
                                9,
                                currentHash,
                                active.getId()));

        assertEquals(9, result.getPreviousRevision());
        assertEquals(10, result.getRevision());
        assertEquals(active.getContentHash(), result.getDraftHash());
        assertEquals(active.getContentHash(), result.getPublishedHash());
        verify(context.formService()).restoreFormForRelease(
                any(EntityForm.class),
                org.mockito.ArgumentMatchers.eq(9));
        verify(context.releaseMapper(), never())
                .insert(any(UiConfigRelease.class));
    }

    @Test
    void defaultSystemStatusBindingIsPublishableButNotALocalDraftEdit() {
        TestContext context = context();
        EntityForm form = form();
        EntityFormNode status = new EntityFormNode();
        status.setId("status-node");
        status.setNodeKey("status");
        status.setNodeType("FIELD");
        status.setBindingType("ENTITY_FIELD");
        status.setBindingRef("status");
        status.setPropsDocument("{\"fieldCode\":\"status\",\"fieldName\":\"状态\",\"fieldType\":\"STRING\",\"componentType\":\"input\"}");
        form.setNodes(List.of(status));
        when(context.formService().getById("form-1")).thenReturn(form);
        UiConfigRelease legacy = configRelease(context.codec(), "release-legacy", "FORM", "form-1",
                context.service().draftSnapshot("FORM", "form-1"));
        when(context.releaseMapper().findActive("FORM", "form-1")).thenReturn(legacy);

        EntityField field = new EntityField();
        field.setFieldCode("status");
        field.setIsSystem(true);
        field.setEditable(false);
        EntityFieldMapper fields = mock(EntityFieldMapper.class);
        when(fields.findByEntityId(form.getEntityId())).thenReturn(List.of(field));
        EntityDefinition entity = new EntityDefinition();
        entity.setStorageMode(EntityDefinition.StorageMode.DYNAMIC);
        EntityDefinitionMapper entities = mock(EntityDefinitionMapper.class);
        when(entities.selectById(form.getEntityId())).thenReturn(entity);
        ReflectionTestUtils.setField(context.service(), "fieldOptionInterfaces",
                new EntityFieldOptionInterfaces(fields, mock(UiExtensionDefinitionMapper.class), entities, context.codec()));

        var draft = context.service().draftSnapshot("FORM", "form-1");
        assertTrue(context.codec().write(draft.get("nodes"), "状态节点").contains(EntityStatusOptionsProvider.EXTENSION_ID));
        assertFalse(legacy.getSnapshotDocument().contains(EntityStatusOptionsProvider.EXTENSION_ID));
        UiConfigDiffDTO diff = context.service().diff("FORM", "form-1");
        assertTrue(diff.isChanged());
        assertFalse(diff.isCanDiscardDraft());
    }

    @Test
    void invalidCompositionDraftCanBeDiscardedUsingTheHashReturnedByDiff() {
        TestContext context = context();
        EntityForm published = form();
        published.setRevision(10);
        published.setActiveReleaseId("release-active");
        when(context.formService().getById("form-1")).thenReturn(published);
        UiConfigRelease active = configRelease(context.codec(), "release-active", "FORM", "form-1",
                context.service().draftSnapshot("FORM", "form-1"));
        when(context.releaseMapper().findActive("FORM", "form-1")).thenReturn(active);
        EntityForm current = form();
        current.setRevision(9);
        current.setActiveReleaseId(active.getId());
        when(context.formService().getById("form-1")).thenReturn(current);
        when(context.formMapper().selectByIdForUpdate("form-1")).thenReturn(current);
        var compositions = new java.util.concurrent.atomic.AtomicReference<List<Map<String, Object>>>(List.of(
                Map.of("id", "invalid", "compositionKey", "invalid", "anchorType", "OWNER", "orderKey", 1000,
                        "config", Map.of("actions", List.of("UNKNOWN_ACTION")))));
        when(context.viewCompositionService().draftSnapshot("FORM", "form-1"))
                .thenAnswer(invocation -> compositions.get());
        when(context.viewCompositionService().snapshot("FORM", "form-1"))
                .thenAnswer(invocation -> {
                    if (!compositions.get().isEmpty()) throw new IllegalArgumentException("无效草稿不能发布");
                    return List.of();
                });
        org.mockito.Mockito.doAnswer(invocation -> {
            compositions.set(List.of());
            return null;
        }).when(context.viewCompositionService()).restoreForRelease(
                org.mockito.ArgumentMatchers.eq("FORM"), org.mockito.ArgumentMatchers.eq("form-1"), any());
        when(context.formService().restoreFormForRelease(any(EntityForm.class), org.mockito.ArgumentMatchers.eq(9)))
                .thenReturn(published);

        UiConfigDiffDTO diff = context.service().diff("FORM", "form-1");
        assertTrue(diff.isCanDiscardDraft());
        when(context.formService().getById("form-1")).thenReturn(current, published);
        UiConfigDraftDiscardResultDTO result = context.service().discardDraft("FORM", "form-1",
                discardRequest(9, diff.getDraftHash(), active.getId()));

        assertEquals(diff.getDraftHash(), result.getDiscardedDraftHash());
        assertEquals(active.getContentHash(), result.getDraftHash());
        assertFalse(result.isRemainingChanged());
    }

    @Test
    void formDiscardNormalizesLegacyActiveSnapshotLikeDiff() {
        TestContext context = context();
        EntityForm published = form();
        published.setFormName("已发布表单");
        published.setRevision(10);
        published.setActiveReleaseId("release-active");
        when(context.formService().getById("form-1"))
                .thenReturn(published);
        Map<String, Object> stableActiveSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.FORM, "form-1");
        Map<String, Object> legacyActiveSnapshot = new LinkedHashMap<>(
                stableActiveSnapshot);
        legacyActiveSnapshot.put("revision", 7);
        UiConfigRelease active = configRelease(
                context.codec(),
                "release-active",
                UiConfigReleaseService.FORM,
                "form-1",
                legacyActiveSnapshot);

        EntityForm current = form();
        current.setFormName("未发布表单");
        current.setRevision(9);
        current.setActiveReleaseId(active.getId());
        when(context.formService().getById("form-1"))
                .thenReturn(current);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(active);
        Map<String, Object> currentSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.FORM, "form-1");
        String currentHash = snapshotHash(
                context.codec(), currentSnapshot);

        UiConfigDiffDTO diff = context.service().diff(
                UiConfigReleaseService.FORM,
                "form-1");
        assertTrue(diff.isCanDiscardDraft());
        assertFalse(diff.isDependencyChanged());

        when(context.formMapper().selectByIdForUpdate("form-1"))
                .thenReturn(current);
        when(context.formService().getById("form-1"))
                .thenReturn(current, published);
        when(context.formService().restoreFormForRelease(
                any(EntityForm.class),
                org.mockito.ArgumentMatchers.eq(9)))
                .thenReturn(published);

        UiConfigDraftDiscardResultDTO result = context.service()
                .discardDraft(
                        UiConfigReleaseService.FORM,
                        "form-1",
                        discardRequest(
                                9,
                                currentHash,
                                active.getId()));

        assertEquals(
                snapshotHash(context.codec(), stableActiveSnapshot),
                result.getDraftHash());
        assertFalse(result.isRemainingChanged());
        assertFalse(result.isDependencyChanged());
    }

    @Test
    void listDiscardDraftRestoresActiveSnapshotAndAlignsHash() {
        TestContext context = context();
        EntityListConfigDTO published = listConfig(3);
        published.setListName("已发布列表");
        published.setRevision(6);
        published.setActiveReleaseId("list-release-active");
        when(context.listConfigService().findById("list-1"))
                .thenReturn(published);
        Map<String, Object> activeSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.LIST, "list-1");
        UiConfigRelease active = configRelease(
                context.codec(),
                "list-release-active",
                UiConfigReleaseService.LIST,
                "list-1",
                activeSnapshot);

        EntityListConfigDTO current = listConfig(3);
        current.setListName("未发布列表");
        current.setRevision(5);
        current.setActiveReleaseId(active.getId());
        when(context.listConfigService().findById("list-1"))
                .thenReturn(current);
        Map<String, Object> currentSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.LIST, "list-1");
        String currentHash = snapshotHash(
                context.codec(), currentSnapshot);

        EntityListConfig owner = new EntityListConfig();
        owner.setId("list-1");
        owner.setEntityId("entity-1");
        owner.setRevision(5);
        owner.setActiveReleaseId(active.getId());
        when(context.listConfigMapper().selectByIdForUpdate("list-1"))
                .thenReturn(owner);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.LIST,
                "list-1")).thenReturn(active);
        when(context.listConfigService().findById("list-1"))
                .thenReturn(current, published);
        when(context.listConfigService().restoreConfigForRelease(
                any(EntityListConfigDTO.class),
                org.mockito.ArgumentMatchers.eq(5)))
                .thenReturn(published);

        UiConfigDraftDiscardResultDTO result = context.service()
                .discardDraft(
                        UiConfigReleaseService.LIST,
                        "list-1",
                        discardRequest(
                                5,
                                currentHash,
                                active.getId()));

        assertEquals(6, result.getRevision());
        assertEquals(active.getContentHash(), result.getDraftHash());
        verify(context.listConfigService()).restoreConfigForRelease(
                any(EntityListConfigDTO.class),
                org.mockito.ArgumentMatchers.eq(5));
        verify(context.releaseMapper(), never())
                .insert(any(UiConfigRelease.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void listDiscardNormalizesLegacyButtonDefaultsWithoutKeepingLocalChanges() {
        TestContext context = context();
        EntityListConfigDTO published = listConfig(3);
        published.setListName("已发布列表");
        published.setRevision(6);
        published.setActiveReleaseId("list-release-active");
        when(context.listConfigService().findById("list-1"))
                .thenReturn(published);
        Map<String, Object> legacySnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.LIST, "list-1");
        Map<String, Object> publishedList =
                (Map<String, Object>) legacySnapshot.get("list");
        Map<String, Object> legacyCreate =
                (Map<String, Object>) ((List<?>) publishedList.get(
                        "toolbarConfig")).get(0);
        for (String key : List.of(
                "id", "orderKey", "link", "sort", "type", "enabled")) {
            legacyCreate.remove(key);
        }
        UiConfigRelease active = configRelease(
                context.codec(),
                "list-release-active",
                UiConfigReleaseService.LIST,
                "list-1",
                legacySnapshot);

        EntityListConfigDTO current = listConfig(3);
        current.setListName("未发布列表");
        current.setRevision(5);
        current.setActiveReleaseId(active.getId());
        Map<String, Object> currentCreate =
                current.getToolbarConfig().get(0);
        currentCreate.put("link", true);
        currentCreate.put("sort", 9);
        currentCreate.put("orderKey", 9_000_000L);
        java.util.concurrent.atomic.AtomicReference<EntityListConfigDTO>
                restoredRef = new java.util.concurrent.atomic.AtomicReference<>();
        when(context.listConfigService().findById("list-1"))
                .thenAnswer(invocation -> restoredRef.get() == null
                        ? current : restoredRef.get());
        Map<String, Object> currentSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.LIST, "list-1");
        String currentHash = snapshotHash(
                context.codec(), currentSnapshot);

        EntityListConfig owner = new EntityListConfig();
        owner.setId("list-1");
        owner.setEntityId("entity-1");
        owner.setRevision(5);
        owner.setActiveReleaseId(active.getId());
        when(context.listConfigMapper().selectByIdForUpdate("list-1"))
                .thenReturn(owner);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.LIST,
                "list-1")).thenReturn(active);
        when(context.listConfigService().restoreConfigForRelease(
                any(EntityListConfigDTO.class),
                org.mockito.ArgumentMatchers.eq(5)))
                .thenAnswer(invocation -> {
                    EntityListConfigDTO restored = invocation.getArgument(0);
                    restored.setRevision(6);
                    restored.setActiveReleaseId(active.getId());
                    restoredRef.set(restored);
                    return restored;
                });

        UiConfigDiffDTO diff = context.service().diff(
                UiConfigReleaseService.LIST,
                "list-1");
        assertTrue(diff.isCanDiscardDraft());
        assertFalse(diff.isDependencyChanged());

        UiConfigDraftDiscardResultDTO result = context.service()
                .discardDraft(
                        UiConfigReleaseService.LIST,
                        "list-1",
                        discardRequest(
                                5,
                                currentHash,
                                active.getId()));

        ArgumentCaptor<EntityListConfigDTO> restoredCaptor =
                ArgumentCaptor.forClass(EntityListConfigDTO.class);
        verify(context.listConfigService()).restoreConfigForRelease(
                restoredCaptor.capture(),
                org.mockito.ArgumentMatchers.eq(5));
        Map<String, Object> restoredCreate = restoredCaptor.getValue()
                .getToolbarConfig().get(0);
        assertEquals("toolbar-create", restoredCreate.get("id"));
        assertEquals(1_000_000L, restoredCreate.get("orderKey"));
        assertEquals(0, restoredCreate.get("sort"));
        assertEquals("built-in", restoredCreate.get("type"));
        assertEquals(false, restoredCreate.get("link"));
        assertEquals(true, restoredCreate.get("enabled"));
        assertFalse(result.isRemainingChanged());
        assertFalse(result.isDependencyChanged());
    }

    @Test
    void diffDoesNotOfferDiscardForPureInheritedBindingDrift() {
        TestContext context = context();
        EntityForm form = form();
        form.setActiveReleaseId("release-active");
        when(context.formService().getById("form-1"))
                .thenReturn(form);
        UiEventBinding inherited = inheritedBinding("[]");
        when(context.eventBindingMapper().findForSnapshot(
                UiConfigReleaseService.FORM,
                "form-1",
                "entity-1"))
                .thenReturn(List.of(inherited));
        Map<String, Object> activeSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.FORM, "form-1");
        UiConfigRelease active = configRelease(
                context.codec(),
                "release-active",
                UiConfigReleaseService.FORM,
                "form-1",
                activeSnapshot);
        inherited.setStepsDocument(
                "[{\"stepCode\":\"EXTERNAL_CHANGE\",\"strategy\":\"AFTER\"}]");
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(active);

        UiConfigDiffDTO diff = context.service().diff(
                UiConfigReleaseService.FORM,
                "form-1");

        assertTrue(diff.isChanged());
        assertFalse(diff.isDiscardableChanged());
        assertFalse(diff.isCanDiscardDraft());
        assertTrue(diff.getDiscardBlockedReason().contains("继承"));
    }

    @Test
    void formDiscardKeepsInheritedDriftAsRemainingDifference() {
        TestContext context = context();
        EntityForm published = form();
        published.setFormName("已发布表单");
        published.setRevision(10);
        published.setActiveReleaseId("release-active");
        when(context.formService().getById("form-1"))
                .thenReturn(published);
        UiEventBinding inherited = inheritedBinding("[]");
        when(context.eventBindingMapper().findForSnapshot(
                UiConfigReleaseService.FORM,
                "form-1",
                "entity-1"))
                .thenReturn(List.of(inherited));
        Map<String, Object> activeSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.FORM, "form-1");
        UiConfigRelease active = configRelease(
                context.codec(),
                "release-active",
                UiConfigReleaseService.FORM,
                "form-1",
                activeSnapshot);

        EntityForm current = form();
        current.setFormName("本地未发布表单");
        current.setRevision(9);
        current.setActiveReleaseId(active.getId());
        inherited.setStepsDocument(
                "[{\"stepCode\":\"ENTITY_DEFAULT_CHANGED\",\"strategy\":\"AFTER\"}]");
        when(context.formService().getById("form-1"))
                .thenReturn(current);
        Map<String, Object> currentSnapshot = context.service()
                .draftSnapshot(UiConfigReleaseService.FORM, "form-1");
        String currentHash = snapshotHash(
                context.codec(), currentSnapshot);

        when(context.formMapper().selectByIdForUpdate("form-1"))
                .thenReturn(current);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(active);
        when(context.formService().getById("form-1"))
                .thenReturn(current, published);
        when(context.formService().restoreFormForRelease(
                any(EntityForm.class),
                org.mockito.ArgumentMatchers.eq(9)))
                .thenReturn(published);

        UiConfigDraftDiscardResultDTO result = context.service()
                .discardDraft(
                        UiConfigReleaseService.FORM,
                        "form-1",
                        discardRequest(
                                9,
                                currentHash,
                                active.getId()));

        assertTrue(result.isRemainingChanged());
        assertTrue(result.isDependencyChanged());
        assertFalse(result.getDraftHash().equals(
                result.getPublishedHash()));
    }

    @Test
    void discardDraftRejectsConfigurationWithoutPublishedBaseline() {
        TestContext context = context();
        EntityForm owner = form();
        owner.setActiveReleaseId(null);
        when(context.formMapper().selectByIdForUpdate("form-1"))
                .thenReturn(owner);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(null);

        BusinessConflictException exception = assertThrows(
                BusinessConflictException.class,
                () -> context.service().discardDraft(
                        UiConfigReleaseService.FORM,
                        "form-1",
                        discardRequest(9, "draft-hash", "release-missing")));

        assertEquals(
                "UI_CONFIG_ACTIVE_RELEASE_REQUIRED",
                exception.getErrorCode());
    }

    @Test
    void eventBindingReleaseRestoreReusesPublishedStableId() {
        ObjectMapper objectMapper =
                new ObjectMapper().findAndRegisterModules();
        JsonDocumentCodec codec = new JsonDocumentCodec(objectMapper);
        UiEventBindingMapper mapper = mock(UiEventBindingMapper.class);
        UiEventBindingSnapshotService service =
                new UiEventBindingSnapshotService(
                        mapper,
                        mock(UiExtensionDefinitionMapper.class),
                        mock(UiInterfaceExtensionService.class),
                        codec);
        when(mapper.findByOwnerForUpdate("FORM", "form-1"))
                .thenReturn(List.of());

        service.restoreLocalBindingsForRelease(
                "FORM",
                "form-1",
                List.of(Map.of(
                        "id", "published-binding-id",
                        "ownerType", "FORM",
                        "ownerId", "form-1",
                        "targetType", "OWNER",
                        "targetKey", "",
                        "eventCode", "FORM_OPEN",
                        "inheritanceMode", "INHERIT",
                        "steps", List.of())));

        ArgumentCaptor<UiEventBinding> captor =
                ArgumentCaptor.forClass(UiEventBinding.class);
        verify(mapper).deleteByOwner("FORM", "form-1");
        verify(mapper).insert(captor.capture());
        assertEquals(
                "published-binding-id",
                captor.getValue().getId());
        assertEquals(1, captor.getValue().getRevision());
    }

    @Test
    @SuppressWarnings("unchecked")
    void listDraftSnapshotPinsExplicitTargetFormRelease() {
        TestContext context = context();
        EntityListConfigDTO list = new EntityListConfigDTO();
        list.setId("list-1");
        list.setEntityId("entity-1");
        list.setToolbarConfig(List.of(Map.of(
                "key", "create",
                "type", "built-in",
                "targetFormId", "form-2")));
        list.setRowActionConfig(List.of());
        when(context.listConfigService().findById("list-1"))
                .thenReturn(list);

        EntityForm targetForm = new EntityForm();
        targetForm.setId("form-2");
        targetForm.setEntityId("entity-1");
        targetForm.setStatus(1);
        targetForm.setActiveReleaseId("form-release-3");
        when(context.formMapper().selectById("form-2"))
                .thenReturn(targetForm);
        UiConfigRelease formRelease = new UiConfigRelease();
        formRelease.setId("form-release-3");
        formRelease.setConfigType(UiConfigReleaseService.FORM);
        formRelease.setConfigId("form-2");
        formRelease.setVersion(3);
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-2")).thenReturn(formRelease);

        Map<String, Object> snapshot = ReflectionTestUtils.invokeMethod(
                context.service(),
                "buildDraftSnapshot",
                UiConfigReleaseService.LIST,
                "list-1");
        Map<String, Object> snapshotList =
                (Map<String, Object>) snapshot.get("list");
        Map<String, Object> button =
                (Map<String, Object>) ((List<?>) snapshotList.get(
                        "toolbarConfig")).get(0);

        assertNull(button.get("targetFormReleaseId"));
        assertNull(button.get("targetFormReleaseVersion"));
    }

    /**
     * 测试与历史发布比较时忽略草稿修订号与时间戳字段：
     * 验证 revision/activeReleaseId/updatedAt/updateTime 不一致时仍判定为未变更。
     */
    @Test
    void ignoresDraftRevisionsAndTimestampsWhenComparingLegacyRelease() {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        JsonDocumentCodec codec = new JsonDocumentCodec(objectMapper);
        UiConfigReleaseMapper releaseMapper = mock(UiConfigReleaseMapper.class);
        EntityFormService formService = mock(EntityFormService.class);
        EntityForm form = form();
        when(formService.getById("form-1")).thenReturn(form);

        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        UiConfigReleaseService service = new UiConfigReleaseService(
                releaseMapper,
                mock(UiConfigReleaseAuditMapper.class),
                new UiConfigInterfaceReferenceValidator(
                        mock(UiExtensionDefinitionMapper.class),
                        codec, mock(EntityFieldMapper.class), mock(SysDictPort.class)),
                new UiEventBindingSnapshotService(
                        mock(UiEventBindingMapper.class),
                        mock(UiExtensionDefinitionMapper.class),
                        mock(UiInterfaceExtensionService.class),
                        codec),
                new UiConfigSnapshotSupport(codec, objectMapper),
                mock(UiComponentTemplateMapper.class),
                mock(UiComponentTemplateVersionMapper.class),
                mock(EntityFormMapper.class),
                mock(EntityListConfigMapper.class),
                mock(EntityDefinitionMapper.class),
                formService,
                mock(EntityFormNodeService.class),
                mock(EntityFormConfigurationValidator.class),
                mock(UiExtensionDefinitionService.class),
                mock(EntityListConfigService.class),
                mock(EntityListConfigurationValidator.class),
                new UiConfigSemanticPatchService(codec),
                mock(UiConfigurationAccessService.class),

                mock(FormSubmissionTraceService.class),
                codec,
                objectMapper,
                mock(ConfigMigrationAssetPort.class));
        attachViewCompositionService(service);

        Map<String, Object> legacySnapshot = objectMapper.convertValue(
                service.draftSnapshot(UiConfigReleaseService.FORM, "form-1"),
                Map.class);
        ((Map<String, Object>) legacySnapshot.get("form"))
                .put("revision", 1);
        ((Map<String, Object>) legacySnapshot.get("form"))
                .put("activeReleaseId", null);
        ((Map<String, Object>) ((List<?>) legacySnapshot.get("nodes")).get(0))
                .put("revision", 1);
        ((Map<String, Object>) ((List<?>) legacySnapshot.get("nodes")).get(0))
                .put("updatedAt", "2026-01-01T00:00:00");
        ((Map<String, Object>) ((List<?>) legacySnapshot.get("legacyFields")).get(0))
                .put("updateTime", "2026-01-01T00:00:00");

        String releaseDocument = codec.canonicalize(
                codec.write(legacySnapshot, "测试历史发布快照"),
                "测试历史发布快照");
        UiConfigRelease release = new UiConfigRelease();
        release.setSnapshotDocument(releaseDocument);
        release.setContentHash(sha256(releaseDocument));
        when(releaseMapper.findActive(UiConfigReleaseService.FORM, "form-1"))
                .thenReturn(release);

        UiConfigDiffDTO diff = service.diff(
                UiConfigReleaseService.FORM, "form-1");
        Map<String, Object> draftField = (Map<String, Object>) (
                (List<?>) service.draftSnapshot(
                        UiConfigReleaseService.FORM, "form-1")
                        .get("legacyFields")).get(0);
        Map<String, Object> draftForm = (Map<String, Object>)
                service.draftSnapshot(
                        UiConfigReleaseService.FORM,
                        "form-1").get("form");

        assertFalse(diff.isChanged(), diff.toString());
        assertTrue(diff.getChangedSections().isEmpty());
        assertEquals("实体字段名称", draftField.get("fieldName"));
        assertEquals("STRING", draftField.get("fieldType"));
        assertEquals("{}", draftField.get("componentProps"));
        assertEquals(
                "{\"FORM_INIT\":{\"serviceId\":\"source-init\","
                        + "\"operationCode\":\"initializeForm\"}}",
                draftForm.get("dataSourceBindingsDocument"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void ignoresMissingVersusEmptyComponentPropsInDiff() {
        TestContext context = context();
        EntityForm form = form();
        form.setFields(List.of());
        when(context.formService().getById("form-1")).thenReturn(form);

        Map<String, Object> activeSnapshot = context.codec().readObject(
                context.codec().write(
                        context.service().draftSnapshot(
                                UiConfigReleaseService.FORM,
                                "form-1"),
                        "测试空组件属性快照"),
                "测试空组件属性快照");
        Map<String, Object> activeNode =
                (Map<String, Object>) ((List<?>) activeSnapshot.get(
                        "nodes")).get(0);
        Map<String, Object> activeProps = context.codec().readObject(
                String.valueOf(activeNode.get("propsDocument")),
                "测试节点属性");
        activeProps.put("componentProps", new LinkedHashMap<>());
        activeNode.put(
                "propsDocument",
                context.codec().write(activeProps, "测试节点属性"));
        Map<String, Object> activeField =
                (Map<String, Object>) ((List<?>) activeSnapshot.get(
                        "legacyFields")).get(0);
        activeField.put("componentProps", "{}");

        String releaseDocument = context.codec().canonicalize(
                context.codec().write(
                        activeSnapshot,
                        "测试历史发布快照"),
                "测试历史发布快照");
        UiConfigRelease release = new UiConfigRelease();
        release.setSnapshotDocument(releaseDocument);
        release.setContentHash(sha256(releaseDocument));
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM,
                "form-1")).thenReturn(release);

        UiConfigDiffDTO diff = context.service().diff(
                UiConfigReleaseService.FORM,
                "form-1");

        assertFalse(diff.isChanged(), diff.toString());
        assertTrue(diff.getChangedSections().isEmpty());
        assertTrue(diff.getChangedItems().isEmpty());
    }

    /**
     * 测试在详细差分中报告节点的稳定移动（MOVED）：
     * 验证仅 parentId/orderKey 变化时被识别为 MOVED 且变更字段集合包含这两个字段。
     */
    @Test
    @SuppressWarnings("unchecked")
    void reportsStableNodeMoveInDetailedDiff() {
        TestContext context = context();
        EntityForm form = form();
        when(context.formService().getById("form-1")).thenReturn(form);
        Map<String, Object> activeSnapshot = new LinkedHashMap<>(
                context.service().draftSnapshot(
                        UiConfigReleaseService.FORM, "form-1"));
        List<Map<String, Object>> activeNodes = new ArrayList<>(
                (List<Map<String, Object>>) activeSnapshot.get("nodes"));
        Map<String, Object> movedNode = new LinkedHashMap<>(activeNodes.get(0));
        movedNode.put("parentId", "section-1");
        movedNode.put("orderKey", 100L);
        activeNodes.set(0, movedNode);
        activeSnapshot.put("nodes", activeNodes);

        String releaseDocument = context.codec().canonicalize(
                context.codec().write(
                        activeSnapshot,
                        "测试移动节点发布快照"),
                "测试移动节点发布快照");
        UiConfigRelease active = new UiConfigRelease();
        active.setSnapshotDocument(releaseDocument);
        active.setContentHash(sha256(releaseDocument));
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.FORM, "form-1"))
                .thenReturn(active);

        UiConfigDiffDTO diff = context.service().diff(
                UiConfigReleaseService.FORM, "form-1");

        assertTrue(diff.getChangedItems().stream().anyMatch(item ->
                "nodes".equals(item.getSection())
                        && "node-1".equals(item.getId())
                        && "MOVED".equals(item.getChangeType())
                        && item.getChangedFields().contains("parentId")
                        && item.getChangedFields().contains("orderKey")));
    }

    @Test
    void rejectsListHotfixPreview() {
        TestContext context = context();
        EntityListConfigDTO list = listConfig(5);
        when(context.listConfigService().findById("list-1"))
                .thenReturn(list);

        Map<String, Object> activeSnapshot =
                context.codec().readObject(
                        context.codec().write(
                                context.service().draftSnapshot(
                                        UiConfigReleaseService.LIST,
                                        "list-1"),
                                "测试列表热修复基线"),
                        "测试列表热修复基线");
        Map<String, Object> activeList =
                (Map<String, Object>) activeSnapshot.get("list");
        Map<String, Object> activeViewConfig =
                (Map<String, Object>) activeList.get("viewConfig");
        Map<String, Object> activeSearch =
                (Map<String, Object>) activeViewConfig.get("search");
        activeSearch.put("defaultVisibleCount", 3);
        UiConfigRelease active = release(
                context.codec(),
                "release-list-1",
                activeSnapshot);
        active.setConfigType(UiConfigReleaseService.LIST);
        active.setConfigId("list-1");
        active.setStatus("ACTIVE");
        when(context.releaseMapper().findActive(
                UiConfigReleaseService.LIST,
                "list-1")).thenReturn(active);

        UiConfigPublishRequest request = new UiConfigPublishRequest();
        request.setReleaseMode(UiConfigReleaseService.HOTFIX);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> context.service().publishPreview(
                        UiConfigReleaseService.LIST,
                        "list-1",
                        request));

        assertTrue(exception.getMessage().contains("热修复已取消"));
    }

    @Test
    void reportsInitialListDiffWhenNoActiveReleaseExists() {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        JsonDocumentCodec codec = new JsonDocumentCodec(objectMapper);
        UiConfigReleaseMapper releaseMapper = mock(UiConfigReleaseMapper.class);
        EntityListConfigService listConfigService =
                mock(EntityListConfigService.class);
        EntityListConfigDTO list = new EntityListConfigDTO();
        list.setId("list-1");
        list.setEntityId("entity-1");
        list.setEntityCode("demo_entity");
        list.setListKey("default");
        list.setListName("默认列表");
        list.setFields(List.of());
        when(listConfigService.findById("list-1")).thenReturn(list);
        when(releaseMapper.findActive(
                UiConfigReleaseService.LIST, "list-1")).thenReturn(null);

        UiConfigReleaseService service = new UiConfigReleaseService(
                releaseMapper,
                mock(UiConfigReleaseAuditMapper.class),
                new UiConfigInterfaceReferenceValidator(
                        mock(UiExtensionDefinitionMapper.class),
                        codec, mock(EntityFieldMapper.class), mock(SysDictPort.class)),
                new UiEventBindingSnapshotService(
                        mock(UiEventBindingMapper.class),
                        mock(UiExtensionDefinitionMapper.class),
                        mock(UiInterfaceExtensionService.class),
                        codec),
                new UiConfigSnapshotSupport(codec, objectMapper),
                mock(UiComponentTemplateMapper.class),
                mock(UiComponentTemplateVersionMapper.class),
                mock(EntityFormMapper.class),
                mock(EntityListConfigMapper.class),
                mock(EntityDefinitionMapper.class),
                mock(EntityFormService.class),
                mock(EntityFormNodeService.class),
                mock(EntityFormConfigurationValidator.class),
                mock(UiExtensionDefinitionService.class),
                listConfigService,
                mock(EntityListConfigurationValidator.class),
                new UiConfigSemanticPatchService(codec),
                mock(UiConfigurationAccessService.class),

                mock(FormSubmissionTraceService.class),
                codec,
                objectMapper,
                mock(ConfigMigrationAssetPort.class));
        attachViewCompositionService(service);

        UiConfigDiffDTO diff = service.diff(
                UiConfigReleaseService.LIST, "list-1");

        assertTrue(diff.isChanged());
        assertTrue(diff.getChangedItems().stream().anyMatch(item ->
                "list".equals(item.getSection())));
    }

    /**
     * 测试快照内容哈希与存储哈希不一致时拒绝激活：
     * 验证抛出 IllegalArgumentException 且消息包含"完整性校验失败"。
     */
    @Test
    void rejectsPublicationWhenSnapshotHashDoesNotMatch() {
        TestContext context = context();
        UiConfigRelease release = release(
                context.codec(),
                "release-1",
                formSnapshot(List.of(node("field", null, "FIELD"))));
        release.setContentHash("tampered-hash");
        when(context.releaseMapper().selectById("release-1")).thenReturn(release);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validateCurrentCandidate(context, release));

        assertTrue(exception.getMessage().contains("完整性校验失败"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(UiRuntimePurpose.class)
    void everyRuntimePurposeReadsCurrentConfiguration(UiRuntimePurpose purpose) {
        TestContext context = context();
        UiConfigRelease current = release(context.codec(), "current-hash",
                formSnapshot(List.of(node("current-section", null, "SECTION"))));
        when(context.releaseMapper().findActive("FORM", "form-1")).thenReturn(current);
        ResolvedEntityFormRelease result = context.service().resolveRuntimeFormRelease("form-1", "old-version-id", 99,
                new UiRuntimeResolutionContext(purpose, "history-1", "node-1"));
        assertEquals("current-hash", result.releaseId());
        assertEquals("current-section", result.form().getNodes().get(0).getId());
        assertFalse(result.hotfixApplied());
        verify(context.releaseMapper(), never()).selectById("old-version-id");
    }

    @Test
    void formHistoryActivationAndHotfixAreRetired() {
        TestContext context = context();
        assertThrows(IllegalArgumentException.class, () -> context.service().activate("FORM", "form-1", "old-id"));
        UiConfigPublishRequest request = new UiConfigPublishRequest(); request.setReleaseMode("HOTFIX");
        assertThrows(IllegalArgumentException.class, () -> context.service().publish("FORM", "form-1", request));
    }

    @Test
    void unsignedRuntimeRequestCannotReadHistoricalFormRelease() {
        TestContext context = context();
        UiConfigRelease active = release(
                context.codec(),
                "release-active",
                formSnapshot(List.of()));
        active.setVersion(2);
        active.setStatus("ACTIVE");
        when(context.releaseMapper().findActive("FORM", "form-1"))
                .thenReturn(active);

        BusinessConflictException exception = assertThrows(
                BusinessConflictException.class,
                () -> context.service().resolveAuthorizedRuntimeFormRelease("form-1", "stale-hash", Map.of()));

        assertEquals("FORM_CONFIGURATION_CHANGED", exception.getErrorCode());
    }

    @Test
    void activeRuntimeReleaseDoesNotExposePinnedProviderSnapshot() {
        TestContext context = context();
        Map<String, Object> snapshot = formSnapshot(List.of());
        snapshot.put("eventBindings", List.of(Map.of(
                "ownerType", "FORM",
                "ownerId", "form-1",
                "targetType", "BUTTON",
                "targetKey", "generate-report",
                "eventCode", "FORM_BUTTON_CLICK",
                "steps", List.of(Map.of(
                        "serviceId", "service-1",
                        "operationCode", "generate",
                        "operationSnapshotVersion", 1,
                        "executableSnapshot", "{\"configDocument\":\"secret\"}"))),
                Map.of("ownerType", "FORM", "ownerId", "form-1", "targetType", "OWNER",
                        "eventCode", "FORM_OPEN", "steps", List.of(Map.of("name", "新增回填"))),
                Map.of("ownerType", "ENTITY", "ownerId", "entity-1", "targetType", "OWNER",
                        "eventCode", "FORM_CLOSE", "steps", List.of(Map.of("name", "关闭通知")))));
        snapshot.put("viewCompositions", List.of(Map.of(
                "compositionKey", "legacy-related-content",
                "nested", Map.of(
                        "executableSnapshot", Map.of(
                                "configDocument", Map.of(
                                        "apiToken", "api-token-secret"))))));
        UiConfigRelease active = release(
                context.codec(), "release-active", snapshot);
        active.setVersion(2);
        active.setStatus("ACTIVE");
        when(context.releaseMapper().findActive("FORM", "form-1"))
                .thenReturn(active);

        Map<String, Object> result = context.service().runtimeFormRelease(
                "form-1", Map.of());

        Map<?, ?> runtimeSnapshot = (Map<?, ?>)
                result.get("snapshotDocument");
        assertEquals(true, result.get("hasFormOpenBinding"));
        assertEquals(true, ((Map<?, ?>) runtimeSnapshot.get("form")).get("hasFormCloseBinding"));
        assertFalse(runtimeSnapshot.containsKey("eventBindings"));
        String serialized = String.valueOf(runtimeSnapshot);
        assertFalse(serialized.contains("executableSnapshot"));
        assertFalse(serialized.contains("configDocument"));
        assertFalse(serialized.contains("secret"));
        assertFalse(serialized.contains("api-token-secret"));
        assertTrue(active.getSnapshotDocument().contains(
                "api-token-secret"));
    }

    @Test
    void formDisableSuppressesInheritedCloseNotification() {
        TestContext context = context();
        Map<String, Object> snapshot = formSnapshot(List.of());
        snapshot.put("eventBindings", List.of(
                Map.of("ownerType", "ENTITY", "ownerId", "entity-1", "targetType", "OWNER",
                        "eventCode", "FORM_CLOSE", "steps", List.of(Map.of("name", "关闭通知"))),
                Map.of("ownerType", "FORM", "ownerId", "form-1", "targetType", "OWNER",
                        "eventCode", "FORM_CLOSE", "inheritanceMode", "DISABLE")));
        UiConfigRelease active = release(context.codec(), "release-active", snapshot);
        active.setStatus("ACTIVE");
        when(context.releaseMapper().findActive("FORM", "form-1")).thenReturn(active);

        Map<?, ?> runtimeSnapshot = (Map<?, ?>) context.service().runtimeFormRelease("form-1", Map.of()).get("snapshotDocument");
        assertEquals(false, ((Map<?, ?>) runtimeSnapshot.get("form")).get("hasFormCloseBinding"));
    }















    @Test
    void rejectsPublicationWhenTabIsOutsideTabSet() {
        TestContext context = context();
        UiConfigRelease release = release(
                context.codec(),
                "release-1",
                formSnapshot(List.of(node("tab", null, "TAB"))));
        when(context.releaseMapper().selectById("release-1")).thenReturn(release);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validateCurrentCandidate(context, release));

        assertTrue(exception.getMessage().contains("TAB 节点只能位于 TAB_SET"));
    }

    /**
     * 测试激活时节点嵌套层级超过 8 层被拒绝：
     * 验证抛出 IllegalArgumentException 且消息包含"不能超过 8 层"。
     */
    @Test
    void rejectsPublicationWhenSnapshotExceedsEightLevels() {
        TestContext context = context();
        List<Map<String, Object>> nodes = new ArrayList<>();
        String parentId = null;
        for (int index = 1; index <= 9; index++) {
            String id = "section-" + index;
            nodes.add(node(id, parentId, "SECTION"));
            parentId = id;
        }
        UiConfigRelease release = release(
                context.codec(), "release-1", formSnapshot(nodes));
        when(context.releaseMapper().selectById("release-1")).thenReturn(release);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validateCurrentCandidate(context, release));

        assertTrue(exception.getMessage().contains("不能超过 8 层"));
    }

    /**
     * 测试激活时叶子节点包含子节点被拒绝：
     * 验证抛出 IllegalArgumentException 且消息包含"不能直接包含"。
     */
    @Test
    void rejectsPublicationWhenLeafNodeContainsChild() {
        TestContext context = context();
        UiConfigRelease release = release(
                context.codec(),
                "release-1",
                formSnapshot(List.of(
                        node("text", null, "TEXT"),
                        node("field", "text", "FIELD"))));
        when(context.releaseMapper().selectById("release-1")).thenReturn(release);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validateCurrentCandidate(context, release));

        assertTrue(exception.getMessage().contains("不能直接包含"));
    }

    /**
     * 测试激活时已发布表单存在循环引用被拒绝：
     * 验证抛出 IllegalArgumentException 且消息包含"存在循环"。
     */
    @Test
    void rejectsPublicationWhenPublishedFormReferencesCycle() {
        TestContext context = context();
        UiConfigRelease target = release(
                context.codec(),
                "release-1",
                formSnapshot(List.of(referenceNode(
                        "reference-form-2", "form-2"))));
        UiConfigRelease formTwo = release(
                context.codec(),
                "release-2",
                formSnapshot(List.of(referenceNode(
                        "reference-form-1", "form-1"))));
        formTwo.setConfigId("form-2");
        when(context.releaseMapper().selectById("release-1")).thenReturn(target);
        when(context.releaseMapper().findActive("FORM", "form-2"))
                .thenReturn(formTwo);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validateCurrentCandidate(context, target));

        assertTrue(exception.getMessage().contains("存在循环"));
    }

    /**
     * 测试激活时跨表单嵌套层级超过 8 层被拒绝：
     * 验证抛出 IllegalArgumentException 且消息包含"跨表单嵌套层级不能超过 8 层"。
     */
    @Test
    void rejectsPublicationWhenPublishedFormReferencesExceedEightLevels() {
        TestContext context = context();
        UiConfigRelease target = release(
                context.codec(),
                "release-1",
                formSnapshot(List.of(referenceNode(
                        "reference-form-2", "form-2"))));
        when(context.releaseMapper().selectById("release-1")).thenReturn(target);
        for (int index = 2; index <= 8; index++) {
            UiConfigRelease referenced = release(
                    context.codec(),
                    "release-" + index,
                    formSnapshot(List.of(referenceNode(
                            "reference-form-" + (index + 1),
                            "form-" + (index + 1)))));
            referenced.setConfigId("form-" + index);
            when(context.releaseMapper().findActive(
                    "FORM", "form-" + index))
                    .thenReturn(referenced);
        }

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validateCurrentCandidate(context, target));

        assertTrue(exception.getMessage().contains("跨表单嵌套层级不能超过 8 层"));
    }

    @Test
    void rejectsPublicationWhenLegacySubListSnapshotHasNoPinnedRelease() {
        TestContext context = context();
        Map<String, Object> fieldNode =
                node("embedded-list", null, "FIELD");
        fieldNode.put(
                "propsDocument",
                context.codec().write(
                        Map.of(
                                "fieldCode", "embeddedList",
                                "fieldName", "子列表",
                                "fieldType", "SUB_LIST",
                                "componentType", "sub_list",
                                "componentProps", Map.of(
                                        "subListConfig", Map.of(
                                                "targetEntityId", "target-1",
                                                "targetEntityCode", "target_entity",
                                                "listKey", "default"))),
                        "测试子列表节点属性"));
        UiConfigRelease release = release(
                context.codec(),
                "release-sub-list",
                formSnapshot(List.of(fieldNode)));
        EntityDefinition target = new EntityDefinition();
        target.setId("target-1");
        target.setEntityCode("target_entity");
        EntityListConfig draftList = new EntityListConfig();
        draftList.setEntityId("target-1");
        draftList.setEntityCode("target_entity");
        draftList.setListKey("default");
        draftList.setPublishedVersion(0);
        when(context.releaseMapper().selectById("release-sub-list"))
                .thenReturn(release);
        when(context.entityDefinitionMapper().selectById("target-1"))
                .thenReturn(target);
        when(context.listConfigMapper().findByEntityIdAndListKey(
                "target-1",
                "default"))
                .thenReturn(draftList);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validateCurrentCandidate(context, release));

        assertTrue(exception.getMessage().contains("子列表实体字段已停用"));
    }

    @Test
    void validatesCurrentFormWithPinnedListRelease() {
        TestContext context = context();
        Map<String, Object> fieldNode =
                node("embedded-list-history", null, "FIELD");
        fieldNode.put(
                "propsDocument",
                context.codec().write(
                        Map.of(
                                "fieldCode", "embeddedList",
                                "fieldName", "子列表",
                                "fieldType", "SUB_LIST",
                                "componentType", "sub_list",
                                "componentProps", Map.of(
                                        "subListConfig", Map.of(
                                                "targetEntityId", "target-1",
                                                "targetEntityCode", "target_entity",
                                                "listKey", "default",
                                                "listId", "target-list-1",
                                                "listReleaseId", "target-list-release-1",
                                                "listReleaseVersion", 1))),
                        "测试历史子列表节点属性"));
        UiConfigRelease formRelease = release(
                context.codec(),
                "release-sub-list-history",
                formSnapshot(List.of(fieldNode)));
        EntityDefinition target = new EntityDefinition();
        target.setId("target-1");
        target.setEntityCode("target_entity");
        EntityListConfig targetList = new EntityListConfig();
        targetList.setId("target-list-1");
        targetList.setEntityId("target-1");
        targetList.setEntityCode("target_entity");
        targetList.setListKey("default");
        targetList.setPublishedVersion(2);
        targetList.setActiveReleaseId("target-list-release-2");
        UiConfigRelease historicalListRelease = release(
                context.codec(),
                "target-list-release-1",
                Map.of(
                        "list",
                        Map.of(
                                "id", "target-list-1",
                                "entityId", "target-1",
                                "entityCode", "target_entity",
                                "listKey", "default")));
        historicalListRelease.setConfigType("LIST");
        historicalListRelease.setConfigId("target-list-1");
        when(context.releaseMapper().selectById(
                "release-sub-list-history"))
                .thenReturn(formRelease);
        when(context.releaseMapper().selectById(
                "target-list-release-1"))
                .thenReturn(historicalListRelease);
        when(context.releaseMapper().update(any(), any()))
                .thenReturn(1);
        when(context.entityDefinitionMapper().selectById("target-1"))
                .thenReturn(target);
        when(context.listConfigMapper().findByEntityIdAndListKey(
                "target-1",
                "default"))
                .thenReturn(targetList);

        ReflectionTestUtils.invokeMethod(context.service(), "validateSubListReferences",
                context.codec().readObject(formRelease.getSnapshotDocument(), "测试子列表引用"));
        UiConfigRelease activated = formRelease;

        assertEquals("release-sub-list-history", activated.getId());

    }

    @Test
    @SuppressWarnings("unchecked")
    void formDraftSnapshotContainsFormScopedEntitySelectionBinding() {
        TestContext context = context();
        when(context.formService().getById("form-1"))
                .thenReturn(form());
        UiEventBinding binding = new UiEventBinding();
        binding.setId("binding-1");
        binding.setOwnerType("FORM");
        binding.setOwnerId("form-1");
        binding.setTargetType("FIELD");
        binding.setTargetKey("name");
        binding.setEventCode("ENTITY_SELECTED");
        binding.setInheritanceMode("INHERIT");
        binding.setStepsDocument(context.codec().write(
                List.of(Map.of(
                        "stepCode",
                        "ENTITY_SELECTION_FILL",
                        "strategy",
                        "AFTER",
                        "outputMapping",
                        List.of(Map.of(
                                "sourcePath",
                                "selection.data.phone",
                                "targetPath",
                                "form.phone")))),
                "测试选择后回填步骤"));
        binding.setRevision(3);
        when(context.eventBindingMapper().findForSnapshot(
                "FORM",
                "form-1",
                "entity-1"))
                .thenReturn(List.of(binding));

        Map<String, Object> snapshot =
                context.service().draftSnapshot(
                        UiConfigReleaseService.FORM,
                        "form-1");
        Map<String, Object> saved =
                (Map<String, Object>) ((List<?>) snapshot.get(
                        "eventBindings")).get(0);

        assertEquals("FORM", saved.get("ownerType"));
        assertEquals("form-1", saved.get("ownerId"));
        assertEquals("ENTITY_SELECTED", saved.get("eventCode"));
        assertEquals(
                "ENTITY_SELECTION_FILL",
                ((Map<String, Object>) ((List<?>) saved.get(
                        "steps")).get(0)).get("stepCode"));
    }

    @Test
    void standaloneEventRejectsClientSelectedHistoricalRelease() {
        TestContext context = context();
        UiConfigRelease active = release(
                context.codec(),
                "release-active",
                formSnapshot(List.of(labelNode("当前标题"))));
        active.setStatus("ACTIVE");
        when(context.releaseMapper().findActive(
                "FORM",
                "form-1"))
                .thenReturn(active);

        BusinessConflictException exception = assertThrows(
                BusinessConflictException.class,
                () -> context.service()
                        .resolveRuntimeEventSnapshot(
                                "form-1", "stale-hash", Map.of()));

        assertEquals(
                "FORM_CONFIGURATION_CHANGED",
                exception.getErrorCode());
    }

    @Test
    void projectsUiReleaseAuditWithNativeSourcePointer() {
        TestContext context = context();
        SystemOperationLogPort auditPort = mock(SystemOperationLogPort.class);
        ReflectionTestUtils.setField(
                context.service(), "auditPort", auditPort);

        UiConfigReleaseAudit nativeAudit = new UiConfigReleaseAudit();
        nativeAudit.setId("ui-audit-1");
        nativeAudit.setConfigType("FORM");
        nativeAudit.setConfigId("form-1");
        nativeAudit.setReleaseId("release-7");
        nativeAudit.setOperation("PUBLISH_STANDARD");
        nativeAudit.setRiskLevel("REVIEW");
        nativeAudit.setActorId("user-1");
        nativeAudit.setActorName("测试用户");
        nativeAudit.setTraceId("native-trace");

        try (OperationContextHolder.Scope ignored =
                     OperationContextHolder.open(
                             OperationContext.root(
                                     "operation-1", "http-trace-1"))) {
            ReflectionTestUtils.invokeMethod(
                    context.service(),
                    "recordUnifiedReleaseAudit",
                    nativeAudit);
        }

        ArgumentCaptor<SystemAuditEvent> captor =
                ArgumentCaptor.forClass(SystemAuditEvent.class);
        verify(auditPort).record(captor.capture());
        SystemAuditEvent event = captor.getValue();
        assertEquals("operation-1", event.operationId());
        assertEquals("http-trace-1", event.traceId());
        assertEquals("UI_CONFIG_RELEASE", event.targetType());
        assertEquals("release-7", event.targetId());
        assertEquals("UI_CONFIG_RELEASE_AUDIT",
                event.sourcePointer().sourceType());
        assertEquals("ui-audit-1",
                event.sourcePointer().sourceId());
        assertEquals("ui-audit-1",
                event.sourcePointer().sourceEventId());
        assertEquals("HIGH", event.riskLevel().name());
        assertNull(event.beforeData());
        assertNull(event.afterData());
    }

    /** 构造测试上下文，装配被测服务与各 Mock 依赖 */
    @Test
    void revalidatesOnlyAffectedCurrentFormsAndHistoricalListsAfterFormOverwrite() {
        TestContext context = context();
        Map<String,Object> formSnapshot = Map.of("configType","FORM", "form",Map.of("id","parent","entityId","entity-1"),
                "viewCompositions",List.of(Map.of("compositionKey","child","config",Map.of("target",Map.of("contentType","FORM","contentId","child")))));
        Map<String,Object> listSnapshot = Map.of("configType","LIST", "list",Map.of("id","list-parent","entityId","entity-1"),
                "viewCompositions",List.of(Map.of("compositionKey","child","config",Map.of("target",Map.of("contentType","FORM","contentId","child")))));
        Map<String,Object> unrelated = Map.of("configType","FORM", "form",Map.of("id","legacy","entityId","entity-1"),
                "viewCompositions",List.of(Map.of("compositionKey","old-reference","config",Map.of(
                        "relation",Map.of("type","REFERENCE_FIELD"),"target",Map.of("contentType","FORM","contentId","other")))));
        when(context.releaseMapper().findCurrentForms()).thenReturn(List.of(
                configRelease(context.codec(),"parent-hash","FORM","parent",formSnapshot),
                configRelease(context.codec(),"legacy-hash","FORM","legacy",unrelated)));
        when(context.releaseMapper().selectList(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(List.of(configRelease(context.codec(),"old-list","LIST","list-parent",listSnapshot)));
        ReflectionTestUtils.invokeMethod(context.service(),"validateCurrentCompositionDependents","child");
        verify(context.viewCompositionService()).revalidateCurrentFormDependencies("FORM","parent",formSnapshot);
        verify(context.viewCompositionService()).revalidateCurrentFormDependencies("LIST","list-parent",listSnapshot);
        verify(context.viewCompositionService(),never()).revalidateCurrentFormDependencies(eq("FORM"),eq("legacy"),any());
        verify(context.viewCompositionService(),never()).validateReleaseSnapshot(any(),any(),any());
    }

    @Test
    void dependencyScopeFollowsPinnedListHistoryAndStopsNavigationCycles() {
        TestContext context = context();
        Map<String,Object> parent = compositionOwner("FORM","parent",List.of(compositionTarget("LIST","list-parent","old-list")));
        Map<String,Object> unrelated = compositionOwner("FORM","unrelated",List.of(compositionTarget("LIST","list-parent","new-list")));
        Map<String,Object> oldList = compositionOwner("LIST","list-parent",List.of(
                compositionTarget("FORM","child",null),compositionTarget("FORM","parent",null)));
        Map<String,Object> newList = compositionOwner("LIST","list-parent",List.of(compositionTarget("FORM","other",null)));
        when(context.releaseMapper().findCurrentForms()).thenReturn(List.of(
                configRelease(context.codec(),"parent-hash","FORM","parent",parent),
                configRelease(context.codec(),"unrelated-hash","FORM","unrelated",unrelated)));
        when(context.releaseMapper().selectList(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(List.of(configRelease(context.codec(),"old-list","LIST","list-parent",oldList),
                        configRelease(context.codec(),"new-list","LIST","list-parent",newList)));
        ReflectionTestUtils.invokeMethod(context.service(),"validateCurrentCompositionDependents","child");
        verify(context.viewCompositionService()).revalidateCurrentFormDependencies("FORM","parent",parent);
        verify(context.viewCompositionService()).revalidateCurrentFormDependencies("LIST","list-parent",oldList);
        verify(context.viewCompositionService(),never()).revalidateCurrentFormDependencies("FORM","unrelated",unrelated);
        verify(context.viewCompositionService(),never()).revalidateCurrentFormDependencies("LIST","list-parent",newList);
    }

    @Test
    void affectedDependencyFailureStillAbortsFormPublication() {
        TestContext context = context();
        Map<String,Object> parent = compositionOwner("FORM","parent",List.of(compositionTarget("FORM","child",null)));
        when(context.releaseMapper().findCurrentForms()).thenReturn(List.of(configRelease(context.codec(),"parent-hash","FORM","parent",parent)));
        org.mockito.Mockito.doThrow(new IllegalArgumentException("目标表单参数映射已失效"))
                .when(context.viewCompositionService()).revalidateCurrentFormDependencies("FORM","parent",parent);
        assertThrows(IllegalArgumentException.class, () -> ReflectionTestUtils.invokeMethod(
                context.service(),"validateCurrentCompositionDependents","child"));
    }

    private Map<String,Object> compositionOwner(String type,String id,List<Map<String,Object>> items) {
        return Map.of("configType",type,type.toLowerCase(java.util.Locale.ROOT),Map.of("id",id,"entityId","entity-1"),"viewCompositions",items);
    }

    private Map<String,Object> compositionTarget(String type,String id,String releaseId) {
        Map<String,Object> target = new LinkedHashMap<>(Map.of("contentType",type,"contentId",id));
        if (releaseId != null) target.put("releaseId",releaseId);
        return Map.of("compositionKey",id,"config",Map.of("target",target));
    }

    private TestContext context() {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        JsonDocumentCodec codec = new JsonDocumentCodec(objectMapper);
        UiConfigReleaseMapper releaseMapper = mock(UiConfigReleaseMapper.class);

        UiComponentTemplateMapper templateMapper =
                mock(UiComponentTemplateMapper.class);
        UiComponentTemplateVersionMapper templateVersionMapper =
                mock(UiComponentTemplateVersionMapper.class);
        EntityFormService formService = mock(EntityFormService.class);
        EntityListConfigService listConfigService =
                mock(EntityListConfigService.class);
        EntityFormMapper formMapper = mock(EntityFormMapper.class);
        EntityListConfigMapper listConfigMapper =
                mock(EntityListConfigMapper.class);
        EntityDefinitionMapper entityDefinitionMapper =
                mock(EntityDefinitionMapper.class);

        UiEventBindingMapper eventBindingMapper =
                mock(UiEventBindingMapper.class);
        UiExtensionDefinitionMapper dataSourceDefinitionMapper =
                mock(UiExtensionDefinitionMapper.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        when(formMapper.selectByIdForUpdate("form-1"))
                .thenReturn(form());
        when(formMapper.update(any(), any())).thenReturn(1);
        when(listConfigMapper.update(any(), any())).thenReturn(1);
        UiConfigReleaseService service = new UiConfigReleaseService(
                releaseMapper,
                mock(UiConfigReleaseAuditMapper.class),
                new UiConfigInterfaceReferenceValidator(
                        dataSourceDefinitionMapper,
                        codec, mock(EntityFieldMapper.class), mock(SysDictPort.class)),
                new UiEventBindingSnapshotService(
                        eventBindingMapper,
                        dataSourceDefinitionMapper,
                        dataSourceService,
                        codec),
                new UiConfigSnapshotSupport(codec, objectMapper),
                templateMapper,
                templateVersionMapper,
                formMapper,
                listConfigMapper,
                entityDefinitionMapper,
                formService,
                mock(EntityFormNodeService.class),
                mock(EntityFormConfigurationValidator.class),
                mock(UiExtensionDefinitionService.class),
                listConfigService,
                mock(EntityListConfigurationValidator.class),
                new UiConfigSemanticPatchService(codec),
                mock(UiConfigurationAccessService.class),

                mock(FormSubmissionTraceService.class),
                codec,
                objectMapper,
                mock(ConfigMigrationAssetPort.class));
        ReflectionTestUtils.setField(service, "formPublishedMapper",
                mock(com.workflow.entity.form.infrastructure.persistence.mapper.EntityFormPublishedMapper.class));
        UiViewCompositionService viewCompositionService =
                attachViewCompositionService(service);
        ReflectionTestUtils.setField(
                service,
                "listActionConfigService",
                new EntityListActionConfigService(
                        objectMapper,
                        entityDefinitionMapper,
                        listConfigMapper,
                        mock(EntityListRelationalConfigService.class),
                        new EntityListActionRulePolicy(
                                objectMapper, List.of()),
                        List.of()));
        return new TestContext(
                service,
                releaseMapper,
                templateMapper,
                templateVersionMapper,
                formService,
                listConfigService,
                formMapper,
                listConfigMapper,
                entityDefinitionMapper,
                eventBindingMapper,
                dataSourceDefinitionMapper,
                dataSourceService,

                viewCompositionService,
                codec);
    }

    /**
     * 显式装配发布生命周期所需的关联内容服务。测试默认没有关联内容，因此
     * snapshot 返回空数组；依赖重钉定保持输入，避免用缺失依赖掩盖生产故障。
     */
    private UiViewCompositionService attachViewCompositionService(
            UiConfigReleaseService service) {
        UiViewCompositionService viewCompositionService =
                mock(UiViewCompositionService.class);
        when(viewCompositionService.snapshot(any(), any()))
                .thenReturn(List.of());
        when(viewCompositionService.draftSnapshot(any(), any()))
                .thenReturn(List.of());
        when(viewCompositionService
                .normalizeSnapshotForCurrentDependencies(any()))
                .thenAnswer(invocation -> {
                    List<Map<String, Object>> items =
                            invocation.getArgument(0);
                    return items == null ? List.of() : List.copyOf(items);
                });
        ReflectionTestUtils.setField(
                service,
                "viewCompositionService",
                viewCompositionService);
        return viewCompositionService;
    }

    private Map<String, Object> eventBindingSnapshot(
            String targetPath) {
        return Map.of(
                "id", "binding-1",
                "ownerType", "FORM",
                "ownerId", "form-1",
                "targetType", "FIELD",
                "targetKey", "customerId",
                "eventCode", "ENTITY_SELECTED",
                "inheritanceMode", "INHERIT",
                "steps", List.of(Map.of(
                        "stepCode",
                        "ENTITY_SELECTION_FILL",
                        "strategy",
                        "AFTER",
                        "outputMapping",
                        List.of(Map.of(
                                "sourcePath",
                                "selection.data.phone",
                                "targetPath",
                                targetPath)))));
    }

    @SuppressWarnings("unchecked")
    private String firstSelectionTarget(
            Map<String, Object> snapshot) {
        Map<String, Object> binding =
                (Map<String, Object>) ((List<?>) snapshot.get(
                        "eventBindings")).get(0);
        Map<String, Object> step =
                (Map<String, Object>) ((List<?>) binding.get(
                        "steps")).get(0);
        Map<String, Object> mapping =
                (Map<String, Object>) ((List<?>) step.get(
                        "outputMapping")).get(0);
        return String.valueOf(mapping.get("targetPath"));
    }



    /** 构造一个带完整性哈希的发布记录用于激活/解析测试 */
    private UiConfigRelease release(
            JsonDocumentCodec codec,
            String releaseId,
            Map<String, Object> snapshot) {
        String document = codec.canonicalize(
                codec.write(snapshot, "测试发布快照"), "测试发布快照");
        UiConfigRelease release = new UiConfigRelease();
        release.setId(releaseId);
        release.setConfigType("FORM");
        release.setConfigId("form-1");
        release.setVersion(1);
        release.setStatus("INACTIVE");
        release.setSnapshotDocument(document);
        release.setContentHash(sha256(document));
        return release;
    }

    private UiConfigRelease configRelease(
            JsonDocumentCodec codec,
            String releaseId,
            String configType,
            String configId,
            Map<String, Object> snapshot) {
        String document = codec.canonicalize(
                codec.write(snapshot, "测试发布快照"),
                "测试发布快照");
        UiConfigRelease release = new UiConfigRelease();
        release.setId(releaseId);
        release.setConfigType(configType);
        release.setConfigId(configId);
        release.setVersion(3);
        release.setStatus("ACTIVE");
        release.setReleaseMode(UiConfigReleaseService.STANDARD);
        release.setSnapshotDocument(document);
        release.setContentHash(sha256(document));
        return release;
    }

    private String snapshotHash(
            JsonDocumentCodec codec,
            Map<String, Object> snapshot) {
        return sha256(codec.canonicalize(
                codec.write(snapshot, "测试草稿快照"),
                "测试草稿快照"));
    }

    private UiConfigDraftDiscardRequest discardRequest(
            int revision,
            String draftHash,
            String activeReleaseId) {
        UiConfigDraftDiscardRequest request =
                new UiConfigDraftDiscardRequest();
        request.setExpectedRevision(revision);
        request.setExpectedDraftHash(draftHash);
        request.setExpectedActiveReleaseId(activeReleaseId);
        request.setReason("测试撤销未发布修改");
        return request;
    }

    private UiEventBinding inheritedBinding(String stepsDocument) {
        UiEventBinding binding = new UiEventBinding();
        binding.setId("entity-binding-1");
        binding.setOwnerType("ENTITY");
        binding.setOwnerId("entity-1");
        binding.setTargetType("OWNER");
        binding.setTargetKey("");
        binding.setEventCode("FORM_OPEN");
        binding.setInheritanceMode("INHERIT");
        binding.setStepsDocument(stepsDocument);
        binding.setRevision(1);
        binding.setEnabled(true);
        binding.setDeleted(0);
        return binding;
    }

    /** 构造一个包含表单与指定节点列表的发布快照 Map */
    private Map<String, Object> formSnapshot(List<Map<String, Object>> nodes) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("id", "form-1");
        form.put("entityId", "entity-1");
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion", 1);
        snapshot.put("configType", "FORM");
        snapshot.put("form", form);
        snapshot.put("nodes", nodes);
        snapshot.put("legacyFields", List.of());
        return snapshot;
    }

    /** 构造启用按钮及其按钮级事件链，供主处理数量发布校验复用。 */
    private Map<String, Object> formButtonActionSnapshot(
            List<Map<String, Object>> steps) {
        return formButtonActionSnapshotWithBindings(List.of(Map.of(
                "ownerType", "FORM",
                "ownerId", "form-1",
                "targetType", "BUTTON",
                "targetKey", "generate_report",
                "eventCode", "FORM_BUTTON_CLICK",
                "inheritanceMode", "INHERIT",
                "steps", steps)));
    }

    /** 构造启用按钮及指定的多层事件绑定，供继承链发布校验复用。 */
    private Map<String, Object> formButtonActionSnapshotWithBindings(
            List<Map<String, Object>> eventBindings) {
        EntityForm form = form();
        form.setViewConfig("""
                {"actionBar":{"version":1,"customButtons":[{
                  "key":"generate_report","label":"生成报告",
                  "enabled":true,"placement":"FOOTER",
                  "perm":"entity:expense:generate-report"
                }]}}
                """);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("form", form);
        snapshot.put("nodes", List.of());
        snapshot.put("eventBindings", eventBindings);
        return snapshot;
    }

    /** 构造可在当前接口服务已漂移后独立校验的表单按钮 v1 发布制品。 */
    private Map<String, Object> pinnedFormButtonSnapshot() {
        Map<String, Object> snapshot = formSnapshot(List.of());
        @SuppressWarnings("unchecked")
        Map<String, Object> form = (Map<String, Object>) snapshot.get("form");
        form.put("viewConfig", """
                {"actionBar":{"version":1,"customButtons":[{
                  "key":"generate","label":"生成报告","enabled":true,
                  "placement":"FOOTER","perm":"entity:expense:generate",
                  "modes":["edit"]
                }]}}
                """);
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("strategy", "REPLACE");
        step.put("serviceId", "service-removed");
        step.put("operationCode", "generate");
        step.put("operationSnapshotVersion", 1);
        step.put("sourceCode", "REPORT_PROVIDER");
        step.put("serviceRevision", 7);
        step.put("executableSnapshot", "pinned-operation-document");
        step.put("definitionHash", "a".repeat(64));
        step.put("bindingOwnerType", "FORM");
        step.put("bindingOwnerId", "form-1");
        step.put("bindingTargetType", "BUTTON");
        step.put("bindingTargetKey", "generate");
        snapshot.put("eventBindings", List.of(Map.of(
                "ownerType", "FORM",
                "ownerId", "form-1",
                "targetType", "BUTTON",
                "targetKey", "generate",
                "eventCode", "FORM_BUTTON_CLICK",
                "inheritanceMode", "REPLACE",
                "steps", List.of(step))));
        return snapshot;
    }

    private EntityListConfigDTO listConfig(int defaultVisibleCount) {
        Map<String, Object> search = new LinkedHashMap<>();
        search.put("defaultVisibleCount", defaultVisibleCount);
        Map<String, Object> viewConfig = new LinkedHashMap<>();
        viewConfig.put("search", search);
        EntityListConfigDTO list = new EntityListConfigDTO();
        list.setId("list-1");
        list.setEntityId("entity-1");
        list.setEntityCode("demo_entity");
        list.setListKey("default");
        list.setListName("默认列表");
        list.setViewConfig(viewConfig);
        list.setFields(List.of());
        list.setToolbarConfig(List.of(listButton(
                "toolbar-create",
                "create",
                "新增数据",
                "entity:demo_entity:create",
                1,
                1_000_000L)));
        list.setRowActionConfig(List.of(listButton(
                "row-view",
                "view",
                "查看",
                "entity:demo_entity:view",
                1,
                1_000_000L)));
        return list;
    }

    private Map<String, Object> listButton(
            String id,
            String key,
            String label,
            String permission,
            int sort,
            long orderKey) {
        Map<String, Object> button = new LinkedHashMap<>();
        button.put("id", id);
        button.put("key", key);
        button.put("type", "built-in");
        button.put("label", label);
        button.put("buttonType", "primary");
        button.put("link", false);
        button.put("perm", permission);
        button.put("sort", sort);
        button.put("enabled", true);
        button.put("orderKey", orderKey);
        return button;
    }

    /** 构造一个表单节点 Map，含 id、parentId、nodeType 等基础字段 */
    private Map<String, Object> node(
            String id,
            String parentId,
            String nodeType) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put("formId", "form-1");
        node.put("parentId", parentId);
        node.put("nodeKey", id.replace('-', '_'));
        node.put("nodeType", nodeType);
        node.put("bindingType", "NONE");
        node.put("orderKey", 1_000_000);
        return node;
    }

    private Map<String, Object> labelNode(String label) {
        Map<String, Object> node =
                node("field", null, "FIELD");
        node.put(
                "propsDocument",
                "{\"label\":\"" + label + "\"}");
        return node;
    }

    /** 构造一个引用已发布表单的 SUB_FORM 节点 Map */
    private Map<String, Object> referenceNode(
            String id,
            String publishedFormId) {
        Map<String, Object> node = node(id, null, "SUB_FORM");
        node.put(
                "propsDocument",
                "{\"publishedFormId\":\"" + publishedFormId + "\"}");
        return node;
    }

    /** 计算字符串的 SHA-256 十六进制哈希，用于模拟发布快照的完整性哈希 */
    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** 测试上下文记录，聚合被测服务与核心 Mock 依赖以便在各用例复用 */
    /** 发布前执行同样的完整性和结构检查，已取消的历史激活不再作为测试入口。 */
    private UiConfigRelease validateCurrentCandidate(TestContext context, UiConfigRelease release) {
        Map<String, Object> snapshot = ReflectionTestUtils.invokeMethod(context.service(), "verifiedSnapshot", release);
        ReflectionTestUtils.invokeMethod(context.service(), "validateForPublish", "FORM", "form-1", snapshot);
        return release;
    }

    private record TestContext(
            UiConfigReleaseService service,
            UiConfigReleaseMapper releaseMapper,
            UiComponentTemplateMapper templateMapper,
            UiComponentTemplateVersionMapper templateVersionMapper,
            EntityFormService formService,
            EntityListConfigService listConfigService,
            EntityFormMapper formMapper,
            EntityListConfigMapper listConfigMapper,
            EntityDefinitionMapper entityDefinitionMapper,
            UiEventBindingMapper eventBindingMapper,
            UiExtensionDefinitionMapper dataSourceDefinitionMapper,
            UiInterfaceExtensionService dataSourceService,

            UiViewCompositionService viewCompositionService,
            JsonDocumentCodec codec) {
    }

    /** 构造包含字段与节点的标准测试表单 fixture */
    private EntityForm form() {
        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        form.setFormName("测试表单");
        form.setFormKey("test_form");
        form.setLayoutType("grid");
        form.setRevision(9);
        form.setActiveReleaseId("release-1");
        form.setDataSourceBindingsDocument(
                "{\"FORM_INIT\":{\"serviceId\":\"source-init\","
                        + "\"operationCode\":\"initializeForm\"}}");

        EntityFormField field = new EntityFormField();
        field.setId("node-1");
        field.setFormId("form-1");
        field.setFieldId("field-1");
        field.setFieldCode("name");
        field.setFieldName("实体字段名称");
        field.setFieldLabel("名称");
        field.setFieldType("STRING");
        field.setComponentType("input");
        field.setComponentProps("{}");
        field.setGridSpan(24);
        field.setSortOrder(0);
        field.setUpdateTime(LocalDateTime.now());
        form.setFields(List.of(field));

        EntityFormNode node = new EntityFormNode();
        node.setId("node-1");
        node.setFormId("form-1");
        node.setNodeKey("name");
        node.setNodeType("FIELD");
        node.setBindingType("ENTITY_FIELD");
        node.setBindingRef("name");
        node.setPropsDocument(
                "{\"fieldId\":\"field-1\",\"fieldCode\":\"name\","
                        + "\"label\":\"名称\",\"componentType\":\"input\","
                        + "\"gridSpan\":24}");
        node.setOrderKey(1_000_000L);
        node.setRevision(7);
        node.setUpdatedAt(LocalDateTime.now());
        form.setNodes(List.of(node));
        return form;
    }

    /** 构造可通过发布接口引用校验的单接口扩展。 */
    private UiExtensionDefinition executableInterface(
            String id,
            String providerOperationCode) {
        UiExtensionDefinition definition = new UiExtensionDefinition();
        definition.setId(id);
        definition.setExtensionType("INTERFACE");
        definition.setEnabled(true);
        definition.setDeleted(0);
        definition.setScopeType("GLOBAL");
        definition.setProviderOperationCode(providerOperationCode);
        definition.setInterfaceContextType("FORM");
        definition.setInterfaceKind("READ");
        definition.setInputSchemaDocument("{}");
        definition.setOutputSchemaDocument("{}");
        return definition;
    }
}
