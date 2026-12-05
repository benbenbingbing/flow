package com.workflow.embed.application.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.port.embed.EmbedFormPermissionPort;
import com.workflow.embed.application.port.EmbedRuntimeReleasePort;
import com.workflow.embed.domain.AuthenticatedEmbedSession;
import com.workflow.embed.domain.EmbedDirectTarget;
import com.workflow.embed.domain.EmbedErrorCode;
import com.workflow.embed.domain.EmbedException;
import com.workflow.embed.domain.EmbedNativeFormTarget;
import com.workflow.embed.domain.EmbedRuntimeReleaseSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import com.workflow.port.embed.EmbedPublishedFormPort;
import com.workflow.port.process.ProcessTaskPermissionPort;

class EmbedNativeFormTargetResolverTest {

    private final EmbedRuntimeReleasePort releasePort = mock(
            EmbedRuntimeReleasePort.class);
    private final EmbedFormPermissionPort accessPort = mock(
            EmbedFormPermissionPort.class);
    private final EmbedPublishedFormPort formRuntimePort = mock(EmbedPublishedFormPort.class);
    private final ProcessTaskPermissionPort tasks = mock(ProcessTaskPermissionPort.class);
    private final EmbedNativeFormTargetResolver resolver =
            new EmbedNativeFormTargetResolver(
                    releasePort, accessPort, formRuntimePort, new ObjectMapper(), new EmbedDirectFormAccess(accessPort, tasks));

    @BeforeEach
    void currentForm() {
        when(formRuntimePort.currentFormTarget("work_order", "form-1"))
                .thenReturn(new EmbedPublishedFormPort.VerifiedTarget("work_order", "form-1", "current-form-hash", 1));
    }

    @Test
    void existingSessionReadsRepublishedFormWithoutRepublishingView() {
        AuthenticatedEmbedSession session = listSession();
        when(releasePort.find("session-1", "view-1", "view-release-1")).thenReturn(listRelease());
        assertEquals("current-form-hash", resolver.resolveRoot(session).formReleaseId());
        when(formRuntimePort.currentFormTarget("work_order", "form-1"))
                .thenReturn(new EmbedPublishedFormPort.VerifiedTarget("work_order", "form-1", "new-form-hash", 1));
        EmbedNativeFormTarget refreshed = resolver.resolveRoot(session);
        assertEquals("new-form-hash", refreshed.formReleaseId());
        assertEquals(1, refreshed.formReleaseVersion());
        assertEquals("list-release-7", refreshed.listReleaseId());
    }

    @Test
    void listOnlySessionAllowsNativeCreateWithoutEmbedCapabilityCeiling() {
        AuthenticatedEmbedSession session = listSession();
        when(releasePort.find(
                "session-1", "view-1", "view-release-1"))
                .thenReturn(listRelease());

        EmbedNativeFormTarget target = resolver.authorize(
                session, "create", null);

        assertEquals("CREATE", target.entryMode());
        assertEquals("form-1", target.formId());
        assertNull(target.recordId());
        verifyNoInteractions(accessPort);
    }

    @Test
    void listOnlySessionNormalizesEditAndRunsMappedUserViewDataScope() {
        AuthenticatedEmbedSession session = listSession();
        when(releasePort.find(
                "session-1", "view-1", "view-release-1"))
                .thenReturn(listRelease());
        when(accessPort.authorizeView(
                new com.workflow.port.embed.EmbedFormPermissionPort.Target(
                        "work_order", "form-1", "current-form-hash", 1,
                        "list-1", "list-release-7", 7),
                "record-9", Map.of()))
                .thenReturn(Optional.of(
                        new com.workflow.port.embed.EmbedFormPermissionPort.ViewAccess(
                                "process-9", "list-1")));

        EmbedNativeFormTarget target = resolver.authorize(
                session, "edit", "record-9");

        assertEquals("VIEW", target.entryMode());
        assertEquals("record-9", target.recordId());
        assertEquals("process-9", target.processInstanceId());
        assertEquals("list-1", target.recordListKey());
        verify(accessPort).authorizeView(
                new com.workflow.port.embed.EmbedFormPermissionPort.Target(
                        "work_order", "form-1", "current-form-hash", 1,
                        "list-1", "list-release-7", 7),
                "record-9", Map.of());
    }

    @Test
    void initialFormEntryStillRequiresPublishedEmbedCapability() {
        AuthenticatedEmbedSession session = formSession();
        when(releasePort.find(
                "session-1", "view-1", "view-release-1"))
                .thenReturn(formRelease());

        assertThrows(
                EmbedException.class,
                () -> resolver.authorize(session, "VIEW", "record-9"));
        verifyNoInteractions(accessPort);
    }

    @Test
    void signedNonRootFormUsesItsOwnRecordAndMappedUserDataScope() {
        AuthenticatedEmbedSession session = formSession();
        when(releasePort.find(
                "session-1", "view-1", "view-release-1"))
                .thenReturn(formRelease());
        EmbedNativeFormTarget child = new EmbedNativeFormTarget(
                "customer", "child-form", "child-release", 7,
                null, null, null, "VIEW", null, null,
                Map.of(), Map.of(), Map.of());
        when(accessPort.authorizeView(
                new com.workflow.port.embed.EmbedFormPermissionPort.Target(
                        "customer", "child-form", "child-release", 7,
                        null, null, null),
                "child-record", Map.of()))
                .thenReturn(Optional.of(
                        new com.workflow.port.embed.EmbedFormPermissionPort.ViewAccess(null, "customer-default")));

        EmbedNativeFormTarget authorized = resolver.authorizePinnedForm(
                session, child, "edit", "child-record");

        assertEquals("VIEW", authorized.entryMode());
        assertEquals("child-record", authorized.recordId());
        assertEquals("customer-default", authorized.recordListKey());
        assertNull(authorized.listKey());
    }

    @Test
    void signedApprovalFormUsesMappedUserViewDataScopeWithoutEmbedCapabilityCeiling() {
        AuthenticatedEmbedSession session = listSession();
        when(releasePort.find(
                "session-1", "view-1", "view-release-1"))
                .thenReturn(listRelease());
        EmbedNativeFormTarget taskForm = new EmbedNativeFormTarget(
                "work_order", "task-form", "task-release", 3,
                "list-1", "list-release-7", 7,
                "VIEW", null, null,
                Map.of(), Map.of(), Map.of());
        when(accessPort.authorizeView(
                new com.workflow.port.embed.EmbedFormPermissionPort.Target(
                        "work_order", "task-form", "task-release", 3,
                        "list-1", "list-release-7", 7),
                "record-9", Map.of()))
                .thenReturn(Optional.of(
                        new com.workflow.port.embed.EmbedFormPermissionPort.ViewAccess(
                                "process-9", "list-1")));

        EmbedNativeFormTarget authorized = resolver.authorizePinnedForm(
                session, taskForm, "approve", "record-9");

        assertEquals("APPROVE", authorized.entryMode());
        assertEquals("record-9", authorized.recordId());
        assertEquals("process-9", authorized.processInstanceId());
        verify(accessPort).authorizeView(
                new com.workflow.port.embed.EmbedFormPermissionPort.Target(
                        "work_order", "task-form", "task-release", 3,
                        "list-1", "list-release-7", 7),
                "record-9", Map.of());
    }

    @Test
    void directApprovalKeepsTheSelectedTaskWhenOtherTasksRemainAfterTransfer() {
        AuthenticatedEmbedSession session = new AuthenticatedEmbedSession(
                "session-1", "app-1", "grant-1", "view-1", "view-release-1", "user-1", "alice",
                "https://portal.example", "channel-1234567890", "VIEW", "record-9",
                Map.of("formMode", "APPROVE", "taskId", "task-1"), Set.of("RECORD_VIEW"),
                Instant.parse("2026-09-01T00:30:00Z"), Instant.parse("2026-09-01T01:00:00Z"));
        when(releasePort.find("session-1", "view-1", "view-release-1")).thenReturn(
                new EmbedRuntimeReleaseSnapshot(
                        "view-release-1", "view-1", EmbedDirectTarget.viewKey("app-1", "work_order", "form:form-1", false), "View", 1,
                        "FORM", "work_order", null, null, null, "form-release-4", 4,
                        "[\"RECORD_VIEW\"]", "{}", "{}", "[]", "{}", "{}", "Alice", "zh-CN", "light", "seamless"));
        var target = new EmbedNativeFormTarget("work_order", "form-1", "current-form-hash", 1,
                null, null, null, "VIEW", "record-9", "process-9", Map.of(), Map.of(), Map.of());
        var record = new ProcessTaskPermissionPort.RecordCoordinates("work_order", "record-9", "process-9");
        var selected = new ProcessTaskPermissionPort.ApprovalTask("task-1", "审核");
        var other = new ProcessTaskPermissionPort.ApprovalTask("task-2", "复核");
        when(tasks.listActionableTasks("user-1", record)).thenReturn(List.of(selected, other), List.of(other));

        assertEquals(List.of(selected), resolver.resolveDirectForm(session, target).approvalTasks());
        EmbedException denied = assertThrows(EmbedException.class, () -> resolver.resolveDirectForm(session, target));
        assertEquals(EmbedErrorCode.EMBED_OPERATION_NOT_ALLOWED.name(), denied.errorCode());
    }

    private static AuthenticatedEmbedSession listSession() {
        return new AuthenticatedEmbedSession(
                "session-1", "app-1", "grant-1", "view-1",
                "view-release-1", "user-1", "alice",
                "https://portal.example", "channel-1234567890",
                "LIST", null, Map.of(), Set.of("LIST_QUERY"),
                Instant.parse("2026-09-01T00:30:00Z"),
                Instant.parse("2026-09-01T01:00:00Z"));
    }

    private static AuthenticatedEmbedSession formSession() {
        return new AuthenticatedEmbedSession(
                "session-1", "app-1", "grant-1", "view-1",
                "view-release-1", "user-1", "alice",
                "https://portal.example", "channel-1234567890",
                "VIEW", "record-9", Map.of(), Set.of(),
                Instant.parse("2026-09-01T00:30:00Z"),
                Instant.parse("2026-09-01T01:00:00Z"));
    }

    private static EmbedRuntimeReleaseSnapshot listRelease() {
        return release(
                "LIST", "list-1", "list-release-7", 7,
                "[\"LIST_QUERY\"]",
                "{\"resolved\":{\"defaultFormId\":\"form-1\"},"
                        + "\"entryModes\":[\"LIST\"]}");
    }

    private static EmbedRuntimeReleaseSnapshot formRelease() {
        return release(
                "FORM", null, null, null,
                "[\"RECORD_VIEW\"]",
                "{\"resolved\":{\"defaultFormId\":\"form-1\"},"
                        + "\"entryModes\":[\"VIEW\"]}");
    }

    private static EmbedRuntimeReleaseSnapshot release(
            String surfaceType,
            String listKey,
            String listReleaseId,
            Integer listReleaseVersion,
            String capabilities,
            String config) {
        return new EmbedRuntimeReleaseSnapshot(
                "view-release-1", "view-1", "view-key", "View", 1,
                surfaceType, "work_order", listKey,
                listReleaseId, listReleaseVersion,
                "form-release-4", 4,
                capabilities, "{}", "{}", "[]", "{}", config,
                "Alice", "zh-CN", "light", "seamless");
    }
}
