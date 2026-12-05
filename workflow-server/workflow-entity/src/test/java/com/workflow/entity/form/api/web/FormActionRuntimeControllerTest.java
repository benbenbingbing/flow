package com.workflow.entity.form.api.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.workflow.entity.form.api.request.FormActionResolveRequest;
import com.workflow.entity.form.api.response.FormActionRuntimeDTO;
import com.workflow.entity.form.application.EntityFormActionService;
import com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext;
import com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext.AuthorizedTarget;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class FormActionRuntimeControllerTest {

    @Test
    void embedButtonsRemainTheExactNativeFlowResolution() {
        EntityFormActionService service = mock(EntityFormActionService.class);
        FormActionResolveRequest body = new FormActionResolveRequest();
        FormActionRuntimeDTO save = action("save", "builtin");
        FormActionRuntimeDTO custom = action("approve-extra", "custom");
        FormActionRuntimeDTO close = action("close", "builtin");
        var request = new MockHttpServletRequest();
        var target = new AuthorizedTarget("order", "form", "release", 1, "VIEW", "record", "default");
        request.setAttribute(EmbedDelegatedRequestContext.TARGET_ATTRIBUTE, target);
        when(service.resolve(body, target)).thenReturn(List.of(save, custom, close));
        FormActionRuntimeController controller =
                new FormActionRuntimeController(service);

        controller.resolve(body, request);

        verify(service).resolve(body, target);
        assertTrue(save.isVisible());
        assertTrue(save.isEnabled());
        assertTrue(custom.isVisible());
        assertTrue(custom.isEnabled());
        assertTrue(close.isVisible());
        assertTrue(close.isEnabled());
    }

    @Test
    void actionExecuteKeepsExactFlowCustomButtonResolution() {
        EntityFormActionService service = mock(EntityFormActionService.class);
        FormActionResolveRequest body = new FormActionResolveRequest();
        FormActionRuntimeDTO allowed = action("future-widget-action", "custom");
        allowed.setReason("Flow 行级规则允许");
        FormActionRuntimeDTO deniedByFlow = action("restricted-action", "custom");
        deniedByFlow.setVisible(false);
        deniedByFlow.setEnabled(false);
        deniedByFlow.setReason("Flow 数据权限拒绝");
        when(service.resolve(body, null)).thenReturn(List.of(allowed, deniedByFlow));
        new FormActionRuntimeController(service).resolve(body, new MockHttpServletRequest());

        assertTrue(allowed.isVisible());
        assertTrue(allowed.isEnabled());
        assertTrue("Flow 行级规则允许".equals(allowed.getReason()));
        assertFalse(deniedByFlow.isVisible());
        assertFalse(deniedByFlow.isEnabled());
        assertTrue("Flow 数据权限拒绝".equals(
                deniedByFlow.getReason()));
    }

    private static FormActionRuntimeDTO action(String key, String type) {
        FormActionRuntimeDTO value = new FormActionRuntimeDTO();
        value.setKey(key);
        value.setType(type);
        value.setVisible(true);
        value.setEnabled(true);
        return value;
    }
}
