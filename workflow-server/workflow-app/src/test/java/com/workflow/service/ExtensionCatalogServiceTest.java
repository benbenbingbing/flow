package com.workflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.authorization.application.CurrentUserRoleService;
import com.workflow.admin.extension.action.api.response.FlowActionHandlerOption;
import com.workflow.admin.extension.action.application.FlowActionCatalogService;
import com.workflow.admin.extension.catalog.application.ExtensionCatalogService;
import com.workflow.admin.extension.person.application.PersonResolverCatalogService;
import com.workflow.admin.extension.person.infrastructure.persistence.mapper.PersonResolverDefinitionMapper;
import com.workflow.admin.extension.person.infrastructure.persistence.record.PersonResolverDefinition;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.contracts.process.assignment.model.PersonResolverDescriptor;
import com.workflow.contracts.process.assignment.spi.PersonResolverProvider;
import com.workflow.port.entity.UiExtensionCatalogPort;
import com.workflow.contracts.entity.ui.spi.UiActionCommandPlanProvider;
import com.workflow.contracts.entity.ui.spi.UiDataSourceProvider;
import com.workflow.contracts.extension.ExtensionImplementationOrigin;
import com.workflow.contracts.process.action.spi.FlowActionProvider;
import com.workflow.port.entity.model.ui.UiExtensionCatalogItem;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

/**
 * 扩展目录实体范围过滤测试。
 */
class ExtensionCatalogServiceTest {

    @Test
    void paginatesAllVisibleFlowActionsAfterFilteringAndSorting() {
        var flowActions = mock(FlowActionCatalogService.class);
        var catalog = new ArrayList<>(IntStream.iterate(105, number -> number - 1)
                .limit(105).mapToObj(this::flowAction).toList());
        var disabled = flowAction(106);
        disabled.setEnabled(false);
        catalog.add(disabled);
        when(flowActions.listVisible("process-a")).thenReturn(catalog);
        when(flowActions.listVisible("process-b")).thenReturn(List.of());
        var service = new ExtensionCatalogService(flowActions, mock(PersonResolverCatalogService.class),
                mock(UiExtensionCatalogPort.class), mock(ObjectProvider.class), mock(ObjectProvider.class),
                mock(ObjectProvider.class), mock(ObjectProvider.class));

        var secondPage = service.flowActionOptions("process-a", null, 2, 10);
        assertEquals(105, secondPage.getTotal());
        assertEquals(2, secondPage.getPageNum());
        assertEquals(10, secondPage.getPageSize());
        assertEquals(10, secondPage.getRecords().size());
        assertEquals("action-011", secondPage.getRecords().get(0).getKey());

        var lastPage = service.flowActionOptions("process-a", null, Integer.MAX_VALUE, 10);
        assertEquals(11, lastPage.getPageNum());
        assertEquals(5, lastPage.getRecords().size());
        assertEquals("action-105", lastPage.getRecords().get(4).getKey());

        var search = service.flowActionOptions("process-a", " ACTION-105 ", 11, 10);
        assertEquals(1, search.getTotal());
        assertEquals(1, search.getPageNum());
        assertEquals("action-105", search.getRecords().get(0).getKey());
        assertEquals(0, service.flowActionOptions("process-b", null, 1, 10).getTotal());
        assertEquals(100, service.options("FLOW_ACTION", null, 200, "process-a", null, null).size());
        assertThrows(IllegalArgumentException.class, () -> service.flowActionOptions(" ", null, 1, 10));
    }

    @Test
    void filtersSlaHandlersBeforePagingAndSupportsExactHandlerLookup() {
        var flowActions = mock(FlowActionCatalogService.class);
        var regular = flowAction(1);
        regular.setBeanName("regularAction");
        var slaOnly = flowAction(2);
        slaOnly.setBeanName("slaAction");
        slaOnly.setSupportedTriggerTimings(Set.of(FlowActionProvider.TASK_SLA_TIMING));
        slaOnly.setSupportedExecutionModes(Set.of("AFTER_COMMIT"));
        var both = flowAction(3);
        both.setBeanName("sharedAction");
        both.setSupportedTriggerTimings(Set.of(FlowActionProvider.TASK_SLA_TIMING, "TASK_CREATED"));
        both.setSupportedExecutionModes(Set.of("AFTER_COMMIT"));
        var syncOnly = flowAction(4);
        syncOnly.setSupportedTriggerTimings(Set.of(FlowActionProvider.TASK_SLA_TIMING));
        syncOnly.setSupportedExecutionModes(Set.of("IN_TRANSACTION"));
        when(flowActions.listVisible("process-a")).thenReturn(List.of(regular, slaOnly, both, syncOnly));
        var service = new ExtensionCatalogService(flowActions, mock(PersonResolverCatalogService.class),
                mock(UiExtensionCatalogPort.class), mock(ObjectProvider.class), mock(ObjectProvider.class),
                mock(ObjectProvider.class), mock(ObjectProvider.class));

        assertEquals(2, service.flowActionOptions("process-a", null, 1, 1, true, null).getTotal());
        assertEquals(List.of("action-002"), service.flowActionOptions(
                "process-a", null, 1, 10, true, slaOnly.getBeanName())
                .getRecords().stream().map(item -> item.getKey()).toList());
        assertEquals(0, service.flowActionOptions("process-a", null, 1, 10, true, regular.getBeanName()).getTotal());
        assertEquals(2, service.flowActionOptions("process-a", null, 1, 10).getTotal());
    }

    @Test
    void paginatesOnlyEnabledResolversThatDeclareTheSlaActionUsage() {
        var definitions = mock(PersonResolverDefinitionMapper.class);
        var context = mock(ApplicationContext.class);
        Map<String, PersonResolverProvider> providers = new java.util.LinkedHashMap<>();
        List<PersonResolverDefinition> registered = new ArrayList<>();
        Map<String, Set<PersonResolveUsage>> usages = Map.of(
                "legacy", Set.of(),
                "transferA", Set.of(PersonResolveUsage.SLA_TRANSFER),
                "transferB", Set.of(PersonResolveUsage.SLA_TRANSFER),
                "transferDisabled", Set.of(PersonResolveUsage.SLA_TRANSFER),
                "addSign", Set.of(PersonResolveUsage.SLA_ADD_SIGN));
        usages.forEach((code, supported) -> {
            var provider = mock(PersonResolverProvider.class);
            when(provider.descriptor()).thenReturn(new PersonResolverDescriptor(
                    code, code, "", 1, 1, supported, Map.of(), false));
            providers.put(code, provider);
            var definition = new PersonResolverDefinition();
            definition.setId(code);
            definition.setResolverCode(code);
            definition.setDisplayName(code);
            definition.setEnabled(!"transferDisabled".equals(code));
            registered.add(definition);
        });
        when(context.getBeansOfType(PersonResolverProvider.class)).thenReturn(providers);
        when(definitions.selectList(any())).thenReturn(registered);
        var resolvers = new PersonResolverCatalogService(
                definitions, context, new ObjectMapper(), mock(CurrentUserRoleService.class));
        var service = new ExtensionCatalogService(mock(FlowActionCatalogService.class), resolvers,
                mock(UiExtensionCatalogPort.class), mock(ObjectProvider.class), mock(ObjectProvider.class),
                mock(ObjectProvider.class), mock(ObjectProvider.class));

        var page = service.personResolverOptions("SLA_TRANSFER", "transfer", null, 2, 1);
        assertEquals(2, page.getTotal());
        assertEquals("transferB", page.getRecords().get(0).getKey());
        assertEquals(0, service.personResolverOptions("SLA_TRANSFER", null, "legacy", 1, 1).getTotal());
        assertEquals("addSign", service.personResolverOptions("SLA_ADD_SIGN", null, "addSign", 1, 1)
                .getRecords().get(0).getKey());
    }

    @Test
    void registeredConditionInterfacesAreSelectableWithoutDatabaseDefinitions() {
        var provider = mock(com.workflow.contracts.process.condition.spi.SequenceFlowConditionProvider.class);
        when(provider.getCode()).thenReturn("financeDecision");
        when(provider.getDisplayName()).thenReturn("财务审批分支判断");
        when(provider.implementationOrigin()).thenReturn(ExtensionImplementationOrigin.CUSTOM);
        ObjectProvider<com.workflow.contracts.process.condition.spi.SequenceFlowConditionProvider> conditions = mock(ObjectProvider.class);
        when(conditions.stream()).thenAnswer(ignored -> Stream.of(provider));
        var uiPort = mock(UiExtensionCatalogPort.class);
        var service = new ExtensionCatalogService(mock(FlowActionCatalogService.class),
                mock(PersonResolverCatalogService.class), uiPort,
                mock(ObjectProvider.class), mock(ObjectProvider.class), conditions,
                mock(ObjectProvider.class));
        var options = service.options("FLOW_CONDITION", "财务", 20, null, null, null);
        assertEquals(1, options.size());
        assertEquals("financeDecision", options.get(0).getKey());
        assertEquals("ACTIVE", options.get(0).getStatus());
        assertEquals(0, service.options("FLOW_CONDITION", "missing", 20, null, null, null).size());
    }

    @Test
    void registeredAutoSkipInterfacesAreSelectableWithoutDatabaseDefinitions() {
        var provider = mock(com.workflow.contracts.process.skip.spi.AutoSkipDecisionProvider.class);
        when(provider.getCode()).thenReturn("attendanceOnDuty");
        when(provider.getDisplayName()).thenReturn("在岗状态自动跳过");
        when(provider.getDescription()).thenReturn("按考勤判断是否跳过");
        when(provider.implementationOrigin()).thenReturn(ExtensionImplementationOrigin.CUSTOM);
        ObjectProvider<com.workflow.contracts.process.skip.spi.AutoSkipDecisionProvider> autoSkips =
                mock(ObjectProvider.class);
        when(autoSkips.stream()).thenAnswer(ignored -> Stream.of(provider));
        var service = new ExtensionCatalogService(mock(FlowActionCatalogService.class),
                mock(PersonResolverCatalogService.class),
                mock(UiExtensionCatalogPort.class),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class),
                autoSkips);
        var options = service.options("AUTO_SKIP_DECISION", "自动跳过", 20, null, null, null);
        assertEquals(1, options.size());
        assertEquals("attendanceOnDuty", options.get(0).getKey());
        assertEquals("AUTO_SKIP_DECISION", options.get(0).getCapabilityType());
        assertEquals("ACTIVE", options.get(0).getStatus());
        assertEquals(0, service.options("AUTO_SKIP_DECISION", "missing", 20, null, null, null).size());
        assertThrows(IllegalStateException.class, () -> {
            var duplicate = mock(com.workflow.contracts.process.skip.spi.AutoSkipDecisionProvider.class);
            when(duplicate.getCode()).thenReturn("attendanceOnDuty");
            when(duplicate.getDisplayName()).thenReturn("重复");
            ObjectProvider<com.workflow.contracts.process.skip.spi.AutoSkipDecisionProvider> duplicated =
                    mock(ObjectProvider.class);
            when(duplicated.stream()).thenAnswer(ignored -> Stream.of(provider, duplicate));
            new ExtensionCatalogService(mock(FlowActionCatalogService.class),
                    mock(PersonResolverCatalogService.class),
                    mock(UiExtensionCatalogPort.class),
                    mock(ObjectProvider.class),
                    mock(ObjectProvider.class),
                    mock(ObjectProvider.class),
                    duplicated).allItems();
        });
    }

    @Test
    void filtersScopedUiFormsByCurrentEntity() {
        UiExtensionCatalogPort uiPort =
                mock(UiExtensionCatalogPort.class);
        when(uiPort.listCatalogItems()).thenReturn(List.of(
                item("ScopedForm", "ENTITY", Set.of("project")),
                item("GlobalForm", "GLOBAL", Set.of())));
        ExtensionCatalogService service = new ExtensionCatalogService(
                mock(FlowActionCatalogService.class),
                mock(PersonResolverCatalogService.class),
                uiPort,
                mock(ObjectProvider.class),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class));

        assertEquals(2, service.options(
                "UI_FORM", null, 20, null, null, "project").size());
        assertEquals(1, service.options(
                "UI_FORM", null, 20, null, null, "requirement").size());
        assertEquals(1, service.options(
                "UI_FORM", null, 20, null, null, null).size());
    }

    @Test
    void resolvesAndFiltersInterfaceImplementationOrigin() {
        UiExtensionCatalogPort uiPort = mock(UiExtensionCatalogPort.class);
        when(uiPort.listCatalogItems()).thenReturn(List.of(
                interfaceItem("dictionary", "DICTIONARY", null),
                interfaceItem(
                        "projectProvider",
                        "REGISTERED_PROVIDER",
                        "projectCustom")));
        UiDataSourceProvider projectProvider = mock(
                UiDataSourceProvider.class);
        when(projectProvider.getCode()).thenReturn("projectCustom");
        when(projectProvider.implementationOrigin()).thenReturn(
                ExtensionImplementationOrigin.CUSTOM);
        ObjectProvider<UiDataSourceProvider> dataSourceProviders =
                mock(ObjectProvider.class);
        when(dataSourceProviders.stream()).thenAnswer(
                ignored -> Stream.of(projectProvider));
        ExtensionCatalogService service = new ExtensionCatalogService(
                mock(FlowActionCatalogService.class),
                mock(PersonResolverCatalogService.class),
                uiPort,
                dataSourceProviders,
                mock(ObjectProvider.class),
                mock(ObjectProvider.class),
                mock(ObjectProvider.class));

        var customPage = service.manage(
                null, null, null, "CUSTOM", 1, 1);

        assertEquals(1, customPage.getTotal());
        assertEquals("projectProvider",
                customPage.getRecords().get(0).getKey());
        assertEquals("CUSTOM", customPage.getRecords().get(0)
                .getImplementationOrigin());
        assertEquals(List.of("entity-a", "entity-b"), customPage.getRecords().get(0)
                .getScopeEntityIds());
        assertEquals("PLATFORM", service.allItems().stream()
                .filter(item -> "dictionary".equals(item.getKey()))
                .findFirst()
                .orElseThrow()
                .getImplementationOrigin());
    }

    private FlowActionHandlerOption flowAction(int number) {
        var action = new FlowActionHandlerOption();
        action.setDefinitionId(String.valueOf(number));
        action.setActionCode("action-%03d".formatted(number));
        action.setDisplayName("测试处理器");
        action.setConfigured(true);
        action.setAvailable(true);
        action.setEnabled(true);
        return action;
    }

    private UiExtensionCatalogItem item(
            String key,
            String visibilityScope,
            Set<String> entityCodes) {
        return new UiExtensionCatalogItem(
                key,
                "FORM",
                key,
                key,
                1,
                1,
                "ACTIVE",
                visibilityScope,
                entityCodes,
                Set.of("CREATE", "EDIT", "APPROVE", "VIEW"),
                Set.of(),
                Set.of(),
                List.of(),
                Map.of(),
                null,
                null,
                null,
                null,
                List.of(),
                null,
                null,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                1);
    }

    private UiExtensionCatalogItem interfaceItem(
            String key,
            String implementationType,
            String providerCode) {
        return new UiExtensionCatalogItem(
                key,
                "INTERFACE",
                key,
                key,
                1,
                1,
                "ACTIVE",
                "GLOBAL",
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                List.of(),
                Map.of(),
                implementationType,
                providerCode,
                "ENTITY",
                null,
                List.of("entity-a", "entity-b"),
                "READ",
                "ENTITY",
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                1);
    }
}
