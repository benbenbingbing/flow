package com.workflow.entity.permission.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.authorization.application.CurrentUserRoleService;
import com.workflow.admin.authorization.menu.infrastructure.persistence.mapper.SysMenuMapper;
import com.workflow.admin.authorization.menu.infrastructure.persistence.record.SysMenu;
import com.workflow.admin.security.context.UserContext;
import com.workflow.core.error.ForbiddenException;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.list.api.response.EntityListConfigDTO;
import com.workflow.entity.list.infrastructure.persistence.mapper.EntityListConfigMapper;
import com.workflow.entity.list.infrastructure.persistence.record.EntityListConfig;
import com.workflow.entity.permission.application.EntityListEntryScopeService.Entry;
import com.workflow.entity.permission.application.EntityListEntryScopeService.Selection;
import com.workflow.entity.permission.application.EntityListEntryScopeService.Type;
import com.workflow.entity.ui.application.UiConfigReleaseService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EntityListEntryScopeAccessTest {

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
        UserContext.clear();
    }

    @Test
    void onlyAuthorizedMenuCanSelectItsOverride() throws Exception {
        var mapper = new ObjectMapper();
        var scopes = mock(EntityListEntryScopeService.class);
        var menus = mock(SysMenuMapper.class);
        var roles = mock(CurrentUserRoleService.class);
        var lists = mock(EntityListConfigMapper.class);
        var releaseService = mock(UiConfigReleaseService.class);
        var desktop = new StaticListableBeanFactory(Map.of(
                "releaseService", releaseService, "capabilities", mock(EntityActionCapabilityService.class)));
        var access = new EntityListEntryScopeAccess(mapper, scopes, menus, roles, lists,
                mock(EntityDefinitionMapper.class), desktop.getBeanProvider(UiConfigReleaseService.class),
                null, null, null, desktop.getBeanProvider(EntityActionCapabilityService.class), null);

        var target = new EntityListConfig();
        target.setId("list-1");
        when(lists.findByEntityCodeAndListKey("expense", "main")).thenReturn(target);
        when(releaseService.resolveRuntimeList("list-1")).thenReturn(new EntityListConfigDTO());
        var menu = new SysMenu();
        menu.setId("menu-1");
        menu.setMenuType("C");
        menu.setStatus(SysMenu.Status.ENABLED.getValue());
        menu.setResourceType("ENTITY_LIST");
        menu.setEntityCode("expense");
        menu.setListKey("main");
        when(menus.selectById("menu-1")).thenReturn(menu);
        var entry = new Entry(Type.MENU, "menu-1", "main");
        when(scopes.find(entry, "expense", "main")).thenReturn(new Selection("expense", "main", List.of("team")));

        var request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        UserContext.setCurrentUser("user-1", "member");
        assertNull(access.resolve("expense", "main", "user-1"));
        String header = mapper.writeValueAsString(new EntityListEntryScopeAccess.Source(entry, Map.of()));
        request.addHeader(EntityListEntryScopeAccess.HEADER, URLEncoder.encode(header, StandardCharsets.UTF_8));

        when(menus.selectMenuIdsByUserId("user-1")).thenReturn(Set.of("another-menu"));
        assertThrows(ForbiddenException.class, () -> access.resolve("expense", "main", "user-1"));
        when(menus.selectMenuIdsByUserId("user-1")).thenReturn(Set.of("menu-1"));
        assertEquals(List.of("team"), access.resolve("expense", "main", "user-1").policyKeys());
        assertNull(access.resolve("expense", "unrelated", "user-1"));
    }
}
