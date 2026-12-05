package com.workflow.process.archive;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.port.migration.EntityHistoryImportPort;
import com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext.AuthorizedTarget;
import com.workflow.core.error.ForbiddenException;
import com.workflow.process.archive.infrastructure.persistence.ProcessArchiveMapper;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessVersionHistoryMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProcessArchiveListTest {
    @Test void summaryChecksRecordAccessWithoutExpandingEntity() {
        var entities = mock(EntityHistoryImportPort.class);
        var mapper = mock(ProcessArchiveMapper.class);
        var service = new ProcessArchiveService(mock(ProcessVersionHistoryMapper.class), entities, mapper, new ObjectMapper());
        when(mapper.list("expense", "record")).thenReturn(List.of(
                new ProcessArchiveMapper.Header("archive", "历史流程", "APPROVED", "source", "source-id")));
        assertEquals("archive", service.listForUser("expense", "record", null).get(0).get("id"));
        var order = inOrder(entities, mapper);
        order.verify(entities).requireReadable("expense", "record", null);
        order.verify(mapper).list("expense", "record");
        verify(entities, never()).readable(anyString(), anyString(), nullable(String.class));
    }

    @Test void deniedRecordCannotProbeArchiveExistence() {
        var entities = mock(EntityHistoryImportPort.class);
        var mapper = mock(ProcessArchiveMapper.class);
        doThrow(new ForbiddenException("无权访问")).when(entities).requireReadable("expense", "record", null);
        var service = new ProcessArchiveService(mock(ProcessVersionHistoryMapper.class), entities, mapper, new ObjectMapper());
        assertThrows(ForbiddenException.class, () -> service.listForUser("expense", "record", null));
        verifyNoInteractions(mapper);
    }

    @Test void embedSummaryUsesListScopeOnlyForTheAuthorizedRecord() {
        var entities = mock(EntityHistoryImportPort.class);
        var mapper = mock(ProcessArchiveMapper.class);
        var service = new ProcessArchiveService(mock(ProcessVersionHistoryMapper.class), entities, mapper, new ObjectMapper());
        var target = new AuthorizedTarget("expense", "form", "release", 1, "VIEW", "record", "expense_list");

        service.listForUser("expense", "record", target);

        verify(entities).requireReadable("expense", "record", "expense_list");
        assertThrows(ForbiddenException.class, () -> service.listForUser("expense", "other", target));
        verify(mapper, never()).list("expense", "other");
    }

    @Test void portListsCallerAuthorizedArchivesWithoutEntityPermissionCheck() {
        var entities = mock(EntityHistoryImportPort.class);
        var mapper = mock(ProcessArchiveMapper.class);
        var service = new ProcessArchiveService(mock(ProcessVersionHistoryMapper.class), entities, mapper, new ObjectMapper());
        when(mapper.list("expense", "record")).thenReturn(List.of(
                new ProcessArchiveMapper.Header("archive", "历史流程", "APPROVED", "source", "source-id")));

        assertEquals("archive", service.list("expense", "record").get(0).get("id"));
        verifyNoInteractions(entities);
    }

    @Test void draftUsesTheSourceListForArchiveAuthorizationAndReturnsAnEmptyHistory() {
        var entities = mock(EntityHistoryImportPort.class);
        var mapper = mock(ProcessArchiveMapper.class);
        var service = new ProcessArchiveService(mock(ProcessVersionHistoryMapper.class), entities, mapper, new ObjectMapper());
        var source = new ProcessArchiveService.ListSource("expense", "draft", "my-list", "list-hash", "{}");

        assertEquals(List.of(), service.listForUser("expense", "draft", null, source));
        var order = inOrder(entities, mapper);
        order.verify(entities).readableFromList("expense", "draft", "my-list", "list-hash", "{}");
        order.verify(mapper).list("expense", "draft");
        assertThrows(ForbiddenException.class, () -> service.listForUser("expense", "other", null, source));
        verify(mapper, never()).list("expense", "other");
    }

    @Test void archiveEndpointsBindTheSourceListFromQueryParameters() throws Exception {
        var archives = mock(ProcessArchiveService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ProcessArchiveController(archives)).build();
        var source = new ProcessArchiveService.ListSource("expense", "draft", "my-list", "list-hash", "{}");

        mvc.perform(get("/api/process-archives")
                .param("entityCode", "expense").param("recordId", "draft")
                .param("listKey", "my-list").param("listConfigHash", "list-hash").param("runtimeContext", "{}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/process-archives/{id}", "archive")
                .param("entityCode", "expense").param("recordId", "draft")
                .param("listKey", "my-list").param("listConfigHash", "list-hash").param("runtimeContext", "{}"))
                .andExpect(status().isOk());

        verify(archives).listForUser("expense", "draft", null, source);
        verify(archives).detailForUser("archive", null, source);
    }
}
