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
import com.workflow.port.embed.EmbedResourceCatalogPort.ListOption;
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
    void storesOneEntityGrantForBothPublishedPageTypes() {
        String list = EmbedDirectTarget.viewKey(APP, ENTITY, true);
        String form = EmbedDirectTarget.viewKey(APP, ENTITY, false);
        when(mapper.grants(APP)).thenReturn(List.of(), List.of(new EmbedAccessMapper.Grant(form, ENTITY, "ACTIVE")));

        assertEquals(List.of(ENTITY), service.save(APP, change(List.of(ENTITY))).entityCodes());
        verify(mapper).insertGrant(form, APP, ENTITY, "admin");
        verify(mapper).insertView(form, "FORM");
        verify(mapper).insertView(list, "LIST");
    }

    @Test
    void removingAnEntityDisablesItsGrant() {
        String key = EmbedDirectTarget.viewKey(APP, ENTITY, false);
        when(mapper.grants(APP)).thenReturn(List.of(new EmbedAccessMapper.Grant(key, ENTITY, "ACTIVE")), List.of());
        assertEquals(List.of(), service.save(APP, change(List.of())).entityCodes());
        verify(mapper).updateGrant(key, "DISABLED", "admin");
    }

    @Test
    void rejectsDuplicateOrUnpublishedEntities() {
        assertEquals(422, assertThrows(EmbedManagementException.class,
                () -> service.save(APP, change(List.of(ENTITY, ENTITY)))).status());
        assertEquals(422, assertThrows(EmbedManagementException.class,
                () -> service.save(APP, change(List.of("unpublished")))).status());
    }

    @Test
    void catalogReturnsOnlyTheMatchingAuthorizedEntity() {
        var defaultList = new EmbedAccessMapper.CatalogGrant(ENTITY, "订单", "orders", "订单列表");
        var picker = new EmbedAccessMapper.CatalogGrant(ENTITY, "订单", "picker", "选择订单");
        var formOnly = new EmbedAccessMapper.CatalogGrant("form_only", "仅有表单", null, null);
        when(mapper.activeCatalogGrants(eq(APP), eq(7L), any(), eq(ENTITY))).thenReturn(List.of(defaultList, picker));
        when(mapper.activeCatalogGrants(eq(APP), eq(7L), any(), isNull())).thenReturn(List.of(defaultList, picker, formOnly));
        var order = new Entity(ENTITY, "订单", List.of(
                new ListOption("orders", "订单列表"), new ListOption("picker", "选择订单")));
        assertEquals(List.of(order), service.listResources(APP, 7L, ENTITY));
        assertEquals(List.of(order, new Entity("form_only", "仅有表单", List.of())), service.listResources(APP, 7L, null));
        assertEquals(List.of(), service.listResources(APP, 7L, "invoices"));
    }

    private EmbedAccessService.Change change(List<String> entities) {
        return new EmbedAccessService.Change(2, "partners", ORIGIN, null, entities);
    }
}
