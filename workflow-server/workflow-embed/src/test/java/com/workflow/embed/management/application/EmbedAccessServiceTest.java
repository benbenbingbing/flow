package com.workflow.embed.management.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.workflow.embed.application.port.EmbedContextProtectionPort;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.workflow.embed.domain.EmbedDirectTarget;
import com.workflow.embed.management.api.error.EmbedManagementException;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper;
import com.workflow.embed.management.security.ExactOriginPolicy;
import com.workflow.port.embed.EmbedResourceCatalogPort.Entity;
import com.workflow.port.embed.EmbedResourceCatalogPort.Resource;
import com.workflow.port.embed.EmbedResourceCatalogPort.Surface;
import com.workflow.port.platform.SystemOperationLogPort;
import com.workflow.port.system.CurrentActorPort;
import com.workflow.port.system.model.identity.CurrentActor;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EmbedAccessServiceTest {
    private static final String APP = "app";
    private static final String ENTITY = "orders";
    private static final String ORIGIN = "https://portal.example.com";
    private final EmbedAccessMapper mapper = mock(EmbedAccessMapper.class);
    private final CurrentActorPort actors = mock(CurrentActorPort.class);
    private final EmbedAccessService service = new EmbedAccessService(mapper, mock(EmbedContextProtectionPort.class),
            new ExactOriginPolicy(), actors, mock(SystemOperationLogPort.class), Clock.systemUTC());

    @BeforeEach
    void existingSettings() {
        when(actors.current()).thenReturn(new CurrentActor("admin", "admin"));
        when(mapper.lockApplication(APP)).thenReturn(APP);
        when(mapper.lockSetting(APP)).thenReturn(new EmbedAccessMapper.Setting(APP, "partners", ORIGIN, "key", "v1", 2));
        when(mapper.publishedEntity(ENTITY)).thenReturn(ENTITY);
    }

    @Test
    void searchesPublishedEntityOptionsWithBoundedPagingAndLiteralKeywords() {
        when(mapper.findApplication(APP)).thenReturn(APP);
        var option = new EmbedAccessMapper.EntityOption("17", "ORDER_MAIN", "订单", "WORKFLOW", "DYNAMIC", "PUBLISHED");
        when(mapper.publishedEntities(any(), isNull(), eq("%order!_main!%%"), eq("WORKFLOW")))
                .thenAnswer(invocation -> {
                    IPage<?> page = invocation.getArgument(0);
                    assertEquals(2, page.getCurrent());
                    assertEquals(50, page.getSize());
                    page.setTotal(73);
                    return List.of(option);
                });

        var result = service.entities(APP, null, " ORDER_MAIN% ", "WORKFLOW", 2, 200);
        assertEquals(List.of(option), result.getRecords());
        assertEquals(73, result.getTotal());
    }

    @Test
    void savingOnlyAnEntityPersistsListAndFormWildcards() {
        String list = EmbedDirectTarget.viewKey(APP, ENTITY, "*", true);
        String form = EmbedDirectTarget.viewKey(APP, ENTITY, "*", false);
        when(mapper.grants(APP)).thenReturn(List.of(), List.of(
                new EmbedAccessMapper.Grant(list, ENTITY, "*", "LIST", "ACTIVE"),
                new EmbedAccessMapper.Grant(form, ENTITY, "*", "FORM", "ACTIVE")));

        var rule = new EmbedAccessService.Rule(ENTITY, List.of());
        assertEquals(List.of(rule), service.save(APP, change(List.of(rule))).rules());
        verify(mapper).insertGrant(list, APP, ENTITY, "*", "[\"LIST_QUERY\"]", "admin");
        verify(mapper).insertGrant(form, APP, ENTITY, "*", "[\"RECORD_CREATE\",\"RECORD_VIEW\"]", "admin");
        verify(mapper, never()).publishedLists(ENTITY);
        verify(mapper, never()).publishedForms(ENTITY);
    }

    @Test
    void removingAnEntityDisablesItsExistingGrants() {
        String list = EmbedDirectTarget.viewKey(APP, ENTITY, "*", true);
        when(mapper.grants(APP)).thenReturn(
                List.of(new EmbedAccessMapper.Grant(list, ENTITY, "*", "LIST", "ACTIVE")), List.of());

        assertEquals(List.of(), service.save(APP, change(List.of())).rules());
        verify(mapper).updateGrant(list, "DISABLED", "admin");
    }

    @Test
    void rejectsExplicitTargetsOutsideTheSelectedEntity() {
        when(mapper.publishedForms(ENTITY)).thenReturn(List.of(new EmbedAccessMapper.Option("order-form", "订单")));
        var rule = new EmbedAccessService.Rule(ENTITY, List.of("form:invoice-form"));

        assertEquals(422, assertThrows(EmbedManagementException.class, () -> service.save(APP, change(List.of(rule)))).status());
    }

    @Test
    void catalogExpandsEachEntityAgainstItsOwnCurrentPublishedResources() {
        var invoices = new EmbedAccessMapper.CatalogGrant("invoices", "发票", "form:invoice", "FORM");
        var orders = new EmbedAccessMapper.CatalogGrant("orders", "订单", "*", "LIST");
        var orderForms = new EmbedAccessMapper.CatalogGrant("orders", "订单", "*", "FORM");
        var empty = new EmbedAccessMapper.CatalogGrant("empty", "空实体", "*", "LIST");
        var entityCodes = List.of("invoices", "orders", "empty");
        when(mapper.activeCatalogGrants(eq(APP), eq(7L), any(), isNull()))
                .thenReturn(List.of(invoices, orders, orderForms, empty));
        when(mapper.catalogLists(entityCodes)).thenReturn(List.of(
                new EmbedAccessMapper.CatalogOption("orders", "main", "订单列表"),
                new EmbedAccessMapper.CatalogOption("invoices", "main", "发票列表")));
        when(mapper.catalogForms(entityCodes)).thenReturn(List.of(
                new EmbedAccessMapper.CatalogOption("orders", "order", "订单表单"),
                new EmbedAccessMapper.CatalogOption("orders", "new-order", "新发布的订单表单"),
                new EmbedAccessMapper.CatalogOption("empty", "ungranted", "未授权表单"),
                new EmbedAccessMapper.CatalogOption("invoices", "invoice", "发票表单"),
                new EmbedAccessMapper.CatalogOption("invoices", "other", "其他发票表单")));

        assertEquals(List.of(
                new Entity("invoices", "发票", List.of(new Resource("form:invoice", "发票表单", Surface.FORM))),
                new Entity("orders", "订单", List.of(
                        new Resource("list:orders:main", "订单列表", Surface.LIST),
                        new Resource("form:order", "订单表单", Surface.FORM),
                        new Resource("form:new-order", "新发布的订单表单", Surface.FORM))),
                new Entity("empty", "空实体", List.of())), service.listResources(APP, 7L, null));
    }

    @Test
    void expandsOnlyTheMatchingAuthorizedEntity() {
        var grant = new EmbedAccessMapper.CatalogGrant(ENTITY, "订单", "form:order", "FORM");
        when(mapper.activeCatalogGrants(eq(APP), eq(7L), any(), eq(ENTITY))).thenReturn(List.of(grant));
        when(mapper.catalogForms(List.of(ENTITY))).thenReturn(List.of(
                new EmbedAccessMapper.CatalogOption(ENTITY, "order", "订单表单"),
                new EmbedAccessMapper.CatalogOption(ENTITY, "another-order", "其他订单表单")));

        assertEquals(List.of(new Entity(ENTITY, "订单", List.of(new Resource("form:order", "订单表单", Surface.FORM)))),
                service.listResources(APP, 7L, ENTITY));
        assertEquals(List.of(), service.listResources(APP, 7L, "invoices"));
        verify(mapper).catalogLists(List.of(ENTITY));
        verify(mapper).catalogForms(List.of(ENTITY));
    }

    private EmbedAccessService.Change change(List<EmbedAccessService.Rule> rules) {
        return new EmbedAccessService.Change(2, "partners", ORIGIN, null, rules);
    }
}
