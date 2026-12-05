package com.workflow.embed.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.port.embed.runtime.annotation.EmbedDelegatedRuntimeApi;
import com.workflow.port.embed.EmbedPublishedFormPort;
import com.workflow.port.embed.EmbedPublishedListPort;
import com.workflow.port.embed.EmbedProcessRecordPort;
import com.workflow.port.embed.EmbedRelatedTargetPort;
import com.workflow.embed.application.runtime.EmbedNativeFormTargetResolver;
import com.workflow.embed.domain.AuthenticatedEmbedSession;
import com.workflow.embed.domain.EmbedException;
import com.workflow.embed.domain.EmbedNativeFormTarget;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;

class EmbedDelegatedRuntimePolicyTest {

    private com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext.Scope sessionScope;
    @org.junit.jupiter.api.BeforeEach
    void openSession() { sessionScope=com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext.openSession("session-1","release-1"); }
    @org.junit.jupiter.api.AfterEach
    void closeSession() {sessionScope.close();}

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EmbedNativeFormTargetResolver targetResolver = mock(
            EmbedNativeFormTargetResolver.class);
    private final EmbedPublishedFormPort formRuntimePort = mock(
            EmbedPublishedFormPort.class);
    private final EmbedPublishedListPort listRuntimePort = mock(
            EmbedPublishedListPort.class);
    private final EmbedNativeFormTarget root = new EmbedNativeFormTarget(
            "order", "form-1", "form-release-1", 3,
            "default", "list-release-1", 2,
            "VIEW", "record-1", "process-1",
            Map.of(), Map.of(), Map.of());

    @Test
    void rootMetadataUsesUriTemplateBindingInsteadOfEndpointPathList() {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(session)).thenReturn(root);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);

        MockHttpServletRequest metadata = get("/api/future-component/meta/order");
        pathVariables(metadata, Map.of("entityCode", "order"));
        assertEquals(root, policy.authorize(
                metadata, session, null, declaration("rootEntity")));

        MockHttpServletRequest escaped = get("/another/path/customer");
        pathVariables(escaped, Map.of("entityCode", "customer"));
        assertThrows(EmbedException.class, () -> policy.authorize(
                escaped, session, null, declaration("rootEntity")));
    }

    @Test
    void newAnnotatedReferenceEndpointNeedsNoPolicyPathChange() {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(session)).thenReturn(root);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);

        assertEquals(root, policy.authorize(
                get("/api/components-added-next-year/options"),
                session, null, declaration("referenceRead")));
    }

    @Test
    void scopeBindingAndHttpMethodMustFormAValidDeclarativeContract() {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        EmbedDelegatedRuntimePolicy policy = policy(null, null);

        assertThrows(EmbedException.class, () -> policy.authorize(
                new MockHttpServletRequest(
                        "POST", "/api/future/reference-mutation"),
                session, null, declaration("referenceRead")));
        assertThrows(EmbedException.class, () -> policy.authorize(
                get("/api/future/misdeclared-detail"),
                session, null, declaration("referenceWithDetailBinding")));
        verifyNoInteractions(targetResolver);
    }

    @Test
    void missingDeclarationIsAlwaysDeniedBeforeTargetResolution() {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        EmbedDelegatedRuntimePolicy policy = policy(null, null);

        assertThrows(EmbedException.class, () -> policy.authorize(
                get("/api/private/unannotated"), session, null, null));
        verifyNoInteractions(targetResolver);
    }

    @Test
    void detailRequiresStableFormAndRecordBinding() {
        AuthenticatedEmbedSession withoutView = session(Set.of("ACTION_EXECUTE"));
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        when(targetResolver.resolveRoot(withoutView)).thenReturn(root);
        when(targetResolver.authorizePinnedForm(
                eq(withoutView), any(EmbedNativeFormTarget.class),
                eq("VIEW"), eq("record-1")))
                .thenReturn(root);
        MockHttpServletRequest exact = detail("record-1");
        assertEquals(root, policy.authorize(
                exact, withoutView, null, declaration("recordDetail")));

        MockHttpServletRequest tampered = detail("record-1");
        tampered.setParameter("formId", "other-form");
        assertThrows(EmbedException.class, () -> policy.authorize(
                tampered, withoutView, null, declaration("recordDetail")));
    }

    @Test
    void fileReadAndWriteUseDeclarativeBindingsWithoutEmbedCapabilityCeiling() {
        AuthenticatedEmbedSession viewSession = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(viewSession)).thenReturn(root);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        MockHttpServletRequest preview = get("/api/file/preview");
        preview.setParameter("fileId", "sample-file-id");
        assertEquals(root, policy.authorize(
                preview, viewSession, null, declaration("fileRead")));

        MockHttpServletRequest upload = new MockHttpServletRequest(
                "POST", "/api/file/new-uploader");
        upload.setContentType("multipart/form-data; boundary=native");
        upload.addHeader("Idempotency-Key", "upload-1");
        assertEquals(root, policy.authorize(
                upload, viewSession, null, declaration("fileWrite")));
    }

    @Test
    void entityFileWriteMustMatchFixedRootEntity() {
        AuthenticatedEmbedSession viewSession = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(viewSession)).thenReturn(root);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        MockHttpServletRequest upload = new MockHttpServletRequest(
                "POST", "/api/file/entity/order/upload");
        pathVariables(upload, Map.of("entityCode", "order"));
        upload.setContentType("multipart/form-data; boundary=native");
        upload.addHeader("Idempotency-Key", "upload-entity-1");

        assertEquals(root, policy.authorize(
                upload, viewSession, null, declaration("fileWrite")));

        MockHttpServletRequest tampered = new MockHttpServletRequest(
                "POST", "/api/file/entity/customer/upload");
        pathVariables(tampered, Map.of("entityCode", "customer"));
        tampered.setContentType("multipart/form-data; boundary=native");
        tampered.addHeader("Idempotency-Key", "upload-entity-2");
        assertThrows(EmbedException.class, () -> policy.authorize(
                tampered, viewSession, null, declaration("fileWrite")));
    }

    @Test
    void processReadMustMapBackToAuthorizedFixedRecord() {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(session)).thenReturn(root);
        when(targetResolver.authorize(session, "VIEW", "record-1"))
                .thenReturn(root);
        EmbedProcessRecordPort process = mock(
                EmbedProcessRecordPort.class);
        when(process.findRecordTarget("process-1")).thenReturn(Optional.of(
                new com.workflow.port.embed.EmbedProcessRecordPort.RecordTarget(
                        "order", "record-1")));
        EmbedDelegatedRuntimePolicy policy = policy(process, null);
        MockHttpServletRequest request = get(
                "/api/process-instance/process-1/new-read-model");
        pathVariables(request, Map.of("processInstanceId", "process-1"));

        assertEquals(root, policy.authorize(
                request, session, null, declaration("processRead")));
        verify(targetResolver).authorize(session, "VIEW", "record-1");

        when(process.findRecordTarget("process-2")).thenReturn(Optional.of(
                new com.workflow.port.embed.EmbedProcessRecordPort.RecordTarget(
                        "customer", "record-9")));
        MockHttpServletRequest escaped = get("/api/future/process/process-2");
        pathVariables(escaped, Map.of("processInstanceId", "process-2"));
        assertThrows(EmbedException.class, () -> policy.authorize(
                escaped, session, null, declaration("processRead")));
    }

    @Test
    void businessTraversalAllowsOnlyServerResolvedChildEntityAndRecord()
            throws Exception {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(session)).thenReturn(root);
        var source = new EmbedNativeFormTarget("order", "form-1", "form-release-1", 3,
                null, null, null, "VIEW", "record-1", null, Map.of(), Map.of(), Map.of(), "default");
        when(targetResolver.authorize(session, "VIEW", "record-1"))
                .thenReturn(source);
        EmbedRelatedTargetPort traversal = mock(
                EmbedRelatedTargetPort.class);
        when(traversal.resolve(any())).thenAnswer(invocation -> {
            var record = com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext.compositionRoot().orElseThrow();
            assertEquals("default", record.listKey());
            assertTrue(record.matchesViewRecord("order", "record-1"));
            assertFalse(record.matchesViewRecord("order", "child-record"));
            return new com.workflow.port.embed.EmbedRelatedTargetPort.TraversalTarget(
                        "FORM", "form-1", "form-release-1", 3,
                        "record-1", "FORM", "child-form",
                        "child-release", 7, "child-record",
                        "customer");
        });
        EmbedDelegatedRuntimePolicy policy = policy(null, traversal);
        MockHttpServletRequest metadata = get("/any/new/metadata/route");
        pathVariables(metadata, Map.of("entityCode", "customer"));
        metadata.setParameter(
                "compositionContext", "{\"ownerType\":\"FORM\",\"ownerId\":\"form-1\",\"recordId\":\"record-1\",\"compositionKey\":\"child\"}");

        EmbedNativeFormTarget child = policy.authorize(
                metadata, session, null, declaration("rootEntity"));
        assertEquals("customer", child.entityCode());
        assertEquals("child-form", child.formId());
        assertEquals("child-record", child.recordId());

        MockHttpServletRequest detail = new MockHttpServletRequest(
                "POST", "/future/detail/child-record");
        pathVariables(detail, Map.of(
                "entityCode", "customer", "recordId", "child-record"));
        detail.setParameter("formId", "child-form");
        detail.setParameter(
                "compositionContext", "{\"ownerType\":\"FORM\",\"ownerId\":\"form-1\",\"recordId\":\"record-1\",\"compositionKey\":\"child\"}");
        assertEquals("child-record", policy.authorize(
                detail, session, objectMapper.readTree("{}"),
                declaration("recordDetail")).recordId());
    }

    @Test
    void listButtonFormCanBeTheVerifiedRootOfAChildRequest() {
        var session = listSession();
        when(targetResolver.resolveRoot(session)).thenReturn(listRoot());
        var traversal = mock(EmbedRelatedTargetPort.class);
        var policy = policy(null, traversal);
        var buttonForm = new EmbedNativeFormTarget(
                "order", "button-form", "form-release-1", 3, "default", "list-release-1", 2,
                "VIEW", "record-1", null, Map.of(), Map.of(), Map.of(), "default");
        when(targetResolver.authorizePinnedForm(eq(session), any(), eq("VIEW"), eq("record-1"))).thenReturn(buttonForm);
        when(traversal.resolve(any())).thenAnswer(invocation -> {
            var source = com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext.compositionRoot().orElseThrow();
            assertEquals("button-form", source.formId());
            assertEquals("default", source.listKey());
            assertTrue(source.matchesViewRecord("order", "record-1"));
            return new EmbedRelatedTargetPort.TraversalTarget("FORM", "button-form", null, null, "record-1",
                    "FORM", "child-form", "child-release", 7, "child-record", "customer");
        });
        var request = get("/api/entity-forms/child-form/runtime");
        pathVariables(request, Map.of("formId", "child-form"));
        request.setParameter("compositionContext", """
                {"ownerType":"FORM","ownerId":"button-form","recordId":"record-1","compositionKey":"child",
                 "runtimeContext":{"listKey":"default","buttonId":"view-button"}}
                """);

        assertEquals("child-record", policy.authorize(request, session, null, declaration("formRelease")).recordId());
        verify(listRuntimePort).authorizeForm(any(), eq("order"), eq("default"), eq("button-form"),
                eq(Map.of("listKey", "default", "buttonId", "view-button")));
    }

    @Test
    void everyUiEventUsesAuthorizedBusinessCoordinates()
            throws Exception {
        JsonNode body = objectMapper.readTree("""
                {
                  "configType":"FORM",
                  "configId":"form-1",
                  "entityCode":"order",
                  "recordId":"record-1"
                }
                """);
        MockHttpServletRequest event = new MockHttpServletRequest(
                "POST", "/api/ui-runtime/events/FUTURE_WIDGET_EVENT/execute");
        pathVariables(event, Map.of("eventCode", "FUTURE_WIDGET_EVENT"));
        EmbedDelegatedRuntimePolicy policy = policy(null, null);

        AuthenticatedEmbedSession withoutAction = session(
                Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(withoutAction)).thenReturn(root);
        when(targetResolver.authorizePinnedForm(
                eq(withoutAction), any(EmbedNativeFormTarget.class),
                eq("VIEW"), eq("record-1")))
                .thenReturn(root);
        assertEquals(root, policy.authorize(
                event, withoutAction, body, declaration("formEvent")));
    }

    @Test
    void nonRootRuntimeReleaseUsesPublishedTargetWithinSession() {
        AuthenticatedEmbedSession session = listSession();
        EmbedNativeFormTarget listRoot = listRoot();
        when(targetResolver.resolveRoot(session)).thenReturn(listRoot);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        MockHttpServletRequest request = get(
                "/api/entity-forms/child-form/runtime-release");
        pathVariables(request, Map.of("formId", "child-form"));

        EmbedNativeFormTarget target = policy.authorize(
                request, session, null, declaration("formRelease"));

        assertEquals("customer", target.entityCode());
        assertEquals("child-form", target.formId());
        assertEquals("child-release", target.formReleaseId());
        verify(formRuntimePort).authorizeTarget(eq("child-form"),eq("child-form"),any());
    }

    @Test
    void nonRootActionNormalizesEditToViewWithoutEmbedCapabilityCeiling()
            throws Exception {
        AuthenticatedEmbedSession session = listSession();
        EmbedNativeFormTarget listRoot = listRoot();
        EmbedNativeFormTarget child = childTarget();
        when(targetResolver.resolveRoot(session)).thenReturn(listRoot);
        when(targetResolver.authorizePinnedForm(
                eq(session), any(EmbedNativeFormTarget.class),
                eq("edit"), eq("child-record")))
                .thenReturn(child);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        JsonNode body = objectMapper.readTree("""
                {
                  "formId":"child-form",
                  "entityCode":"customer",
                  "mode":"edit",
                  "recordId":"child-record"
                }
                """);

        assertEquals(child, policy.authorize(
                post("/api/ui-runtime/form-actions/resolve"),
                session, body, declaration("formAction")));
    }

    @Test
    void nonRootApprovalActionKeepsApproveModeAndUsesAuthorizedTarget()
            throws Exception {
        AuthenticatedEmbedSession session = listSession();
        EmbedNativeFormTarget listRoot = listRoot();
        EmbedNativeFormTarget approvalTarget = new EmbedNativeFormTarget(
                "customer", "child-form", "child-release", 7,
                null, null, null,
                "APPROVE", "child-record", "process-1",
                Map.of(), Map.of(), Map.of());
        when(targetResolver.resolveRoot(session)).thenReturn(listRoot);
        when(targetResolver.authorizePinnedForm(
                eq(session), any(EmbedNativeFormTarget.class),
                eq("approve"), eq("child-record")))
                .thenReturn(approvalTarget);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        JsonNode body = objectMapper.readTree("""
                {
                  "formId":"child-form",
                  "entityCode":"customer",
                  "mode":"approve",
                  "recordId":"child-record",
                  "taskId":"task-1"
                }
                """);

        assertEquals(approvalTarget, policy.authorize(
                post("/api/ui-runtime/form-actions/resolve"),
                session, body, declaration("formAction")));
    }

    @Test
    void directApprovalUsesTheTaskFormAndRejectsAnotherRecordOrTask() throws Exception {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(session)).thenReturn(root);
        when(targetResolver.isDirectApproval(session)).thenReturn(true);
        when(targetResolver.authorize(session, "VIEW", "record-1")).thenReturn(root);
        when(targetResolver.resolveDirectForm(session, root)).thenReturn(new EmbedNativeFormTargetResolver.DirectForm(
                "APPROVE", Map.of(), List.of(new com.workflow.port.process.ProcessTaskPermissionPort.ApprovalTask("task-1", "审核"))));
        when(formRuntimePort.authorizeTaskTarget("order", "node-form", "record-1", "process-1", "task-1"))
                .thenReturn(new EmbedPublishedFormPort.VerifiedTarget("order", "node-form", "node-release", 4));
        var expected = new EmbedNativeFormTarget("order", "node-form", "node-release", 4, null, null, null,
                "APPROVE", "record-1", "process-1", Map.of(), Map.of(), Map.of());
        when(targetResolver.authorizePinnedForm(eq(session), any(EmbedNativeFormTarget.class), eq("approve"), eq("record-1")))
                .thenAnswer(invocation -> {
                    EmbedNativeFormTarget configured = invocation.getArgument(1);
                    assertEquals("node-form", configured.formId());
                    assertEquals("node-release", configured.formReleaseId());
                    return expected;
                });
        var policy = policy(null, null);
        var request = post("/api/ui-runtime/form-actions/resolve");
        String body = """
                {"formId":"node-form","entityCode":"order","mode":"approve","recordId":"record-1",
                 "taskId":"task-1","runtimeContext":{"taskId":"task-1"}}
                """;
        assertEquals(expected, policy.authorize(request, session, objectMapper.readTree(body), declaration("formAction")));
        assertThrows(EmbedException.class, () -> policy.authorize(request, session,
                objectMapper.readTree(body.replace("record-1", "record-2")), declaration("formAction")));
        assertThrows(EmbedException.class, () -> policy.authorize(request, session,
                objectMapper.readTree(body.replace("task-1", "task-2")), declaration("formAction")));
    }

    @Test
    void nonRootEventUsesSameBusinessTargetChain()
            throws Exception {
        AuthenticatedEmbedSession session = listSession();
        EmbedNativeFormTarget child = childTarget();
        when(targetResolver.resolveRoot(session)).thenReturn(listRoot());
        when(targetResolver.authorizePinnedForm(
                eq(session), any(EmbedNativeFormTarget.class),
                eq("VIEW"), eq("child-record")))
                .thenReturn(child);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        MockHttpServletRequest request = post(
                "/api/ui-runtime/events/FUTURE_EVENT/execute");
        pathVariables(request, Map.of("eventCode", "FUTURE_EVENT"));
        JsonNode body = objectMapper.readTree("""
                {
                  "configType":"FORM",
                  "configId":"child-form",
                  "entityCode":"customer",
                  "recordId":"child-record"
                }
                """);

        assertEquals(child, policy.authorize(
                request, session, body, declaration("formEvent")));
    }

    @Test
    void nonRootDetailRunsPinnedViewAuthorizationAndDataScope()
            throws Exception {
        AuthenticatedEmbedSession session = listSession();
        EmbedNativeFormTarget child = childTarget();
        when(targetResolver.resolveRoot(session)).thenReturn(listRoot());
        when(targetResolver.authorizePinnedForm(
                eq(session), any(EmbedNativeFormTarget.class),
                eq("VIEW"), eq("child-record")))
                .thenReturn(child);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        MockHttpServletRequest request = post(
                "/api/entity-data/entity/customer/detail/child-record/load");
        pathVariables(request, Map.of(
                "entityCode", "customer", "recordId", "child-record"));
        request.setParameter("formId", "child-form");

        assertEquals(child, policy.authorize(
                request, session, objectMapper.readTree("{}"),
                declaration("recordDetail")));
        verify(targetResolver).authorizePinnedForm(
                eq(session), any(EmbedNativeFormTarget.class),
                eq("VIEW"), eq("child-record"));
    }

    @Test
    void nonRootFormOwnerUsesDeclaredTargetInsteadOfRootFallback()
            throws Exception {
        AuthenticatedEmbedSession session = listSession();
        EmbedNativeFormTarget child = childTarget();
        when(targetResolver.resolveRoot(session)).thenReturn(listRoot());
        when(targetResolver.authorizePinnedForm(
                eq(session), any(EmbedNativeFormTarget.class),
                eq("VIEW"), eq("child-record")))
                .thenReturn(child);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        JsonNode body = objectMapper.readTree("""
                {
                  "ownerType":"FORM",
                  "ownerId":"child-form",
                  "entityCode":"customer",
                  "recordId":"child-record"
                }
                """);

        assertEquals(child, policy.authorize(
                post("/api/ui-runtime/view-compositions/resolve"),
                session, body, declaration("formOwner")));
    }

    @Test
    void nonRootUniquePrecheckUsesDeclaredTarget()
            throws Exception {
        AuthenticatedEmbedSession session = listSession();
        EmbedNativeFormTarget child = childTarget();
        when(targetResolver.resolveRoot(session)).thenReturn(listRoot());
        when(targetResolver.authorizePinnedForm(
                eq(session), any(EmbedNativeFormTarget.class),
                eq("VIEW"), eq("child-record")))
                .thenReturn(child);
        EmbedDelegatedRuntimePolicy policy = policy(null, null);
        MockHttpServletRequest request = post(
                "/api/entity-forms/child-form/unique-precheck");
        pathVariables(request, Map.of("formId", "child-form"));
        JsonNode body = objectMapper.readTree("""
                {
                  "recordId":"child-record"
                }
                """);

        assertEquals(child, policy.authorize(
                request, session, body, declaration("formUnique")));
    }

    @Test
    void compositionFromAnotherRootIsRejectedBeforeResolvingChild() throws Exception {
        AuthenticatedEmbedSession session=session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(session)).thenReturn(root);
        EmbedRelatedTargetPort traversal=mock(EmbedRelatedTargetPort.class);
        var policy=policy(null,traversal);
        var request=get("/metadata/customer"); pathVariables(request,Map.of("entityCode","customer"));
        request.setParameter("compositionContext","{\"ownerType\":\"FORM\",\"ownerId\":\"other-root\",\"recordId\":\"record-1\",\"compositionKey\":\"child\"}");
        assertThrows(EmbedException.class,()->policy.authorize(request,session,null,declaration("rootEntity")));
        verifyNoInteractions(traversal);
    }

    @Test
    void formChildCannotReplaceFixedSessionParentRecord() throws Exception {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(session)).thenReturn(root);
        var policy = policy(null, null);
        when(targetResolver.authorize(session, "VIEW", "other-record"))
                .thenThrow(new IllegalArgumentException("记录不属于当前会话"));
        var request = get("/form/child-form/runtime-release");
        pathVariables(request, Map.of("formId", "child-form"));
        request.setParameter("runtimeContext", objectMapper.writeValueAsString(Map.of(
                "rootFormId", "form-1", "rootRecordId", "other-record",
                "componentPath", java.util.List.of("customer-form"))));

        assertThrows(IllegalArgumentException.class, () -> policy.authorize(request, session, null, declaration("formRelease")));
        verify(formRuntimePort, org.mockito.Mockito.never()).authorizeTarget(any(), any(), any());
    }

    @Test
    void formChildListMetadataUsesPublishedPathAndTrustedRootRecord() throws Exception {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(session)).thenReturn(root);
        var policy = policy(null, null);
        Map<String, Object> context = Map.of("rootFormId", "form-1", "rootRecordId", "record-1",
                "componentPath", java.util.List.of("customer-list"), "listKey", "customers");
        when(listRuntimePort.authorizeFormList("form-1", "customer", "customers", context))
                .thenReturn(new EmbedPublishedListPort.ReferencedList("customer", "customers", "child-list-release", 2));
        var request = get("/metadata/customer");
        pathVariables(request, Map.of("entityCode", "customer"));
        request.setParameter("runtimeContext", objectMapper.writeValueAsString(context));

        var target = policy.authorize(request, session, null, declaration("rootEntity"));
        assertEquals("customer", target.entityCode());
        assertEquals("child-list-release", target.listReleaseId());
        verify(targetResolver).authorize(session, "VIEW", "record-1");
        assertEquals("customers", com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext
                .authorizedListTarget().orElseThrow().listKey());
    }

    @Test
    void formChildListCannotChangeEmbedSourceRecord() throws Exception {
        AuthenticatedEmbedSession session = session(Set.of("RECORD_VIEW"));
        when(targetResolver.resolveRoot(session)).thenReturn(root);
        var policy = policy(null, null);
        when(targetResolver.authorize(session, "VIEW", "other-record"))
                .thenThrow(new IllegalArgumentException("记录不属于当前会话"));
        var request = get("/metadata/customer");
        pathVariables(request, Map.of("entityCode", "customer"));
        request.setParameter("runtimeContext", objectMapper.writeValueAsString(Map.of(
                "rootFormId", "form-1", "rootRecordId", "other-record",
                "componentPath", java.util.List.of("customer-list"), "listKey", "customers")));

        assertThrows(IllegalArgumentException.class, () -> policy.authorize(request, session, null, declaration("rootEntity")));
        verify(listRuntimePort, org.mockito.Mockito.never()).authorizeFormList(any(), any(), any(), any());
    }

    @Test
    void listSessionResolvesProcessFormChildListThroughThePublishedComponent() throws Exception {
        var session = listSession();
        when(targetResolver.resolveRoot(session)).thenReturn(listRoot());
        var process = mock(EmbedProcessRecordPort.class);
        when(process.findRecordTarget("process-1")).thenReturn(Optional.of(
                new EmbedProcessRecordPort.RecordTarget("order", "record-1")));
        when(targetResolver.authorize(session, "VIEW", "record-1")).thenReturn(root);
        var policy = policy(process, null);
        var formContext = Map.<String, Object>of("rootFormId", "process-form", "rootRecordId", "record-1",
                "processInstanceId", "process-1", "nodeId", "review", "componentPath", List.of("items"));
        when(listRuntimePort.authorizeFormList("process-form", "item", "detail", formContext))
                .thenReturn(new EmbedPublishedListPort.ReferencedList("item", "detail", "items-release", 4));
        var schema = get("/api/entity-lists/item/detail/schema");
        pathVariables(schema, Map.of("entityCode", "item", "listKey", "detail"));
        schema.setParameter("runtimeContext", objectMapper.writeValueAsString(formContext));
        var query = post("/api/entity-lists/item/detail/query");
        pathVariables(query, Map.of("entityCode", "item", "listKey", "detail"));

        assertEquals("items-release", policy.authorize(schema, session, null, declaration("listQuery")).listReleaseId());
        assertEquals("items-release", policy.authorize(query, session,
                objectMapper.valueToTree(Map.of("runtimeContext", formContext)), declaration("listQuery")).listReleaseId());
        verify(listRuntimePort, org.mockito.Mockito.never()).authorizeTarget(any(), anyString(), anyString());

        var mismatched = new java.util.LinkedHashMap<>(formContext);
        mismatched.put("rootRecordId", "other-record");
        assertThrows(EmbedException.class, () -> policy.authorize(query, session,
                objectMapper.valueToTree(Map.of("runtimeContext", mismatched)), declaration("listQuery")));
        verify(listRuntimePort, org.mockito.Mockito.never())
                .authorizeFormList("process-form", "item", "detail", mismatched);
    }

    @SuppressWarnings("unchecked")
    private EmbedDelegatedRuntimePolicy policy(
            EmbedProcessRecordPort process,
            EmbedRelatedTargetPort traversal) {
        ObjectProvider<EmbedProcessRecordPort> processProvider =
                mock(ObjectProvider.class);
        ObjectProvider<EmbedRelatedTargetPort> traversalProvider =
                mock(ObjectProvider.class);
        ObjectProvider<EmbedPublishedListPort> listProvider =
                mock(ObjectProvider.class);
        ObjectProvider<EmbedPublishedFormPort> formProvider =
                mock(ObjectProvider.class);
        when(processProvider.getIfAvailable()).thenReturn(process);
        when(traversalProvider.getIfAvailable()).thenReturn(traversal);
        when(listProvider.getIfAvailable()).thenReturn(listRuntimePort);
        when(formProvider.getIfAvailable()).thenReturn(formRuntimePort);
        when(formRuntimePort.authorizeTarget(anyString(),anyString(),any())).thenAnswer(invocation -> {
            String formId=invocation.getArgument(1);
            boolean child="child-form".equals(formId);
            return new EmbedPublishedFormPort.VerifiedTarget(child?"customer":"order",formId,child?"child-release":"form-release-1",child?7:3);
        });
        when(listRuntimePort.authorizeTarget(any(),anyString(),anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        when(listRuntimePort.authorizeForm(any(),anyString(),anyString(),anyString(),any())).thenAnswer(invocation -> invocation.getArgument(3));
        return new EmbedDelegatedRuntimePolicy(
                targetResolver, processProvider, traversalProvider,
                listProvider, formProvider);
    }

    private MockHttpServletRequest detail(String recordId) {
        MockHttpServletRequest request = new MockHttpServletRequest(
                "POST", "/api/entity-data/entity/order/detail/"
                + recordId + "/load");
        pathVariables(request, Map.of(
                "entityCode", "order", "recordId", recordId));
        request.setParameter("formId", "form-1");
        request.setParameter("listKey", "default");
        return request;
    }

    private static MockHttpServletRequest get(String path) {
        return new MockHttpServletRequest("GET", path);
    }

    private static MockHttpServletRequest post(String path) {
        return new MockHttpServletRequest("POST", path);
    }

    private static void pathVariables(
            MockHttpServletRequest request,
            Map<String, String> variables) {
        request.setAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE,
                variables);
    }

    private static EmbedDelegatedRuntimeApi declaration(String method) {
        try {
            return Declarations.class.getDeclaredMethod(method)
                    .getAnnotation(EmbedDelegatedRuntimeApi.class);
        } catch (NoSuchMethodException error) {
            throw new AssertionError(error);
        }
    }

    private static AuthenticatedEmbedSession session(Set<String> capabilities) {
        return new AuthenticatedEmbedSession(
                "session-1", "app-1", "grant-1", "view-1", "release-1",
                "user-1", "alice", "https://portal.example",
                "channel-1234567890", "VIEW", "record-1",
                Map.of(), capabilities,
                Instant.parse("2026-08-31T00:00:00Z"),
                Instant.parse("2026-08-31T01:00:00Z"));
    }

    private static AuthenticatedEmbedSession listSession() {
        return new AuthenticatedEmbedSession(
                "session-1", "app-1", "grant-1", "view-1", "release-1",
                "user-1", "alice", "https://portal.example",
                "channel-1234567890", "LIST", null,
                Map.of(), Set.of("LIST_QUERY"),
                Instant.parse("2026-08-31T00:00:00Z"),
                Instant.parse("2026-08-31T01:00:00Z"));
    }

    private static EmbedNativeFormTarget listRoot() {
        return new EmbedNativeFormTarget(
                "order", "form-1", "form-release-1", 3,
                "default", "list-release-1", 2,
                "LIST", null, null,
                Map.of(), Map.of(), Map.of());
    }

    private static EmbedNativeFormTarget childTarget() {
        return new EmbedNativeFormTarget(
                "customer", "child-form", "child-release", 7,
                null, null, null,
                "VIEW", "child-record", null,
                Map.of(), Map.of(), Map.of());
    }

    private static final class Declarations {

        @EmbedDelegatedRuntimeApi(value = EmbedDelegatedRuntimeApi.Scope.RUNTIME_CONTEXT,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding.RUNTIME_CONTEXT,
                requiredCapability = EmbedDelegatedRuntimeApi.Capability.LIST_QUERY)
        void listQuery() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.ROOT_ENTITY_METADATA,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding
                        .ROOT_ENTITY_PATH)
        void rootEntity() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.FORM_RELEASE,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding
                        .FORM_RELEASE_PATH_QUERY)
        void formRelease() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.FORM_CONTEXT,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding
                        .FORM_ACTION_BODY)
        void formAction() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.REFERENCE_READ,
                requiredCapability = EmbedDelegatedRuntimeApi.Capability
                        .RECORD_VIEW,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding.NONE)
        void referenceRead() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.REFERENCE_READ,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding
                        .RECORD_DETAIL_PATH_QUERY)
        void referenceWithDetailBinding() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.RECORD_DETAIL,
                requiredCapability = EmbedDelegatedRuntimeApi.Capability
                        .RECORD_VIEW,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding
                        .RECORD_DETAIL_PATH_QUERY)
        void recordDetail() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.FILE_RUNTIME,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding.FILE_READ)
        void fileRead() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.FILE_RUNTIME,
                requiredCapability = EmbedDelegatedRuntimeApi.Capability
                        .RECORD_CREATE,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding.FILE_WRITE)
        void fileWrite() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.PROCESS_RECORD_RUNTIME,
                requiredCapability = EmbedDelegatedRuntimeApi.Capability
                        .RECORD_VIEW,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding
                        .PROCESS_INSTANCE_PATH)
        void processRead() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.FORM_CONTEXT,
                requiredCapability = EmbedDelegatedRuntimeApi.Capability
                        .ACTION_EXECUTE,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding
                        .FORM_EVENT_BODY)
        void formEvent() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.FORM_CONTEXT,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding
                        .FORM_UNIQUE_PRECHECK)
        void formUnique() {
        }

        @EmbedDelegatedRuntimeApi(
                value = EmbedDelegatedRuntimeApi.Scope.FORM_OWNER_RUNTIME,
                targetBinding = EmbedDelegatedRuntimeApi.TargetBinding
                        .FORM_OWNER_BODY)
        void formOwner() {
        }
    }
}
