package com.workflow.biz.project.custom;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.contracts.process.action.context.FlowActionContext;
import com.workflow.contracts.process.action.spi.FlowActionProvider;
import com.workflow.contracts.process.action.spi.FlowActionTriggerProvider;
import com.workflow.port.platform.WorkflowBootstrapJobPort;
import com.workflow.contracts.entity.list.model.DataScopePlan;
import com.workflow.contracts.entity.list.spi.EntityListContextResolverProvider;
import com.workflow.contracts.entity.list.model.EntityListRuntimeContext;
import com.workflow.contracts.entity.list.spi.EntityListSchemaProvider;
import com.workflow.port.system.SysUserLookupPort;
import com.workflow.port.system.model.identity.IdentityUser;
import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveResult;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.contracts.process.assignment.spi.PersonResolverProvider;
import com.workflow.port.process.ProcessTaskPermissionPort;
import com.workflow.port.migration.model.ConfigMigrationPublishRequest;
import com.workflow.port.migration.ConfigMigrationAssetPort;
import com.workflow.contracts.entity.ui.context.CommonInvocationContext;
import com.workflow.contracts.entity.ui.model.EntityDescriptor;
import com.workflow.contracts.entity.ui.context.FormInvocationContext;
import com.workflow.contracts.entity.ui.context.ListInvocationContext;
import com.workflow.contracts.entity.ui.spi.UiDataSourceProvider;
import com.workflow.port.entity.UiExtensionCatalogPort;
import com.workflow.core.result.PageResult;
import com.workflow.entity.data.api.response.EntityDataDTO;
import com.workflow.entity.data.application.EntityDataDynamicService;
import com.workflow.contracts.entity.list.model.ListFieldDataRecord;
import com.workflow.contracts.entity.list.spi.ListFieldDataProvider;
import com.workflow.contracts.entity.list.model.ListFieldDataConfig;
import com.workflow.contracts.entity.permission.model.EntityActionRule;
import com.workflow.contracts.entity.permission.model.PermissionMatchConfig;
import com.workflow.contracts.entity.permission.spi.EntityActionRuleConditionProvider;
import com.workflow.contracts.entity.permission.spi.EntityDataPermissionFilterProvider;
import com.workflow.contracts.entity.permission.spi.EntityDataPermissionMatchProvider;
import com.workflow.contracts.entity.permission.spi.EntityPermissionOptionProvider;
import com.workflow.contracts.outbox.model.OutboxEvent;
import com.workflow.contracts.outbox.spi.OutboxEventHandlerProvider;
import com.workflow.contracts.process.cc.spi.CcNotificationChannelProvider;
import com.workflow.contracts.process.cc.spi.CcRecipientProvider;
import com.workflow.contracts.process.cc.model.CcRuntimeContext;
import com.workflow.contracts.process.cc.model.CcNotification;
import com.workflow.biz.project.service.ProjectEntityMutationExecutor;
import com.workflow.contracts.storage.spi.FileStorageProvider;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProjectCustomBackendExtensionsTest {

    private static final EntityDescriptor PROJECT_ENTITY =
            new EntityDescriptor(
                    "ENTITY-1",
                    "project",
                    "项目",
                    "DYNAMIC",
                    1);

    @Test
    void keepsLegacyProcessTaskAccessPortImplementationsFailClosed() {
        ProcessTaskPermissionPort legacyAdapter = new ProcessTaskPermissionPort() {
            @Override
            public Optional<String> findActionableTaskId(
                    String userId,
                    String entityCode,
                    String entityDataId,
                    String processInstanceId) {
                return Optional.of("legacy-task");
            }

            @Override
            public boolean isCurrentAssignee(
                    String userId,
                    String entityCode,
                    String entityDataId,
                    String processInstanceId) {
                return true;
            }

            @Override
            public List<String> findActionableEntityDataIds(
                    String userId,
                    String entityCode) {
                return List.of("record-1");
            }
        };

        assertTrue(legacyAdapter.findActionableTaskContext(
                "user-1",
                "legacy-task",
                "project",
                "record-1",
                "process-1").isEmpty());
    }

    @Test
    void registersComposableBackendExtensionPoints() {
        try (AnnotationConfigApplicationContext context =
                     customExtensionContext()) {
            assertEquals(
                    Set.of(
                            "projectCustomFlowActionHandler",
                            "projectCustomTypedFlowActionHandler",
                            "projectExtensionAcceptanceFlowActionHandler"),
                    context.getBeansOfType(
                                    FlowActionProvider.class)
                            .keySet());
            assertSingleBean(
                    context,
                    FlowActionTriggerProvider.class);
            assertSingleBean(context, PersonResolverProvider.class);
            assertSingleBean(
                    context,
                    ListFieldDataProvider.class);
            assertSingleBean(
                    context,
                    EntityListSchemaProvider.class);
            assertSingleBean(
                    context,
                    EntityListContextResolverProvider.class);
            assertSingleBean(
                    context,
                    EntityPermissionOptionProvider.class);
            assertSingleBean(
                    context,
                    EntityActionRuleConditionProvider.class);
            assertSingleBean(
                    context,
                    EntityDataPermissionMatchProvider.class);
            assertSingleBean(
                    context,
                    EntityDataPermissionFilterProvider.class);
            assertSingleBean(
                    context,
                    CcRecipientProvider.class);
            assertSingleBean(
                    context,
                    CcNotificationChannelProvider.class);
            assertSingleBean(
                    context,
                    FileStorageProvider.class);
            assertSingleBean(
                    context,
                    OutboxEventHandlerProvider.class);

            Set<String> uiDataSourceProviderCodes =
                    context.getBeansOfType(
                                    UiDataSourceProvider.class)
                            .values()
                            .stream()
                            .map(UiDataSourceProvider::getCode)
                            .collect(Collectors.toSet());
            assertEquals(
                    Set.of(
                            ProjectCustomUiDataSourceProvider
                                    .CODE,
                            ProjectCustomEntityUiDataSourceProvider
                                    .CODE,
                            ProjectCustomFormUiDataSourceProvider
                                    .CODE,
                            ProjectCustomListUiDataSourceProvider
                                    .CODE,
                            ProjectCustomListLoadProvider
                                    .CODE),
                    uiDataSourceProviderCodes);
            assertEquals(
                    ProjectCustomFileStorageStrategy
                            .STORAGE_TYPE,
                    context.getBean(
                            FileStorageProvider.class)
                            .getStorageType());
            assertEquals(
                    ProjectCustomOutboxEventHandler.TOPIC,
                    context.getBean(
                            OutboxEventHandlerProvider.class)
                            .topic());
        }
    }

    @Test
    void keepsSingleImplementationReplacementPortsUnregistered() {
        assertFalse(component(
                ProjectCustomMigrationAssetHandler.class));
        assertFalse(component(
                ProjectCustomBootstrapJobCoordinator.class));
        assertFalse(component(
                ProjectCustomUiExtensionCatalogAdapter.class));

        try (AnnotationConfigApplicationContext context =
                     customExtensionContext()) {
            assertTrue(context.getBeansOfType(
                            ConfigMigrationAssetPort.class)
                    .isEmpty());
            assertTrue(context.getBeansOfType(
                            WorkflowBootstrapJobPort.class)
                    .isEmpty());
            assertTrue(context.getBeansOfType(
                            UiExtensionCatalogPort.class)
                    .isEmpty());
        }
    }

    @Test
    void executesSafeLogOnlyExamples() {
        DataScopePlan allowedPlan =
                new DataScopePlan(
                        true,
                        "1=1",
                        Map.of(),
                        List.of(),
                        List.of("TEST"),
                        "test",
                        1);
        EntityListRuntimeContext listContext =
                new EntityListRuntimeContext(
                        "project",
                        "default",
                        "PAGE",
                        null,
                        null,
                        null,
                        Map.of());

        ProjectCustomUiDataSourceProvider uiProvider =
                new ProjectCustomUiDataSourceProvider();
        com.workflow.entity.data.api.response.EntityDataDTO uiRecord =
                new com.workflow.entity.data.api.response.EntityDataDTO();
        uiRecord.setId("PROJECT-UI-1");
        uiRecord.setCode("PRJ-UI-001");
        com.workflow.entity.list.infrastructure.persistence.record.EntityListField uiField =
                new com.workflow.entity.list.infrastructure.persistence.record.EntityListField();
        uiField.setFieldCode("unifiedSummary");
        Object uiResult = uiProvider.execute(
                listInvocationContext(
                        "LIST_COLUMN",
                        "unifiedSummary"),
                allowedPlan,
                Map.of(
                        "scene", "test",
                        "valuePrefix", "统一扩展"),
                Map.of(
                        "field", uiField,
                        "records", List.of(uiRecord)));
        assertEquals(
                "统一扩展:PRJ-UI-001",
                assertInstanceOf(Map.class, uiResult)
                        .get("PROJECT-UI-1"));

        Object entityOptions =
                new ProjectCustomEntityUiDataSourceProvider()
                        .execute(
                                formInvocationContext(
                                        "FIELD_OPTIONS",
                                        "edit",
                                        "status"),
                                allowedPlan,
                                Map.of(
                                        "optionLabelPrefix",
                                        "项目状态"),
                                Map.of(
                                        "fieldCode",
                                        "status"));
        assertEquals(
                2,
                assertInstanceOf(
                        List.class,
                        entityOptions)
                        .size());

        FormInvocationContext formContext =
                formInvocationContext(
                        "FORM_INIT",
                        "create",
                        null);
        Object formResult =
                new ProjectCustomFormUiDataSourceProvider()
                        .execute(
                                formContext,
                                allowedPlan,
                                Map.of(
                                        "messagePrefix",
                                        "项目表单",
                                        "targetField",
                                        "formTrace"),
                                Map.of(
                                        "recordId",
                                        "",
                                        "data",
                                        Map.of()));
        assertEquals(
                "项目表单:FORM_INIT:create",
                assertInstanceOf(
                        Map.class,
                        formResult)
                        .get("formTrace"));

        ListInvocationContext listContextForProvider =
                listInvocationContext(
                        "LIST_COLUMN",
                        "unifiedSummary");
        Object listColumnResult =
                new ProjectCustomListUiDataSourceProvider()
                        .execute(
                                listContextForProvider,
                                allowedPlan,
                                Map.of(
                                        "columnPrefix",
                                        "列表扩展"),
                                Map.of(
                                        "field",
                                        uiField,
                                        "records",
                                        List.of(uiRecord)));
        assertEquals(
                "列表扩展:PRJ-UI-001",
                assertInstanceOf(
                        Map.class,
                        listColumnResult)
                        .get("PROJECT-UI-1"));

        Object listQueryResult =
                new ProjectCustomListUiDataSourceProvider()
                        .execute(
                                listInvocationContext(
                                        "LIST_QUERY",
                                        null),
                                allowedPlan,
                                Map.of(
                                        "pageNum", 2,
                                        "pageSize", 5),
                                Map.of(
                                        "filters",
                                        Map.of(
                                                "status",
                                                "ACTIVE")));
        PageResult<?> unifiedListPage =
                assertInstanceOf(
                        PageResult.class,
                        listQueryResult);
        assertEquals(1, unifiedListPage.getTotal());
        assertEquals(2, unifiedListPage.getPageNum());
        assertTrue(unifiedListPage.getRecords().isEmpty());

        Object formButtonResult =
                new ProjectCustomFormUiDataSourceProvider()
                        .execute(
                                formInvocationContext(
                                        "FORM_BUTTON_CLICK",
                                        "edit",
                                        null),
                                allowedPlan,
                                Map.of(
                                        "messagePrefix",
                                        "项目表单"),
                                Map.of(
                                        "buttonKey",
                                        "verify"));
        assertTrue(
                String.valueOf(
                                assertInstanceOf(
                                        Map.class,
                                        formButtonResult)
                                        .get("message"))
                        .contains(
                                "FORM_BUTTON_CLICK"));

        Map<String, Object> schema =
                new ProjectCustomEntityListSchemaProvider()
                        .enhance(
                                listContext,
                                Map.of(
                                        "columns", List.of(),
                                        "viewConfig",
                                        Map.of("stripe", true)));
        Map<?, ?> schemaViewConfig =
                assertInstanceOf(
                        Map.class,
                        schema.get("viewConfig"));
        assertEquals(
                true,
                schemaViewConfig.get("stripe"));
        assertTrue(schemaViewConfig.containsKey(
                "projectCustomSchema"));
        assertTrue(
                new ProjectCustomEntityListContextResolver()
                        .resolve(listContext)
                        .isEmpty());
        ListFieldDataRecord record = new ListFieldDataRecord();
        record.setId("PROJECT-1");
        record.setCode("PRJ-001");
        ListFieldDataConfig field =
                new ListFieldDataConfig();
        field.setFieldCode("customSummary");
        field.setDataSourceConfig(
                "{\"labelPrefix\":\"验收前缀\"}");
        ProjectCustomListFieldDataProvider fieldProvider =
                new ProjectCustomListFieldDataProvider(
                        new ObjectMapper());
        assertTrue(fieldProvider.supportsVirtualField());
        fieldProvider
                .enrich(
                        List.of(record),
                        List.of(field),
                        Map.of("entityCode", "project"));
        assertEquals(
                "验收前缀:PRJ-001",
                record.getExtData()
                        .get("customSummary"));
    }

    private FormInvocationContext formInvocationContext(
            String bindingCode,
            String mode,
            String fieldCode) {
        return new FormInvocationContext(
                commonInvocationContext(
                        bindingCode,
                        "FORM",
                        "FORM-1",
                        fieldCode == null ? "OWNER" : "FIELD",
                        fieldCode,
                        "FORM-RELEASE-1"),
                PROJECT_ENTITY,
                "FORM-1",
                "demo",
                "项目表单",
                mode,
                null,
                fieldCode,
                null,
                null);
    }

    @Test
    void listLoadReplacementUsesAuthorizedPagingAndReturnsRealRecordIds() {
        EntityDataDynamicService records = mock(EntityDataDynamicService.class);
        ProjectCustomListLoadProvider provider = new ProjectCustomListLoadProvider(records);
        ListInvocationContext context = listInvocationContext("LIST_LOAD", null);
        Map<String, Object> filters = Map.of("acceptance_score", 60, "acceptance_score_op", "GE");
        Map<String, Object> input = Map.of("filters", filters, "sortField", "name", "sortDirection", "DESC");
        var denied = new DataScopePlan(false, "1=0", Map.of(), List.of(), List.of(), "禁止读取", 1);
        var emptyPage = assertInstanceOf(PageResult.class, provider.execute(context, denied, Map.of(), input));
        assertEquals(0, emptyPage.getTotal());
        verifyNoInteractions(records);

        var record = new EntityDataDTO();
        record.setId("project-record-1");
        record.setName("真实项目");
        record.setData(Map.of("acceptance_score", 88, "other_field", "内部数据"));
        when(records.findPage("project", "default", filters, 1, 20, "name", "DESC"))
                .thenReturn(new PageResult<>(List.of(record), 1, 1, 20));
        var allowed = new DataScopePlan(true, "1=1", Map.of(), List.of(), List.of(), "允许读取", 1);
        var page = assertInstanceOf(PageResult.class, provider.execute(context, allowed, Map.of(), input));
        assertEquals(1, page.getTotal());
        var row = assertInstanceOf(Map.class, page.getRecords().get(0));
        assertEquals("project-record-1", row.get("id"));
        assertEquals(Map.of("acceptance_score", 88, "provider_trace", "PROJECT_CUSTOM_LIST_LOAD 已执行"),
                row.get("data"));
    }

    private ListInvocationContext listInvocationContext(
            String bindingCode,
            String fieldCode) {
        return new ListInvocationContext(
                commonInvocationContext(
                        bindingCode,
                        "LIST",
                        "LIST-1",
                        fieldCode == null ? "OWNER" : "COLUMN",
                        fieldCode,
                        "LIST-RELEASE-1"),
                PROJECT_ENTITY,
                "LIST-1",
                "default",
                "项目列表",
                1,
                20,
                fieldCode,
                "PAGE");
    }

    private CommonInvocationContext commonInvocationContext(
            String bindingCode,
            String ownerType,
            String ownerId,
            String targetType,
            String targetKey,
            String releaseId) {
        return new CommonInvocationContext(
                "SERVICE-1",
                "operation",
                bindingCode,
                ownerType,
                ownerId,
                targetType,
                targetKey,
                "USER-1",
                "tester",
                "TENANT-1",
                "ORG-1",
                "DEPT-1",
                releaseId,
                1,
                "REQUEST-1");
    }

    @Test
    void executesActionAndIdentityExamples() {
        FlowActionContext actionContext =
                new FlowActionContext();
        actionContext.setActionId("ACTION-1");
        actionContext.setActionName("项目验证");
        actionContext.setProcessInstanceId("PROC-1");
        actionContext.setEntityCode("project");
        actionContext.setEntityDataId("PROJECT-1");
        actionContext.setExtraParams(Map.of(
                "scenario", "test"));
        new ProjectCustomFlowActionHandler()
                .execute(actionContext);
        assertEquals(
                ProjectCustomFlowActionHandler.class
                        .getSimpleName(),
                assertInstanceOf(
                        Map.class,
                        actionContext
                                .getExecutionResult())
                        .get("handledBy"));

        new ProjectCustomTypedFlowActionHandler()
                .execute(
                        actionContext,
                        new ProjectCustomTypedFlowActionHandler
                                .Parameters(
                                "test",
                                1,
                                true));
        assertEquals(
                true,
                assertInstanceOf(
                        Map.class,
                        actionContext
                                .getExecutionResult())
                        .get("dryRun"));
        assertEquals(
                ProjectCustomFlowActionTriggerProvider
                        .TIMING,
                new ProjectCustomFlowActionTriggerProvider()
                        .getTriggerOptions()
                        .iterator()
                        .next()
                        .getValue());

        PersonResolveResult personResult =
                new ProjectCustomPersonResolver()
                        .resolve(new PersonResolveRequest(
                                1,
                                "TRACE-1",
                                "KEY-1",
                                PersonResolveUsage.ASSIGNEE,
                                "CONFIG-1",
                                "DEF-1",
                                "PROC-1",
                                "PROJECT-1",
                                "TASK-1",
                                "复核",
                                null,
                                "project",
                                "PROJECT-1",
                                "USER-INITIATOR",
                                "USER-OPERATOR",
                                Map.of(),
                                Map.of(),
                                Map.of(
                                        "userKeys",
                                        List.of("USER-1"))));
        assertEquals(
                1,
                personResult.principals().size());

    }

    @Test
    void executesPermissionAndMessagingExamples() {
        ProjectCustomPermissionOptionProvider
                permissionProvider =
                new ProjectCustomPermissionOptionProvider();
        String permissionCode =
                permissionProvider.permissionCode(
                        "Project");
        assertTrue(permissionProvider
                .supportsPermission(
                        "Project",
                        permissionCode));

        var user = new com.workflow.port.system.model.identity.IdentityUser("USER-1", "demo", null, null, null);
        PermissionMatchConfig.MatchConditionDTO match =
                new PermissionMatchConfig.MatchConditionDTO();
        match.setScopeType(
                ProjectCustomDataPermissionMatchProvider
                        .SCOPE_TYPE);
        match.setTargetIds(List.of("demo"));
        match.setOperator("ANY");
        assertTrue(
                new ProjectCustomDataPermissionMatchProvider()
                        .matches(match, user));

        var row = new com.workflow.port.entity.model.EntityRecordData();
        row.setId("PROJECT-1");
        row.setData(Map.of("riskLevel", "HIGH"));
        row.setCode("PROJECT-001");
        EntityActionRule.RuleNode condition =
                new EntityActionRule.RuleNode();
        condition.setType(
                ProjectCustomActionRuleConditionProvider
                        .TYPE);
        condition.setField("riskLevel");
        condition.setOperator("EQ");
        condition.setValue("HIGH");
        assertTrue(
                new ProjectCustomActionRuleConditionProvider()
                        .evaluate(
                                condition,
                                row,
                                user,
                                "PROCESSING"));
        condition.setField("code");
        condition.setValue("PROJECT-001");
        assertTrue(new ProjectCustomActionRuleConditionProvider()
                .evaluate(condition, row, user, "PROCESSING"));
        assertEquals(
                "1=0",
                new ProjectCustomDataPermissionFilterProvider()
                        .toSql(
                                "project",
                                condition,
                                user));

        CcRuntimeContext ccContext =
                new CcRuntimeContext(
                        "PROC-1",
                        "DEF-1",
                        "project",
                        "项目流程",
                        "PROJECT-1",
                        "TASK-1",
                        "复核",
                        "TASK_COMPLETE",
                        "USER-1",
                        Map.of());
        assertEquals(
                List.of("USER-1"),
                new ProjectCustomCcRecipientResolver()
                        .resolve(
                                ccContext,
                                Map.of(
                                        "fallbackToOperator",
                                        true)));

        CcNotification ccRecord =
                new CcNotification();
        ccRecord.setId("CC-1");
        ccRecord.setProcessInstanceId("PROC-1");
        ccRecord.setCcUserId("USER-1");
        new ProjectCustomCcNotificationChannel()
                .send(
                        ccRecord,
                        Map.of("title", "demo"));

        new ProjectCustomOutboxEventHandler()
                .handle(new OutboxEvent(
                        "OUTBOX-1",
                        ProjectCustomOutboxEventHandler
                                .TOPIC,
                        "EVENT-1",
                        "PROJECT",
                        "PROJECT-1",
                        "{}",
                        0,
                        LocalDateTime.now()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> new ProjectCustomFileStorageStrategy()
                        .getAccessUrl("demo.txt"));
    }

    @Test
    void executesUnregisteredReplacementExamplesSafely() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> new ProjectCustomBootstrapJobCoordinator()
                        .executeOnce(
                                "project-demo",
                                1,
                                () -> "done"));
        assertTrue(
                new ProjectCustomUiExtensionCatalogAdapter()
                        .listCatalogItems()
                        .isEmpty());

        ConfigMigrationPublishRequest request =
                new ConfigMigrationPublishRequest();
        request.setMigrationTag("project-demo");
        ProjectCustomMigrationAssetHandler handler =
                new ProjectCustomMigrationAssetHandler();
        handler.recordEntity(
                "ENTITY-1",
                "RELEASE-1",
                request);
        handler.recordProcess(
                "PROCESS-1",
                "VERSION-1",
                request);
        handler.recordSystemEntityUi(
                "ENTITY-1",
                "UI-RELEASE-1",
                request);
        handler.recordWorkCalendar(
                "CALENDAR-1",
                request);
        handler.recordTaskSlaPolicy(
                "SLA-1",
                request);
    }

    private AnnotationConfigApplicationContext
            customExtensionContext() {
        SysUserLookupPort directory =
                mock(SysUserLookupPort.class);
        when(directory.findUser("external-user"))
                .thenReturn(Optional.of(
                        new IdentityUser(
                                "USER-1",
                                "demo",
                                "演示用户",
                                "ORG-1",
                                "DEPT-1")));
        AnnotationConfigApplicationContext context =
                new AnnotationConfigApplicationContext();
        context.registerBean(
                SysUserLookupPort.class,
                () -> directory);
        context.registerBean(
                ProjectEntityMutationExecutor.class,
                () -> mock(
                        ProjectEntityMutationExecutor.class));
        context.registerBean(
                ObjectMapper.class,
                () -> new ObjectMapper());
        context.registerBean(EntityDataDynamicService.class, () -> mock(EntityDataDynamicService.class));
        context.scan("com.workflow.biz.project.custom");
        context.refresh();
        return context;
    }

    private <T> void assertSingleBean(
            AnnotationConfigApplicationContext context,
            Class<T> type) {
        Map<String, T> beans =
                context.getBeansOfType(type);
        assertEquals(
                1,
                beans.size(),
                () -> type.getSimpleName()
                        + " beans: "
                        + beans.keySet());
        assertNotNull(
                beans.values().iterator().next());
    }

    private boolean component(Class<?> type) {
        return AnnotatedElementUtils.hasAnnotation(
                type,
                Component.class);
    }
}
