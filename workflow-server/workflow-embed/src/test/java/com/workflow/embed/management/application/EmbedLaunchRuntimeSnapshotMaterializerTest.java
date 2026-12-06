package com.workflow.embed.management.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.error.ForbiddenException;
import com.workflow.embed.application.runtime.EmbedDirectFormAccess;
import com.workflow.embed.domain.EmbedDirectTarget;
import com.workflow.embed.domain.EmbedErrorCode;
import com.workflow.embed.domain.EmbedException;
import com.workflow.embed.domain.EmbedFlowUser;
import com.workflow.embed.domain.EmbedReleaseSnapshot;
import com.workflow.embed.management.domain.EmbedManagementModel.ResolvedResource;
import com.workflow.embed.management.support.InMemoryEmbedManagementRepository;
import com.workflow.port.embed.EmbedFormPermissionPort;
import com.workflow.port.embed.EmbedListDataPort;
import com.workflow.port.embed.EmbedPublishedListDependencyPort;
import com.workflow.port.embed.EmbedRequestUserScopePort;
import com.workflow.port.embed.model.runtime.EmbedNativeListDependencyClosure.ListCoordinate;
import com.workflow.port.entity.EntityFormPort;
import com.workflow.port.process.ProcessTaskPermissionPort;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EmbedLaunchRuntimeSnapshotMaterializerTest {

    private static final Instant NOW = Instant.parse("2026-08-31T01:00:00Z");
    private static final EmbedFlowUser USER = new EmbedFlowUser("user-1", "alice", true, false, false);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final InMemoryEmbedManagementRepository repository =
            new InMemoryEmbedManagementRepository();
    private EmbedLaunchRuntimeSnapshotMaterializer materializer;
    private EmbedPublishedListDependencyPort dependencyPort;
    private EntityFormPort newDataFormRuntimePort;
    private final EmbedListDataPort lists = mock(EmbedListDataPort.class);
    private final EmbedFormPermissionPort forms = mock(EmbedFormPermissionPort.class);
    private final ProcessTaskPermissionPort tasks = mock(ProcessTaskPermissionPort.class);
    private final com.workflow.port.process.ProcessInstancePort instances = mock(com.workflow.port.process.ProcessInstancePort.class);
    private final com.workflow.port.process.ProcessTaskPort taskDetails = mock(com.workflow.port.process.ProcessTaskPort.class);
    private final EmbedRequestUserScopePort userScope = mock(EmbedRequestUserScopePort.class);
    private final EmbedRequestUserScopePort.Scope scope = mock(EmbedRequestUserScopePort.Scope.class);

    @BeforeEach
    void setUp() {
        repository.resolvedResource = resolved("list-release-1", 3L,
                "form-release-1", 5L);
        dependencyPort = target -> new com.workflow.port.embed.EmbedPublishedListDependencyPort.ResolvedList(
                new ListCoordinate(
                        target.entityCode(), target.listKey(), "list-1",
                        target.listReleaseId(), target.listReleaseVersion()),
                List.of());
        newDataFormRuntimePort = mock(EntityFormPort.class);
        when(newDataFormRuntimePort.resolveNewRecordForm("work_order"))
                .thenReturn(Optional.of(new EntityFormPort.ResolvedForm("form-1", "form-release-1", 5)));
        when(newDataFormRuntimePort.resolveRecordViewForm("work_order", "record-2")).thenReturn(Optional.of("form-1"));
        when(userScope.open(USER.id(), USER.username(), "lch-direct")).thenReturn(scope);
        rebuildMaterializer();
    }

    private void rebuildMaterializer() {
        materializer = new EmbedLaunchRuntimeSnapshotMaterializer(
                new EmbedViewConfigurationValidator(objectMapper, repository),
                repository,
                objectMapper,
                dependencyPort,
                newDataFormRuntimePort);
    }

    @Test
    void directListPinsTheCheckedVersionAndRechecksPermissionOnSnapshotReuse() {
        var target = EmbedDirectTarget.parse("work_order", null, "LIST", "supplier_open", null);
        var service = directTargets();

        EmbedReleaseSnapshot snapshot = service.materialize(target, "view-1", USER, "lch-direct", NOW, Map.of()).snapshot();

        assertEquals("list-release-1", repository.releases.get("view-1").get(0).listReleaseId());
        var ordered = inOrder(userScope, lists, scope);
        ordered.verify(userScope).open(USER.id(), USER.username(), "lch-direct");
        ordered.verify(lists).resolvePageParameters("work_order", "supplier_open", "list-release-1", 3, Map.of());
        ordered.verify(scope).close();
        assertEquals(snapshot.id(), service.materialize(target, "view-1", USER, "lch-direct", NOW, Map.of()).snapshot().id());
        when(lists.resolvePageParameters("work_order", "supplier_open", "list-release-1", 3, Map.of()))
                .thenThrow(new ForbiddenException("no list access"));

        var denied = assertThrows(EmbedException.class,
                () -> service.materialize(target, "view-1", USER, "lch-direct", NOW, Map.of()));
        assertEquals(EmbedErrorCode.EMBED_OPERATION_NOT_ALLOWED, denied.getErrorCode());
        assertEquals(1, repository.releases.get("view-1").size());
    }

    @Test
    void directFormRequiresRecordAccessOrAnAuthorizedCreateActionBeforePersisting() {
        repository.resolvedResource = new ResolvedResource("work_order", null, "form-1",
                null, null, "form-release-1", 5L,
                List.of(), List.of("title"), List.of(), List.of(), List.of("saveAndStart"), true);
        var permissions = new EmbedFormPermissionPort.Target(
                "work_order", "form-1", "form-release-1", 5, null, null, null);
        var service = directTargets();

        var view = EmbedDirectTarget.parse("work_order", "record-2", "VIEW", null, null);
        var denied = assertThrows(EmbedException.class,
                () -> service.materialize(view, "view-1", USER, "lch-direct", NOW, Map.of()));
        assertEquals(EmbedErrorCode.EMBED_OPERATION_NOT_ALLOWED, denied.getErrorCode());
        assertTrue(repository.releases.isEmpty());
        when(forms.authorizeView(permissions, "record-2", Map.of()))
                .thenReturn(Optional.of(new EmbedFormPermissionPort.ViewAccess("process-1", null)));
        service.materialize(view, "view-1", USER, "lch-direct", NOW, Map.of());

        doThrow(new EmbedFormPermissionPort.OperationNotAllowedException("save unavailable"))
                .when(forms).requireCreateAction(permissions, "save");
        var create = EmbedDirectTarget.parse("work_order", null, "CREATE", null, null);
        service.materialize(create, "view-1", USER, "lch-direct", NOW, Map.of());
        var ordered = inOrder(forms);
        ordered.verify(forms).requireCreateAction(permissions, "save");
        ordered.verify(forms).requireCreateAction(permissions, "saveAndStart");
        assertEquals(2, repository.releases.get("view-1").size());
        assertEquals("form-release-1", repository.releases.get("view-1").get(1).formReleaseId());
    }

    @Test
    void directEditFixesTheRecordAndProtectsValidatedParameters() {
        var permissionTarget = directFormTarget();
        var edit = EmbedDirectTarget.parse("work_order", "record-2", "EDIT", null, null);
        assertEquals(com.workflow.embed.domain.EmbedEntryMode.VIEW, edit.mode());
        var service = directTargets();
        doThrow(new EmbedFormPermissionPort.OperationNotAllowedException("no edit access"))
                .doNothing().when(forms).requireEditAction(permissionTarget, "record-2");
        when(forms.resolvePageParameters(permissionTarget, Map.of("sourceNo", "WO-7421")))
                .thenReturn(Map.of("sourceNo", "WO-7421"));

        assertEquals(403, assertThrows(EmbedException.class, () -> service.materialize(
                edit, "view-1", USER, "lch-direct", NOW, Map.of())).getStatus());
        assertTrue(repository.releases.isEmpty());

        var result = service.materialize(edit, "view-1", USER, "lch-direct", NOW, Map.of("sourceNo", "WO-7421"));
        assertEquals(Map.of("formMode", "EDIT", "parameters", Map.of("sourceNo", "WO-7421")), result.context());
    }

    @Test
    void directApprovalChecksTasksAgainstTheBoundRecordAndPinsAnExplicitOrUniqueTask() {
        var permissionTarget = directFormTarget();
        when(forms.authorizeView(permissionTarget, "record-2", Map.of())).thenReturn(Optional.empty());
        when(instances.listRoundsByRecord("work_order", "record-2")).thenReturn(List.of(
                new com.workflow.port.process.model.query.ProcessRoundView("process-1", 1, null, null, NOW, null)));
        var detail = new com.workflow.port.process.model.query.ProcessTaskDetail(null, null,
                new com.workflow.port.process.model.query.ProcessTaskDetail.FormSummary("form-1", null, "审批页", false), null);
        when(taskDetails.getTaskDetail("task-1")).thenReturn(detail);
        when(taskDetails.getTaskDetail("task-2")).thenReturn(detail);
        var record = new ProcessTaskPermissionPort.RecordCoordinates("work_order", "record-2", "process-1");
        var review = new ProcessTaskPermissionPort.ApprovalTask("task-1", "初审");
        var finance = new ProcessTaskPermissionPort.ApprovalTask("task-2", "财务审批");
        when(tasks.listActionableTasks(USER.id(), record)).thenReturn(List.of(review, finance));
        var service = directTargets();
        var wrongTask = EmbedDirectTarget.parse("work_order", "record-2", "APPROVE", null, "other-task");

        assertEquals(403, assertThrows(EmbedException.class, () -> service.materialize(
                wrongTask, "view-1", USER, "lch-direct", NOW, Map.of())).getStatus());
        assertTrue(repository.releases.isEmpty());

        doThrow(new EmbedFormPermissionPort.OperationNotAllowedException("no edit access"))
                .when(forms).requireEditAction(permissionTarget, "record-2");
        var approval = EmbedDirectTarget.parse("work_order", "record-2", "APPROVE", null, null);
        assertEquals(List.of("APPROVE"), service.recordEntryOptions(approval, USER, "lch-direct"));
        var chooser = service.materialize(approval, "view-1", USER, "lch-direct", NOW, Map.of());
        assertEquals(Map.of("formMode", "APPROVE", "processInstanceId", "process-1"), chooser.context());

        var explicit = EmbedDirectTarget.parse("work_order", "record-2", "APPROVE", null, "task-2");
        var chosen = service.materialize(explicit, "view-1", USER, "lch-direct", NOW, Map.of());
        assertEquals(chooser.snapshot().id(), chosen.snapshot().id());
        assertEquals(Map.of("formMode", "APPROVE", "processInstanceId", "process-1", "taskId", "task-2"), chosen.context());

        when(tasks.listActionableTasks(USER.id(), record)).thenReturn(List.of(review));
        assertEquals(Map.of("formMode", "APPROVE", "processInstanceId", "process-1", "taskId", "task-1"),
                service.materialize(approval, "view-1", USER, "lch-direct", NOW, Map.of()).context());
    }

    @Test
    void directFormRejectsModeAndCoordinateMismatches() {
        assertThrows(EmbedException.class, () -> EmbedDirectTarget.parse("work_order", null, "EDIT", null, null));
        assertThrows(EmbedException.class, () -> EmbedDirectTarget.parse("work_order", "rec", "VIEW", null, "task-1"));
        assertThrows(EmbedException.class, () -> EmbedDirectTarget.parse("work_order", "rec", "CREATE", null, null));
        assertThrows(EmbedException.class, () -> EmbedDirectTarget.parse("work_order", null, "APPROVE", "default", null));
    }

    private EmbedFormPermissionPort.Target directFormTarget() {
        repository.resolvedResource = new ResolvedResource("work_order", null, "form-1",
                null, null, "form-release-1", 5L,
                List.of(), List.of("title"), List.of(), List.of(), List.of("save"), true);
        var target = new EmbedFormPermissionPort.Target("work_order", "form-1", "form-release-1", 5, null, null, null);
        when(forms.authorizeView(target, "record-2", Map.of()))
                .thenReturn(Optional.of(new EmbedFormPermissionPort.ViewAccess("process-1", null)));
        return target;
    }

    private EmbedDirectTargetService directTargets() {
        return new EmbedDirectTargetService(repository, materializer, lists, forms, userScope,
                objectMapper, new EmbedDirectFormAccess(forms, tasks), newDataFormRuntimePort, instances, taskDetails);
    }

    @Test
    void sameViewConfigurationAndActiveReleaseReuseOneSnapshot() {
        EmbedReleaseSnapshot first = materialize();
        EmbedReleaseSnapshot second = materialize();

        assertEquals(first.id(), second.id());
        assertEquals(1, repository.releases.get("view-1").size());
    }

    @Test
    void changedFlowActiveReleaseCreatesANewSnapshot() {
        EmbedReleaseSnapshot first = materialize();
        repository.resolvedResource = resolved("list-release-2", 4L,
                "form-release-2", 6L);

        EmbedReleaseSnapshot second = materialize();

        assertNotEquals(first.id(), second.id());
        assertEquals(2, repository.releases.get("view-1").size());
        assertEquals("list-release-2",
                repository.releases.get("view-1").get(1).listReleaseId());
    }

    @Test
    void targetDefaultFormActiveChangeOnlyAffectsNewMaterialization()
            throws Exception {
        ListCoordinate child = new ListCoordinate(
                "asset", "selectable", "asset-list",
                "asset-list-release-5", 5);
        dependencyPort = target -> {
            boolean root = "work_order".equals(target.entityCode());
            return new com.workflow.port.embed.EmbedPublishedListDependencyPort.ResolvedList(
                    new ListCoordinate(
                            target.entityCode(), target.listKey(),
                            root ? "list-1" : "asset-list",
                            target.listReleaseId(),
                            target.listReleaseVersion()),
                    root ? List.of(child) : List.of());
        };
        AtomicReference<com.workflow.port.entity.EntityFormPort.ResolvedForm> active =
                new AtomicReference<>(new com.workflow.port.entity.EntityFormPort.ResolvedForm(
                        "asset-form", "asset-form-release-1", 1));
        when(newDataFormRuntimePort.resolveNewRecordForm(anyString())).thenAnswer(call ->
                "asset".equals(call.getArgument(0)) ? Optional.ofNullable(active.get()) : Optional.empty());
        rebuildMaterializer();

        EmbedReleaseSnapshot first = materialize();
        String firstConfig = repository.releases.get("view-1")
                .get(0).configJson();
        active.set(new com.workflow.port.entity.EntityFormPort.ResolvedForm(
                "asset-form", "asset-form-release-2", 2));
        EmbedReleaseSnapshot second = materialize();

        assertNotEquals(first.id(), second.id());
        assertTrue(firstConfig.contains("asset-form-release-1"));
        assertFalse(firstConfig.contains("asset-form-release-2"));
        assertTrue(repository.releases.get("view-1").get(1)
                .configJson().contains("asset-form-release-2"));
    }

    @Test
    void noTargetDefaultFormIsAuthoritativelyResolvedWithoutCoordinates()
            throws Exception {
        ListCoordinate child = new ListCoordinate(
                "asset", "selectable", "asset-list",
                "asset-list-release-5", 5);
        dependencyPort = target -> {
            boolean root = "work_order".equals(target.entityCode());
            return new com.workflow.port.embed.EmbedPublishedListDependencyPort.ResolvedList(
                    new ListCoordinate(
                            target.entityCode(), target.listKey(),
                            root ? "list-1" : "asset-list",
                            target.listReleaseId(),
                            target.listReleaseVersion()),
                    root ? List.of(child) : List.of());
        };
        rebuildMaterializer();

        materialize();

        var config = objectMapper.readTree(repository.releases.get("view-1")
                .get(0).configJson());
        var childNode = config.path("nativeListDependencyClosure")
                .path("nodes").findValuesAsText("listConfigId");
        assertTrue(childNode.contains("asset-list"));
        var nodes = config.path("nativeListDependencyClosure").path("nodes");
        var assetNode = java.util.stream.StreamSupport.stream(
                        nodes.spliterator(), false)
                .filter(node -> "asset-list".equals(
                        node.path("list").path("listConfigId").asText()))
                .findFirst().orElseThrow();
        assertTrue(assetNode.path("defaultFormResolved").asBoolean());
        assertTrue(assetNode.path("defaultForm").isNull());
    }

    private EmbedReleaseSnapshot materialize() {
        return materializer.materialize(
                "view-1",
                "LIST",
                currentConfig(),
                "app-1",
                Instant.parse("2026-08-31T01:00:00Z"), ignored -> {});
    }

    private static ResolvedResource resolved(
            String listReleaseId,
            long listVersion,
            String formReleaseId,
            long formVersion) {
        return new ResolvedResource(
                "work_order", "supplier_open", "form-1",
                listReleaseId, listVersion, formReleaseId, formVersion,
                List.of("id", "title"), List.of("id", "title"),
                List.of(), List.of(), List.of("view"), true);
    }

    private static String currentConfig() {
        return """
                {
                  "target":{"entityCode":"work_order","listKey":"supplier_open",
                    "defaultFormId":"form-1"},
                  "entryModes":["LIST","VIEW"],
                  "capabilities":["LIST_QUERY","RECORD_VIEW"],
                  "fieldPolicy":{"mode":"EXPLICIT","visible":["id","title"],
                    "queryable":["title"],"writable":[],"returnable":["id"]},
                  "actionPolicy":{"allowed":["view"]},
                  "contextSchema":{},"contextBindings":[],"ui":{}
                }
                """;
    }
}
