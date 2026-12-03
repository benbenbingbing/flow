package com.workflow.process.assignment.extension;

import com.workflow.port.system.SysPositionPort;
import com.workflow.port.entity.EntityCodeCatalogPort;
import com.workflow.port.entity.EntityUserFieldPort;
import com.workflow.process.assignment.application.RelativePositionPredecessor;

import com.workflow.process.assignment.application.InitiatorOrganizationSnapshotService;
import com.workflow.process.assignment.application.model.RelativeOrgPositionPreview;

import com.workflow.port.system.model.identity.position.InitiatorOrganizationSnapshot;
import com.workflow.port.system.error.identity.position.OrganizationPositionDirectoryException;
import com.workflow.port.system.SysOrganizationPort;
import com.workflow.port.system.error.identity.position.OrganizationPositionErrorCode;
import com.workflow.port.system.model.identity.position.OrganizationUnitSnapshot;
import com.workflow.port.system.model.identity.position.OrganizationUnitStateView;
import com.workflow.port.system.model.identity.position.PositionDefinitionView;
import com.workflow.port.system.model.identity.position.PositionDirectoryResultCode;
import com.workflow.port.system.model.identity.position.PositionHolderResolution;
import com.workflow.port.system.model.identity.position.PositionHolderView;
import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.port.process.error.assignment.PersonResolutionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RelativeOrgPositionPersonResolverTest {

    private SysOrganizationPort directory;
    private SysPositionPort positions;
    private InitiatorOrganizationSnapshotService snapshotService;
    private RelativeOrgPositionPersonResolver resolver;
    private EntityUserFieldPort entityFields;
    private EntityCodeCatalogPort entityCatalog;

    @BeforeEach
    void setUp() {
        directory = mock(SysOrganizationPort.class);
        positions = mock(SysPositionPort.class);
        snapshotService = new InitiatorOrganizationSnapshotService(
                directory);
        entityFields = mock(EntityUserFieldPort.class);
        entityCatalog = mock(EntityCodeCatalogPort.class);
        resolver = new RelativeOrgPositionPersonResolver(
                directory, positions, snapshotService, entityFields, entityCatalog, mock(RelativePositionPredecessor.class));
        when(positions.requireEnabledPosition("UNIT_LEADER"))
                .thenReturn(new PositionDefinitionView(
                        "UNIT_LEADER", "负责人", 1));
    }

    @Test
    void entityFieldUsesPersistedSingleUserAndCurrentOrganizationWithoutInitiatorSnapshot() {
        var params = new LinkedHashMap<>(config("UNIT_LEADER", Map.of("mode", "SELF"), "ALL"));
        params.putAll(Map.of("subject", "ENTITY_USER_FIELD", "entityCode", "expense", "fieldCode", "manager"));
        when(entityFields.requireUserReferenceField("expense", "manager"))
                .thenReturn(new EntityUserFieldPort.UserReferenceField("expense", "manager", false));
        when(entityFields.readUserKeys("expense", "record-1", "manager")).thenReturn(List.of("field-user"));
        when(directory.captureInitiatorSnapshot("field-user")).thenReturn(snapshot());
        when(directory.requireActiveOrganizationUnit("dept-team"))
                .thenReturn(new OrganizationUnitStateView("dept-team", "dept", "revision"));
        when(positions.findCurrentHolders("UNIT_LEADER", "dept-team")).thenReturn(resolved("dept-team", holder("leader")));
        var request = new PersonResolveRequest(1, null, "request-1", PersonResolveUsage.ASSIGNEE,
                "process-config-1", "definition-1", "instance-1", null, "approve", null, null,
                "expense", "record-1", "initiator-without-org", null, Map.of("manager", "other-user"), Map.of(), params);

        assertEquals("leader", resolver.resolve(request).principals().get(0).key());
        when(entityFields.readUserKeys("expense", "record-1", "manager")).thenReturn(List.of());
        assertEquals("RELATIVE_POSITION_FIELD_USER_UNAVAILABLE",
                assertThrows(PersonResolutionException.class, () -> resolver.resolve(request)).reasonCode());

        when(entityCatalog.findEntityCodeByProcessDefinitionId("process-config-1")).thenReturn("expense");
        when(entityFields.requireUserReferenceField("expense", "manager"))
                .thenReturn(new EntityUserFieldPort.UserReferenceField("expense", "manager", true));
        var validation = new com.workflow.contracts.process.assignment.model.PersonResolverConfigurationValidationRequest(
                PersonResolveUsage.ASSIGNEE, "CANDIDATE", false, "process-config-1", params);
        assertThrows(IllegalArgumentException.class, () -> resolver.validate(validation));
    }

    @Test
    void lowerCaseBusinessLevelAndPositionResolveAgainstCanonicalDirectoryCodes() {
        InitiatorOrganizationSnapshot snapshot = snapshot();
        Map<String, Object> variables = captured(snapshot, "zhangsan");
        when(directory.requireActiveOrganizationUnit(any()))
                .thenAnswer(invocation -> {
                    String id = invocation.getArgument(0);
                    String type = "org-1".equals(id) ? "org" : "dept";
                    return new OrganizationUnitStateView(
                            id, type, "revision-7");
                });
        when(positions.findCurrentHolders(
                org.mockito.ArgumentMatchers.eq("UNIT_LEADER"),
                org.mockito.ArgumentMatchers.eq("dept-first")))
                .thenReturn(resolved(
                        "dept-first", holder("leader")));

        var result = resolver.resolve(request(
                "zhangsan",
                variables,
                config(
                        "unit_leader",
                        Map.of(
                                "mode", "BUSINESS_LEVEL",
                                "businessLevelCode", "first_level_dept"),
                        "ERROR")));

        assertEquals(1, result.principals().size());
        assertEquals("leader", result.principals().get(0).key());
        verify(positions).requireEnabledPosition("UNIT_LEADER");
        verify(positions).findCurrentHolders(
                org.mockito.ArgumentMatchers.eq("UNIT_LEADER"),
                org.mockito.ArgumentMatchers.eq("dept-first"));
    }

    @Test
    void nearestValidatesEverySkippedLevelBeforeStartLevel() {
        Map<String, Object> variables = captured(snapshot(), "user-1");
        when(directory.requireActiveOrganizationUnit("dept-team"))
                .thenReturn(new OrganizationUnitStateView(
                        "dept-team", "dept", "revision-1"));
        when(directory.requireActiveOrganizationUnit("dept-mid"))
                .thenThrow(new OrganizationPositionDirectoryException(
                        OrganizationPositionErrorCode
                                .ORGANIZATION_UNIT_DISABLED,
                        "中间部门已停用"));

        PersonResolutionException failure = assertThrows(
                PersonResolutionException.class,
                () -> resolver.resolve(request(
                        "user-1",
                        variables,
                        config(
                                "UNIT_LEADER",
                                Map.of(
                                        "mode", "NEAREST_WITH_HOLDER",
                                        "startLevel", 2,
                                        "maxHops", 3),
                                "ALL"))));

        assertEquals("ORG_SNAPSHOT_INVALID", failure.reasonCode());
        verify(directory).requireActiveOrganizationUnit("dept-team");
        verify(directory).requireActiveOrganizationUnit("dept-mid");
        verify(positions, never()).findCurrentHolders(
                any(), any());
    }

    @Test
    void fixedAncestorPreviewReportsTheRealDepth() {
        InitiatorOrganizationSnapshot snapshot = snapshot();
        when(directory.captureInitiatorSnapshot("user-1"))
                .thenReturn(snapshot);
        when(directory.requireActiveOrganizationUnit(any()))
                .thenAnswer(invocation -> new OrganizationUnitStateView(
                        invocation.getArgument(0), "dept", "revision-9"));
        when(positions.findCurrentHolders(
                org.mockito.ArgumentMatchers.eq("UNIT_LEADER"),
                org.mockito.ArgumentMatchers.eq("dept-first")))
                .thenReturn(resolved(
                        "dept-first", holder("leader")));

        RelativeOrgPositionPreview preview = resolver.preview(
                "user-1",
                config(
                        "UNIT_LEADER",
                        Map.of(
                                "mode", "FIXED_ANCESTOR",
                                "ancestorHops", 2),
                        "ALL"));

        assertEquals(2, preview.matchedUnit().depth());
        assertTrue(preview.scannedUnits().stream().anyMatch(
                item -> item.depth() == 2
                        && "RESOLVED".equals(item.result())));
    }

    @Test
    void legacyPrimaryPolicyRejectsMultipleCurrentMembersInsteadOfPickingOne() {
        Map<String, Object> variables = captured(snapshot(), "user-1");
        when(directory.requireActiveOrganizationUnit(any())).thenAnswer(invocation ->
                new OrganizationUnitStateView(invocation.getArgument(0), "dept", "revision"));
        when(positions.findCurrentHolders("UNIT_LEADER", "dept-team"))
                .thenReturn(resolved("dept-team", holder("alice"), holder("bob")));
        var failure = assertThrows(PersonResolutionException.class, () -> resolver.resolve(request(
                "user-1", variables, config("UNIT_LEADER", Map.of("mode", "SELF"), "PRIMARY_OR_ERROR"))));
        assertEquals("AMBIGUOUS_POSITION_HOLDER", failure.reasonCode());
    }

    private Map<String, Object> captured(
            InitiatorOrganizationSnapshot snapshot,
            String idOrUsername) {
        when(directory.captureInitiatorSnapshot(idOrUsername))
                .thenReturn(snapshot);
        Map<String, Object> variables = new LinkedHashMap<>();
        snapshotService.captureTrustedSnapshot(
                variables, idOrUsername);
        return variables;
    }

    private PersonResolveRequest request(
            String initiator,
            Map<String, Object> variables,
            Map<String, Object> config) {
        return new PersonResolveRequest(
                1,
                "trace-1",
                "request-1",
                PersonResolveUsage.ASSIGNEE,
                "process-config-1",
                "definition-1",
                "instance-1",
                "business-1",
                "approve",
                "审批",
                null,
                null,
                null,
                initiator,
                null,
                variables,
                Map.of(),
                config);
    }

    private Map<String, Object> config(
            String positionCode,
            Map<String, Object> hierarchy,
            String multiplePolicy) {
        return Map.of(
                "schemaVersion", 1,
                "subject", "PROCESS_INITIATOR",
                "anchor", "DEPARTMENT",
                "positionCode", positionCode,
                "hierarchy", hierarchy,
                "multipleMatchPolicy", multiplePolicy);
    }

    private InitiatorOrganizationSnapshot snapshot() {
        return new InitiatorOrganizationSnapshot(
                1,
                "user-1",
                "zhangsan",
                "org-1",
                "dept-team",
                List.of(
                        new OrganizationUnitSnapshot(
                                "dept-team", "团队", "dept", "TEAM"),
                        new OrganizationUnitSnapshot(
                                "dept-mid", "二级部门", "dept",
                                "SECOND_LEVEL_DEPT"),
                        new OrganizationUnitSnapshot(
                                "dept-first", "一级部门", "dept",
                                "FIRST_LEVEL_DEPT"),
                        new OrganizationUnitSnapshot(
                                "org-1", "组织", "org", "COMPANY")),
                Instant.parse("2026-08-27T02:00:00Z"));
    }

    private PositionHolderView holder(
            String username) {
        return new PositionHolderView(
                "id-" + username,
                username,
                username);
    }

    private PositionHolderResolution resolved(
            String unitId,
            PositionHolderView... holders) {
        return new PositionHolderResolution(
                PositionDirectoryResultCode.RESOLVED,
                "UNIT_LEADER",
                unitId,
                List.of(holders),
                "revision-10");
    }
}
