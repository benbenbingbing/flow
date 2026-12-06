package com.workflow.entity.form.infrastructure.adapter;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.entity.data.api.response.EntityDataDTO;
import com.workflow.entity.data.application.EntityDataActionService;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityDefinition;
import com.workflow.entity.form.api.response.FormActionRuntimeDTO;
import com.workflow.entity.form.application.EntityFormActionService;
import com.workflow.entity.form.application.model.ResolvedEntityFormRelease;
import com.workflow.entity.form.infrastructure.persistence.record.EntityForm;
import com.workflow.entity.list.application.EntityListRuntimeService;
import com.workflow.entity.ui.application.UiConfigReleaseService;
import com.workflow.port.embed.EmbedFormPermissionPort;
import com.workflow.port.entity.context.ui.UiRuntimeResolutionContext;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EntityEmbedNativeFormAccessAdapterTest {

    private static final EmbedFormPermissionPort.Target TARGET =
            new EmbedFormPermissionPort.Target("work_order", "form-1", "current-digest", 1, null, null, null);
    private final UiConfigReleaseService releases = mock(UiConfigReleaseService.class);
    private final EntityDefinitionMapper definitions = mock(EntityDefinitionMapper.class);
    private final EntityFormActionService actions = mock(EntityFormActionService.class);
    private final EntityDataActionService details = mock(EntityDataActionService.class);
    private final EntityEmbedNativeFormAccessAdapter adapter = new EntityEmbedNativeFormAccessAdapter(
            releases, definitions, details, mock(EntityListRuntimeService.class),
            actions, new ObjectMapper());

    @Test
    void checksNativeActionForMatchingCurrentPublishedForm() {
        EntityForm form = publishedForm("current-digest");
        EntityDefinition entity = new EntityDefinition();
        entity.setId("entity-1");
        when(definitions.findByEntityCode("work_order")).thenReturn(Optional.of(entity));
        FormActionRuntimeDTO save = new FormActionRuntimeDTO();
        save.setKey("save");
        save.setType("built-in");
        save.setVisible(true);
        save.setEnabled(true);
        when(actions.resolveTrustedPublishedSnapshot(form, entity, "create", null)).thenReturn(List.of(save));

        adapter.requireCreateAction(TARGET, "save");

        verify(actions).resolveTrustedPublishedSnapshot(form, entity, "create", null);
    }

    @Test
    void directFormRetainsTheListUsedByTheMappedUsersDetailRead() {
        publishedForm("current-digest");
        EntityDefinition entity = new EntityDefinition();
        entity.setId("entity-1");
        when(definitions.findByEntityCode("work_order")).thenReturn(Optional.of(entity));
        EntityDataDTO draft = new EntityDataDTO();
        draft.setId("draft");
        when(details.findDetailReadOnly("work_order", "draft", null, null))
                .thenReturn(Optional.of(new EntityDataActionService.ReadOnlyDetail(draft, "default-list")));

        assertEquals(new EmbedFormPermissionPort.ViewAccess(null, "default-list"),
                adapter.authorizeView(TARGET, "draft", Map.of()).orElseThrow());
    }

    @Test
    void rejectsChangedPublicationBeforeReadingActions() {
        publishedForm("changed-digest");

        assertThrows(IllegalStateException.class, () -> adapter.requireCreateAction(TARGET, "save"));

        verifyNoInteractions(actions);
    }

    @Test
    void usesOnlyDeclaredPublishedParameters() {
        EntityForm form = publishedForm("current-digest");
        EntityDefinition entity = new EntityDefinition();
        entity.setId("entity-1");
        when(definitions.findByEntityCode("work_order")).thenReturn(Optional.of(entity));
        form.setViewConfig("""
                {"inputParameterSchema":{"properties":{"sourceNo":{"type":"string"}},"required":["sourceNo"]}}
                """);

        assertEquals(Map.of("sourceNo", "WO-7421"),
                adapter.resolvePageParameters(TARGET, Map.of("sourceNo", "WO-7421")));
        assertThrows(IllegalArgumentException.class, () -> adapter.resolvePageParameters(TARGET, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> adapter.resolvePageParameters(TARGET, Map.of("sourceNo", "WO-7421", "taskId", "other")));
    }

    private EntityForm publishedForm(String digest) {
        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        when(releases.resolveRuntimeFormRelease("form-1", "current-digest", 1,
                UiRuntimeResolutionContext.historical(null, null)))
                .thenReturn(new ResolvedEntityFormRelease(form, digest, 1));
        return form;
    }
}
