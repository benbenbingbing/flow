package com.workflow.entity.form.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.contracts.entity.form.spi.FormFieldPrecheckProvider;
import com.workflow.core.error.BusinessForbiddenException;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.entity.data.application.EntityDataDynamicService;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityDefinition;
import com.workflow.entity.form.application.model.ResolvedEntityFormRelease;
import com.workflow.entity.form.application.validation.PublishedFormCrossFieldValidator;
import com.workflow.entity.form.infrastructure.persistence.record.EntityForm;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormField;
import com.workflow.entity.permission.application.EntityActionCapabilityService;
import com.workflow.entity.permission.application.EntityPermissionAction;
import com.workflow.entity.ui.application.UiConfigReleaseService;
import com.workflow.port.entity.context.ui.UiRuntimeResolutionContext;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublishedFormFieldPrecheckServiceTest {
    private final UiConfigReleaseService releases = mock(UiConfigReleaseService.class);
    private final EntityDefinitionMapper definitions = mock(EntityDefinitionMapper.class);
    private final EntityActionCapabilityService capabilities = mock(EntityActionCapabilityService.class);
    private final EntityDataDynamicService data = mock(EntityDataDynamicService.class);
    private final PublishedFormCrossFieldValidator state = mock(PublishedFormCrossFieldValidator.class);
    private final AtomicReference<FormFieldPrecheckProvider.Input> received = new AtomicReference<>();
    private final FormFieldPrecheckProvider provider = new FormFieldPrecheckProvider() {
        public String getCode() { return "budget"; }
        public String getDisplayName() { return "预算"; }
        public int getVersion() { return 2; }
        public Result validate(Input input) {
            received.set(input);
            return new Result(false, "预算不足");
        }
    };
    private final PublishedFormFieldPrecheckService service = new PublishedFormFieldPrecheckService(
            releases, definitions, capabilities, data, new FormFieldPrecheckRegistry(List.of(provider)),
            state, new JsonDocumentCodec(new ObjectMapper()));

    @Test
    void usesPublishedProviderParametersAndReceivesOnlyConfiguredUnsavedValues() {
        var coordinates = Map.<String, Object>of("recordId", "record");
        configure(coordinates, UiRuntimeResolutionContext.standalone());
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("customer", null);
        values.put("currency", "CNY");
        values.put("unselected", "不应传递");
        var result = service.precheck("form", request(coordinates, "CHANGE", values));

        assertEquals(new FormFieldPrecheckProvider.Result(false, "预算不足"), result);
        verify(capabilities).requireStandardPermission("expense", EntityPermissionAction.UPDATE);
        verify(data).requireAccessibleById("expense", "record", null);
        var input = received.get();
        assertEquals(0, input.value());
        assertEquals("record", input.recordId());
        assertEquals("expense", input.entityCode());
        assertEquals(Map.of("limit", 100), input.configuration());
        assertEquals("CNY", input.formData().get("currency"));
        assertTrue(input.formData().containsKey("customer"));
        assertNull(input.formData().get("customer"));
        assertFalse(input.formData().containsKey("missing"));
        assertFalse(input.formData().containsKey("unselected"));
    }

    @Test
    void rejectsSubmitUnconfiguredTriggerAndReadonlyTaskBeforeCallingProvider() {
        var coordinates = Map.<String, Object>of();
        configure(coordinates, UiRuntimeResolutionContext.standalone());
        assertThrows(IllegalArgumentException.class, () -> service.precheck("form", request(coordinates, "SUBMIT", Map.of())));
        assertThrows(IllegalArgumentException.class, () -> service.precheck("form", request(coordinates, "BLUR", Map.of())));

        configure(coordinates, UiRuntimeResolutionContext.activeTask(
                "history", "node", "task", "instance", "expense", "record").withReadonly(true));
        assertThrows(BusinessForbiddenException.class, () -> service.precheck("form", request(coordinates, "CHANGE", Map.of())));
        assertNull(received.get());
    }

    private void configure(Map<String, Object> coordinates, UiRuntimeResolutionContext entry) {
        var form = new EntityForm();
        form.setEntityId("entity");
        var owner = field("amount");
        owner.setValidationRules("""
                {"customValidators":{"version":1,"rules":[{"name":"remote_field_precheck","version":1,
                "params":{"providerCode":"budget","providerVersion":2,"fieldCodes":["customer","currency","missing"],
                "configuration":{"limit":100}},"triggers":["CHANGE"]}]}}
                """);
        form.setFields(List.of(owner, field("customer"), field("currency"), field("missing")));
        when(releases.resolveAuthorizedRuntimeFormRelease("form", "hash", coordinates))
                .thenReturn(new ResolvedEntityFormRelease(form, "hash", 1));
        when(releases.authorizeRuntimeContext("form", coordinates)).thenReturn(entry);
        EntityDefinition definition = new EntityDefinition();
        definition.setEntityCode("expense");
        when(definitions.selectById("entity")).thenReturn(definition);
        when(state.editableInMode(form, owner, "edit")).thenReturn(true);
    }

    private static EntityFormField field(String code) {
        var field = new EntityFormField();
        field.setFieldCode(code);
        return field;
    }

    private static PublishedFormFieldPrecheckService.Request request(Map<String, Object> context, String trigger,
            Map<String, Object> values) {
        return new PublishedFormFieldPrecheckService.Request("hash", context, "amount", trigger, 0, values);
    }
}
