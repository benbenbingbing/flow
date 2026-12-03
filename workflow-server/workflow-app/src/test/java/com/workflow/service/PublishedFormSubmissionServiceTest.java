package com.workflow.service;

import com.workflow.entity.form.application.context.FormSubmissionExecutionContext;
import com.workflow.entity.form.application.error.FormSubmissionPreviewDeferredException;
import com.workflow.entity.form.application.PublishedFormSubmissionService;
import com.workflow.entity.form.application.validation.PublishedFormRequiredValidator;
import com.workflow.entity.form.application.model.ResolvedEntityFormRelease;
import com.workflow.entity.form.uniqueness.application.FormUniqueMutationContext;
import com.workflow.entity.form.uniqueness.application.TrustedSubFormUniqueReference;
import com.workflow.entity.ui.application.UiConfigReleaseService;
import com.workflow.entity.ui.application.validation.UiExtensionDefinitionValidator;
import com.workflow.entity.ui.application.UiInterfaceExtensionService;
import com.workflow.port.entity.model.ui.UiRuntimePurpose;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.serialization.JsonDocumentCodec;
import com.workflow.entity.data.infrastructure.persistence.mapper.EntityRelationMapper;
import com.workflow.entity.data.infrastructure.persistence.record.EntityRelation;
import com.workflow.entity.ui.api.request.UiExtensionExecuteRequest;
import com.workflow.entity.definition.infrastructure.persistence.record.EntityDefinition;
import com.workflow.entity.form.infrastructure.persistence.record.EntityForm;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormField;
import com.workflow.entity.form.infrastructure.persistence.record.EntityFormNode;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.form.infrastructure.persistence.mapper.EntityFormMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 已发布表单提交服务测试。
 *
 * <p>被测对象：{@link PublishedFormSubmissionService}，覆盖节点级 beforeSubmit 执行与响应合并、
 * 发布节点缺失时执行字段级绑定、同一业务提交复用绑定幂等键、数据源失败保持 fail-closed、
 * 钉版发布精确执行、表单级 beforeSubmit 绑定等场景。
 */
class PublishedFormSubmissionServiceTest {

    @Test
    void sideEffectFreePreviewUsesAuthoritativeMappingWithoutWriting() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        PublishedFormSubmissionService service = service(
                releaseService, dataSourceService);
        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        EntityFormField field = new EntityFormField();
        field.setFieldCode("routeBucket");
        field.setDataSourceBindings(Map.of(
                "BEFORE_SUBMIT",
                Map.of(
                        "extensionId", "source-1",
                        "sideEffectFree", true,
                        "outputMapping", Map.of(
                                "routeBucket", "data.bucket"))));
        form.setFields(List.of(field));
        form.setNodes(List.of());
        when(releaseService.resolveRuntimeFormRelease(
                "form-1", null, null))
                .thenReturn(resolution(form, "release-1", 1));
        when(dataSourceService.execute(
                eq("source-1"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(Map.of("bucket", "HIGH"));

        FormSubmissionExecutionContext context =
                executionContext("task:task-1");
        Map<String, Object> result =
                service.previewSideEffectFreeForm(
                        "form-1",
                        null,
                        null,
                        "expense",
                        "record-1",
                        "approve",
                        Map.of("amount", 2000),
                        context,
                        null);
        service.previewSideEffectFreeForm(
                "form-1",
                null,
                null,
                "expense",
                "record-1",
                "approve",
                Map.of("amount", 100),
                context,
                null);
        service.applyForm(
                "form-1",
                "expense",
                "record-1",
                "approve",
                Map.of("amount", 2000),
                context);

        assertEquals(
                Map.of("amount", 2000, "routeBucket", "HIGH"),
                result);
        ArgumentCaptor<UiExtensionExecuteRequest> requests =
                ArgumentCaptor.forClass(
                        UiExtensionExecuteRequest.class);
        verify(dataSourceService, times(3)).execute(
                eq("source-1"), requests.capture());
        assertNotEquals(
                idempotencyKey(requests.getAllValues().get(0)),
                idempotencyKey(requests.getAllValues().get(1)),
                "同一 trace 下预览输入变化必须生成新的绑定幂等键");
        assertEquals(
                idempotencyKey(requests.getAllValues().get(0)),
                idempotencyKey(requests.getAllValues().get(2)),
                "同一输入的预览与正式提交必须复用绑定幂等键");
    }

    @Test
    void ordinaryBeforeSubmitDefersPreviewBeforeExecutingDataSource() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        PublishedFormSubmissionService service = service(
                releaseService, dataSourceService);
        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        EntityFormField field = new EntityFormField();
        field.setFieldCode("routeBucket");
        field.setDataSourceBindings(Map.of(
                "BEFORE_SUBMIT",
                Map.of(
                        "extensionId", "source-1")));
        form.setFields(List.of(field));
        form.setNodes(List.of());
        when(releaseService.resolveRuntimeFormRelease(
                "form-1", null, null))
                .thenReturn(resolution(form, "release-1", 1));

        FormSubmissionPreviewDeferredException exception = assertThrows(
                FormSubmissionPreviewDeferredException.class,
                () -> service.previewSideEffectFreeForm(
                        "form-1",
                        null,
                        null,
                        "expense",
                        "record-1",
                        "approve",
                        Map.of("amount", 2000),
                        executionContext("task:task-1"),
                        null));

        assertTrue(exception.getMessage().contains("未声明无副作用"));
        verifyNoInteractions(dataSourceService);
    }

    @Test
    void validatesRequiredRulesAfterBeforeSubmitBindings() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        PublishedFormRequiredValidator requiredValidator =
                mock(PublishedFormRequiredValidator.class);
        PublishedFormSubmissionService service = service(
                mock(EntityDefinitionMapper.class),
                mock(EntityRelationMapper.class),
                releaseService,
                dataSourceService,
                requiredValidator);

        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        EntityFormField field = new EntityFormField();
        field.setFieldCode("status");
        field.setDataSourceBindings(Map.of(
                "BEFORE_SUBMIT",
                Map.of(
                        "extensionId", "source-1")));
        form.setFields(List.of(field));
        form.setNodes(List.of());
        when(releaseService.resolveRuntimeFormRelease(
                "form-1", null, null))
                .thenReturn(resolution(form, "release-1", 1));
        when(dataSourceService.execute(
                eq("source-1"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(Map.of("status", "REVIEW"));

        service.applyForm(
                "form-1",
                "expense",
                "record-1",
                "edit",
                Map.of("status", "DRAFT"));

        InOrder order = inOrder(dataSourceService, requiredValidator);
        order.verify(dataSourceService).execute(
                eq("source-1"),
                org.mockito.ArgumentMatchers.any());
        order.verify(requiredValidator).validate(
                eq(form),
                eq("expense"),
                eq("record-1"),
                eq("edit"),
                org.mockito.ArgumentMatchers.argThat(data ->
                        "REVIEW".equals(data.get("status"))));
    }

    /** 测试节点 beforeSubmit 恰好执行一次并合并响应：验证操作、目标、输入映射、输出映射与幂等键符合预期 */
    @Test
    void executesNodeBeforeSubmitOnceAndMergesResponse() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        PublishedFormSubmissionService service =
                service(releaseService, dataSourceService);

        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        EntityFormField derivedField = new EntityFormField();
        derivedField.setDataSourceBindings(Map.of(
                "BEFORE_SUBMIT",
                Map.of(
                        "extensionId", "source-1")));
        EntityFormNode node = new EntityFormNode();
        node.setId("node-1");
        node.setNodeKey("amount-node");
        node.setDataSourceBindingsDocument(
                """
                {"BEFORE_SUBMIT":{
                  "extensionId":"source-1",
                  "inputMapping":{
                    "payload.amount":"data.amount",
                    "payload.mode":"context.mode"
                  },
                  "outputMapping":{
                    "normalized":"data.result.valid"
                  }
                }}
                """);
        form.setFields(List.of(derivedField));
        form.setNodes(List.of(node));
        when(releaseService.resolveRuntimeFormRelease(
                "form-1",
                null,
                null))
                .thenReturn(resolution(
                        form,
                        "release-1",
                        1));
        when(dataSourceService.execute(
                eq("source-1"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(Map.of(
                        "result", Map.of("valid", true)));

        Map<String, Object> result = service.applyForm(
                "form-1",
                "expense",
                "record-1",
                "edit",
                Map.of("amount", 88),
                executionContext("trace-1"));

        assertEquals(
                Map.of("amount", 88, "normalized", true),
                result);
        ArgumentCaptor<UiExtensionExecuteRequest> captor =
                ArgumentCaptor.forClass(
                        UiExtensionExecuteRequest.class);
        verify(dataSourceService, times(1))
                .execute(eq("source-1"), captor.capture());
        assertEquals("BEFORE_SUBMIT", captor.getValue().getUsage());
        assertEquals(null, captor.getValue().getOperationCode());
        assertEquals("NODE", captor.getValue().getTargetType());
        assertEquals(
                "amount-node",
                captor.getValue().getTargetKey());
        assertEquals("expense", captor.getValue().getEntityCode());
        assertEquals(
                "release-1",
                captor.getValue().getReleaseId());
        assertEquals(
                1,
                captor.getValue().getReleaseVersion());
        assertFalse(captor.getValue().isServerPinnedRelease());
        assertEquals(
                Map.of(
                        "amount", 88,
                        "mode", "edit"),
                captor.getValue().getInput().get("payload"));
        assertEquals(
                "trace-1",
                captor.getValue().getInput().get(
                        "businessTraceKey"));
        assertTrue(String.valueOf(
                captor.getValue().getInput().get(
                        "idempotencyKey")).startsWith("fbs_"));
        assertEquals(
                captor.getValue().getInput().get(
                        "idempotencyKey"),
                captor.getValue().getServerIdempotencyKey());
    }

    /** 测试发布节点缺失时执行字段级绑定：验证按字段级接口操作执行并合并结果 */
    @Test
    void executesFieldBindingsWhenPublishedNodesAreAbsent() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        PublishedFormSubmissionService service =
                service(releaseService, dataSourceService);

        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        EntityFormField field = new EntityFormField();
        field.setDataSourceBindings(Map.of(
                "BEFORE_SUBMIT",
                Map.of(
                        "extensionId", "source-1")));
        form.setFields(List.of(field));
        form.setNodes(List.of());
        when(releaseService.resolveRuntimeFormRelease(
                "form-1",
                null,
                null))
                .thenReturn(resolution(
                        form,
                        "release-1",
                        1));
        when(dataSourceService.execute(
                eq("source-1"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(Map.of("approved", true));

        Map<String, Object> result = service.applyForm(
                "form-1",
                "expense",
                null,
                "create",
                Map.of("amount", 88));

        assertEquals(
                Map.of("amount", 88, "approved", true),
                result);
        verify(dataSourceService, times(1))
                .execute(
                        eq("source-1"),
                        org.mockito.ArgumentMatchers.any());
    }

    /** 当前发布表单未声明旧关系字段时，提交数据必须忽略该字段，避免空数组误删独立子列表数据 */
    @Test
    void removesRelationDataNotDeclaredByPublishedForm() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        EntityRelationMapper relationMapper =
                mock(EntityRelationMapper.class);
        PublishedFormSubmissionService service =
                service(
                        mock(EntityDefinitionMapper.class),
                        relationMapper,
                        releaseService,
                        mock(UiInterfaceExtensionService.class));

        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        EntityFormNode subList = new EntityFormNode();
        subList.setId("node-sub-list");
        subList.setNodeType("FIELD");
        subList.setBindingType("NONE");
        subList.setPropsDocument(
                """
                {"fieldCode":"subList","fieldType":"SUB_LIST"}
                """);
        form.setNodes(List.of(subList));

        EntityRelation relation = new EntityRelation();
        relation.setParentFieldCode("reqItemForm");
        relation.setRelationCode("ZDWREQ_reqItemForm");
        when(relationMapper.selectByParentEntityId("entity-1"))
                .thenReturn(List.of(relation));
        when(releaseService.resolveRuntimeFormRelease(
                "form-1",
                null,
                null))
                .thenReturn(resolution(
                        form,
                        "release-1",
                        1));

        Map<String, Object> result = service.applyForm(
                "form-1",
                "ZDWREQ",
                "record-1",
                "edit",
                new LinkedHashMap<>(Map.of(
                        "name", "4444",
                        "reqItemForm", List.of())));

        assertEquals(Map.of("name", "4444"), result);
    }

    /** 当前发布表单包含关系节点时保留空数组，维持用户显式清空子表单的既有语义 */
    @Test
    void keepsRelationDataDeclaredByPublishedForm() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        EntityRelationMapper relationMapper =
                mock(EntityRelationMapper.class);
        PublishedFormSubmissionService service =
                service(
                        mock(EntityDefinitionMapper.class),
                        relationMapper,
                        releaseService,
                        mock(UiInterfaceExtensionService.class));

        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        EntityFormNode relationNode = new EntityFormNode();
        relationNode.setId("node-relation");
        relationNode.setNodeType("REPEATER");
        relationNode.setBindingType("RELATION");
        relationNode.setBindingRef("ZDWREQ_reqItemForm");
        relationNode.setPropsDocument(
                """
                {"fieldCode":"reqItemForm","fieldType":"SUB_FORM"}
                """);
        form.setNodes(List.of(relationNode));

        EntityRelation relation = new EntityRelation();
        relation.setParentFieldCode("reqItemForm");
        relation.setRelationCode("ZDWREQ_reqItemForm");
        when(relationMapper.selectByParentEntityId("entity-1"))
                .thenReturn(List.of(relation));
        when(releaseService.resolveRuntimeFormRelease(
                "form-1",
                null,
                null))
                .thenReturn(resolution(
                        form,
                        "release-1",
                        1));

        Map<String, Object> submitted =
                new LinkedHashMap<>();
        submitted.put("name", "4444");
        submitted.put("reqItemForm", List.of());
        Map<String, Object> result = service.applyForm(
                "form-1",
                "ZDWREQ",
                "record-1",
                "edit",
                submitted);

        assertEquals(submitted, result);
    }

    /** 测试同一业务提交复用绑定幂等键：验证重试时两节点的幂等键与首次一致且节点间互不相同 */
    @Test
    void reusesBindingIdempotencyKeyForSameBusinessSubmission() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        PublishedFormSubmissionService service =
                service(releaseService, dataSourceService);

        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        EntityFormNode first = node(
                "node-1",
                "source-1");
        EntityFormNode second = node(
                "node-2",
                "source-1");
        form.setNodes(List.of(first, second));
        when(releaseService.resolveRuntimeFormRelease(
                "form-1",
                null,
                null))
                .thenReturn(resolution(
                        form,
                        "release-1",
                        1));
        when(dataSourceService.execute(
                eq("source-1"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(Map.of());

        FormSubmissionExecutionContext context =
                executionContext("trace-retry");
        service.applyForm(
                "form-1",
                "expense",
                "record-1",
                "edit",
                Map.of("amount", 88),
                context);
        service.applyForm(
                "form-1",
                "expense",
                "record-1",
                "edit",
                Map.of("amount", 88),
                context);

        ArgumentCaptor<UiExtensionExecuteRequest> captor =
                ArgumentCaptor.forClass(
                        UiExtensionExecuteRequest.class);
        verify(dataSourceService, times(4))
                .execute(eq("source-1"), captor.capture());
        String firstAttemptFirstBinding =
                idempotencyKey(captor.getAllValues().get(0));
        String firstAttemptSecondBinding =
                idempotencyKey(captor.getAllValues().get(1));
        String retryFirstBinding =
                idempotencyKey(captor.getAllValues().get(2));
        String retrySecondBinding =
                idempotencyKey(captor.getAllValues().get(3));
        assertEquals(
                firstAttemptFirstBinding,
                retryFirstBinding);
        assertEquals(
                firstAttemptSecondBinding,
                retrySecondBinding);
        assertNotEquals(
                firstAttemptFirstBinding,
                firstAttemptSecondBinding);
    }

    /** 测试数据源失败保持 fail-closed：验证执行抛异常时整体抛出且不吞掉异常 */
    @Test
    void preservesFailClosedDataSourceFailure() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        PublishedFormSubmissionService service =
                service(releaseService, dataSourceService);

        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        form.setNodes(List.of(node(
                "node-1",
                "source-1")));
        when(releaseService.resolveRuntimeFormRelease(
                "form-1",
                null,
                null))
                .thenReturn(resolution(
                        form,
                        "release-1",
                        1));
        when(dataSourceService.execute(
                eq("source-1"),
                org.mockito.ArgumentMatchers.any()))
                .thenThrow(new IllegalStateException(
                        "validation failed"));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> service.applyForm(
                        "form-1",
                        "expense",
                        "record-1",
                        "edit",
                        Map.of("amount", 88),
                        executionContext("trace-fail")));

        assertEquals(
                "validation failed",
                exception.getMessage());
    }

    /** 测试解析并执行确切的钉版发布：验证执行的 releaseId/version 与 serverPinnedRelease 标志正确 */
    @Test
    void resolvesAndExecutesTheExactPinnedRelease() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        PublishedFormSubmissionService service =
                service(releaseService, dataSourceService);

        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        EntityFormNode legacyNode = node("node-1", "source-1");
        legacyNode.setDataSourceBindingsDocument(
                "{\"BEFORE_SUBMIT\":{\"serviceId\":\"source-1\","
                        + "\"operationCode\":\"beforeSubmit\"}}");
        form.setNodes(List.of(legacyNode));
        when(releaseService.resolveRuntimeFormRelease(
                "form-1",
                "release-7",
                7))
                .thenReturn(resolution(
                        form,
                        "release-7",
                        7,
                        true));
        when(dataSourceService.executeOperation(
                eq("source-1"),
                eq("beforeSubmit"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(Map.of());

        service.applyForm(
                "form-1",
                "release-7",
                7,
                "expense",
                "record-1",
                "approve",
                Map.of("amount", 88),
                executionContext("trace-pinned"));

        ArgumentCaptor<UiExtensionExecuteRequest> captor =
                ArgumentCaptor.forClass(
                        UiExtensionExecuteRequest.class);
        verify(dataSourceService).executeOperation(
                eq("source-1"),
                eq("beforeSubmit"),
                captor.capture());
        assertEquals(
                "release-7",
                captor.getValue().getReleaseId());
        assertEquals(
                7,
                captor.getValue().getReleaseVersion());
        assertTrue(captor.getValue().isServerPinnedRelease());
        assertEquals("beforeSubmit", captor.getValue().getOperationCode());
    }

    /** 正式提交应按前一步输出判断下一步，并跳过停用或不匹配的步骤。 */
    @Test
    void executesOnlyMatchingLifecycleStepsOnSubmittedData() {
        var releases = mock(UiConfigReleaseService.class);
        var extensions = mock(UiInterfaceExtensionService.class);
        var service = service(releases, extensions);
        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        form.setDataSourceBindingsDocument("""
                {"BEFORE_SUBMIT":[
                  {"extensionId":"disabled","enabled":false},
                  {"extensionId":"other-mode","condition":{"path":"input.mode","equals":"create"}},
                  {"extensionId":"normalize","condition":{"path":"input.mode","equals":"edit"}},
                  {"extensionId":"validate","condition":{"path":"data.category","equals":"HIGH"},
                   "inputMapping":{"category":"data.category"}}
                ]}
                """);
        form.setNodes(List.of());
        form.setFields(List.of());
        when(releases.resolveRuntimeFormRelease("form-1", null, null)).thenReturn(resolution(form, "release-1", 1));
        when(extensions.execute(eq("normalize"), org.mockito.ArgumentMatchers.any())).thenReturn(Map.of("category", "HIGH"));
        when(extensions.execute(eq("validate"), org.mockito.ArgumentMatchers.any())).thenReturn(Map.of("checked", true));

        Map<String, Object> result = service.applyForm("form-1", "expense", "record-1", "edit", Map.of("amount", 88));

        assertEquals(Map.of("amount", 88, "category", "HIGH", "checked", true), result);
        var requests = ArgumentCaptor.forClass(UiExtensionExecuteRequest.class);
        verify(extensions).execute(eq("normalize"), org.mockito.ArgumentMatchers.any());
        verify(extensions).execute(eq("validate"), requests.capture());
        assertEquals("HIGH", requests.getValue().getInput().get("category"));
        org.mockito.Mockito.verifyNoMoreInteractions(extensions);
    }

    /** 测试执行表单级 beforeSubmit 绑定：验证表单级数据源被触发且绑定目标为表单所有者 */
    @Test
    void executesFormLevelBeforeSubmitBinding() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        PublishedFormSubmissionService service =
                service(releaseService, dataSourceService);

        EntityForm form = new EntityForm();
        form.setId("form-1");
        form.setEntityId("entity-1");
        form.setDataSourceBindingsDocument(
                """
                {"BEFORE_SUBMIT":{
                  "extensionId":"form-source"
                }}
                """);
        form.setNodes(List.of());
        form.setFields(List.of());
        when(releaseService.resolveRuntimeFormRelease(
                "form-1",
                null,
                null))
                .thenReturn(resolution(
                        form,
                        "release-1",
                        1));
        when(dataSourceService.execute(
                eq("form-source"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(Map.of("normalized", true));

        Map<String, Object> result = service.applyForm(
                "form-1",
                "expense",
                "record-1",
                "edit",
                Map.of("amount", 88),
                executionContext("trace-form"));

        assertEquals(
                Map.of(
                        "amount", 88,
                        "normalized", true),
                result);
        ArgumentCaptor<UiExtensionExecuteRequest> captor =
                ArgumentCaptor.forClass(
                        UiExtensionExecuteRequest.class);
        verify(dataSourceService).execute(
                eq("form-source"),
                captor.capture());
        assertEquals(null, captor.getValue().getOperationCode());
        assertEquals("OWNER", captor.getValue().getTargetType());
        assertEquals(null, captor.getValue().getTargetKey());
    }

    /**
     * 测试子表单参数由服务端按父记录重算：验证伪造 params 被忽略、空字段初始化、
     * 非空字段不覆盖、每条子行分别执行 BEFORE_SUBMIT 且幂等键互不相同。
     */
    @Test
    void recursivelyProcessesSubFormRowsWithTrustedParameters() {
        UiConfigReleaseService releaseService =
                mock(UiConfigReleaseService.class);
        UiInterfaceExtensionService dataSourceService =
                mock(UiInterfaceExtensionService.class);
        EntityDefinitionMapper definitionMapper =
                mock(EntityDefinitionMapper.class);
        PublishedFormSubmissionService service =
                service(
                        definitionMapper,
                        releaseService,
                        dataSourceService);

        EntityForm childForm = new EntityForm();
        childForm.setId("child-form");
        childForm.setEntityId("child-entity");
        childForm.setViewConfig(
                """
                {
                  "inputParameterSchema": {
                    "type": "object",
                    "required": ["projectId"],
                    "properties": {
                      "projectId": {
                        "type": "string",
                        "title": "项目ID"
                      }
                    }
                  }
                }
                """);
        EntityFormField sourceDept = new EntityFormField();
        sourceDept.setFieldCode("source_dept_id");
        sourceDept.setFieldName("来源部门");
        sourceDept.setFieldType("STRING");
        sourceDept.setIsReadonly(0);
        childForm.setFields(List.of(sourceDept));
        EntityFormNode childBeforeSubmit = new EntityFormNode();
        childBeforeSubmit.setId("child-before-submit");
        childBeforeSubmit.setNodeType("FIELD");
        childBeforeSubmit.setDataSourceBindingsDocument(
                """
                {
                  "BEFORE_SUBMIT": {
                    "extensionId": "child-source",
                    "sideEffectFree": true,
                    "inputMapping": {
                      "projectId": "params.projectId",
                      "sourceDeptId": "data.source_dept_id",
                      "parentRecordId": "parent.recordId",
                      "rowIndex": "row.index"
                    }
                  }
                }
                """);
        childForm.setNodes(List.of(childBeforeSubmit));

        EntityForm parentForm = new EntityForm();
        parentForm.setId("parent-form");
        parentForm.setEntityId("parent-entity");
        EntityFormNode subFormNode = new EntityFormNode();
        subFormNode.setId("members-node");
        subFormNode.setNodeKey("members");
        subFormNode.setNodeType("REPEATER");
        subFormNode.setPropsDocument(
                """
                {
                  "fieldCode": "members",
                  "componentProps": {
                    "subFormConfig": {
                      "childFormId": "child-form",
                      "childFormReleaseId": "child-release",
                      "childFormReleaseVersion": 1,
                      "childEntityId": "child-entity",
                      "childRefFieldCode": "parent_id",
                      "relationType": "ONE_TO_MANY",
                      "parameterContract": {
                        "version": 1,
                        "parameterMapping": {
                          "projectId": "parent.data.project_id"
                        },
                        "fieldInitializationMapping": {
                          "source_dept_id": "parent.data.dept_id"
                        }
                      }
                    }
                  }
                }
                """);
        parentForm.setNodes(List.of(subFormNode));

        when(releaseService.resolveRuntimeFormRelease(
                "parent-form",
                null,
                null))
                .thenReturn(resolution(
                        parentForm,
                        "parent-release",
                        1));
        when(releaseService.resolveRuntimeFormRelease(
                "child-form",
                "child-release",
                1))
                .thenReturn(new ResolvedEntityFormRelease(
                        childForm,
                        "child-release",
                        1,
                        true,
                        "child-hotfix",
                        "child-effective-hash",
                        "child-target",
                        UiRuntimePurpose.HISTORICAL));
        EntityDefinition childDefinition =
                new EntityDefinition();
        childDefinition.setId("child-entity");
        childDefinition.setEntityCode("project_member");
        when(definitionMapper.selectById("child-entity"))
                .thenReturn(childDefinition);
        when(dataSourceService.execute(
                eq("child-source"),
                org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> {
                    UiExtensionExecuteRequest request =
                            invocation.getArgument(1);
                    return Map.of(
                            "processedProject",
                            request.getInput().get("projectId"));
                });

        Map<String, Object> first = new LinkedHashMap<>();
        first.put("name", "甲");
        first.put("source_dept_id", "");
        Map<String, Object> second = new LinkedHashMap<>();
        second.put("name", "乙");
        second.put("source_dept_id", "manual-dept");
        Map<String, Object> submitted = Map.of(
                "project_id", "project-actual",
                "dept_id", "dept-from-parent",
                "params", Map.of(
                        "projectId",
                        "project-forged"),
                "members", List.of(first, second));
        Map<String, Object> result = service.applyForm(
                "parent-form",
                "parent_entity",
                "parent-record",
                "edit",
                submitted,
                executionContext("trace-subform"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> members =
                (List<Map<String, Object>>) result.get("members");
        assertEquals(
                "dept-from-parent",
                members.get(0).get("source_dept_id"));
        assertEquals(
                "manual-dept",
                members.get(1).get("source_dept_id"));
        assertEquals(
                "project-actual",
                members.get(0).get("processedProject"));
        assertEquals(
                "project-actual",
                members.get(1).get("processedProject"));
        FormUniqueMutationContext.Reference childReference =
                new FormUniqueMutationContext.Reference(
                        "child-form",
                        "child-release",
                        1,
                        "child-hotfix",
                        "child-effective-hash",
                        "child-target");
        assertEquals(
                List.of(childReference),
                TrustedSubFormUniqueReference
                        .remove(members.get(0)));
        assertEquals(
                List.of(childReference),
                TrustedSubFormUniqueReference
                        .remove(members.get(1)));
        Map<String, Object> preview =
                service.previewSideEffectFreeForm(
                        "parent-form",
                        null,
                        null,
                        "parent_entity",
                        "parent-record",
                        "edit",
                        submitted,
                        executionContext(
                                "trace-subform-preview"),
                        null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> previewMembers =
                (List<Map<String, Object>>) preview.get(
                        "members");
        assertTrue(TrustedSubFormUniqueReference
                .remove(previewMembers.get(0))
                .isEmpty());
        assertTrue(TrustedSubFormUniqueReference
                .remove(previewMembers.get(1))
                .isEmpty());

        ArgumentCaptor<UiExtensionExecuteRequest> captor =
                ArgumentCaptor.forClass(
                        UiExtensionExecuteRequest.class);
        verify(dataSourceService, times(4))
                .execute(
                        eq("child-source"),
                        captor.capture());
        List<UiExtensionExecuteRequest> requests =
                captor.getAllValues();
        assertEquals(
                "project-actual",
                requests.get(0).getInput().get("projectId"));
        assertEquals(
                "parent-record",
                requests.get(0).getInput().get(
                        "parentRecordId"));
        assertEquals(
                0,
                requests.get(0).getInput().get("rowIndex"));
        assertEquals(
                1,
                requests.get(1).getInput().get("rowIndex"));
        assertNotEquals(
                idempotencyKey(requests.get(0)),
                idempotencyKey(requests.get(1)));
        assertEquals(null, requests.get(0).getOperationCode());
        assertEquals(
                requests.get(0).getInput().get("idempotencyKey"),
                requests.get(0).getServerIdempotencyKey());
    }

    /** 构造带 beforeSubmit 数据源绑定的节点 */
    private EntityFormNode node(
            String id,
            String extensionId) {
        EntityFormNode node = new EntityFormNode();
        node.setId(id);
        node.setDataSourceBindingsDocument(
                "{\"BEFORE_SUBMIT\":{\"extensionId\":\""
                        + extensionId + "\"}}");
        return node;
    }

    private PublishedFormSubmissionService service(
            UiConfigReleaseService releaseService,
            UiInterfaceExtensionService dataSourceService) {
        return service(
                mock(EntityDefinitionMapper.class),
                releaseService,
                dataSourceService);
    }

    private PublishedFormSubmissionService service(
            EntityDefinitionMapper definitionMapper,
            UiConfigReleaseService releaseService,
            UiInterfaceExtensionService dataSourceService) {
        return service(
                definitionMapper,
                mock(EntityRelationMapper.class),
                releaseService,
                dataSourceService);
    }

    private PublishedFormSubmissionService service(
            EntityDefinitionMapper definitionMapper,
            EntityRelationMapper relationMapper,
            UiConfigReleaseService releaseService,
            UiInterfaceExtensionService dataSourceService) {
        return service(
                definitionMapper,
                relationMapper,
                releaseService,
                dataSourceService,
                mock(PublishedFormRequiredValidator.class));
    }

    private PublishedFormSubmissionService service(
            EntityDefinitionMapper definitionMapper,
            EntityRelationMapper relationMapper,
            UiConfigReleaseService releaseService,
            UiInterfaceExtensionService dataSourceService,
            PublishedFormRequiredValidator requiredValidator) {
        JsonDocumentCodec codec =
                new JsonDocumentCodec(new ObjectMapper());
        return new PublishedFormSubmissionService(
                definitionMapper,
                mock(EntityFormMapper.class),
                relationMapper,
                releaseService,
                dataSourceService,
                codec,
                new UiExtensionDefinitionValidator(codec),
                requiredValidator,
                new com.workflow.entity.form.application.validation.PublishedFormCrossFieldValidator(
                        mock(com.workflow.entity.data.application.EntityDataDynamicService.class),
                        new ObjectMapper(), codec,
                        new com.workflow.entity.form.application.PublishedFormConditionEvaluator(new ObjectMapper())));
    }

    /** 提交扩展改变值后必须重新比较，不能依赖浏览器预检的旧值。 */
    @Test
    void rejectsCrossFieldFailureIntroducedByBeforeSubmit() {
        var releases = mock(UiConfigReleaseService.class);
        var extensions = mock(UiInterfaceExtensionService.class);
        var service = service(mock(EntityDefinitionMapper.class), mock(EntityRelationMapper.class), releases, extensions);
        EntityForm form = new EntityForm(); form.setId("form-1"); form.setEntityId("entity-1");
        EntityFormField start = new EntityFormField(); start.setFieldCode("start"); start.setFieldType("INTEGER");
        EntityFormField end = new EntityFormField(); end.setFieldCode("end"); end.setFieldType("INTEGER");
        end.setValidationRules("{\"customValidators\":{\"version\":1,\"rules\":[{\"name\":\"compare_fields\",\"version\":1,\"triggers\":[\"CHANGE\"],\"params\":{\"rules\":[{\"id\":\"range\",\"operator\":\"GE\",\"targetFieldCode\":\"start\"}]}}]}}");
        end.setDataSourceBindings(Map.of("BEFORE_SUBMIT", Map.of("extensionId", "source-1")));
        form.setFields(List.of(start, end)); form.setNodes(List.of());
        when(releases.resolveRuntimeFormRelease("form-1", null, null)).thenReturn(resolution(form, "release-1", 1));
        when(extensions.execute(eq("source-1"), org.mockito.ArgumentMatchers.any())).thenReturn(Map.of("end", 5));
        var error = assertThrows(com.workflow.entity.form.application.error.FormCrossFieldValidationException.class,
                () -> service.applyForm("form-1", "expense", null, "edit", Map.of("start", 10, "end", 20)));
        assertEquals("end", error.getFieldErrors().get(0).fieldCode());
        assertEquals("range", error.getFieldErrors().get(0).ruleId());
    }

    /** 构造携带 traceKey 的表单提交执行上下文 */
    private FormSubmissionExecutionContext executionContext(
            String traceKey) {
        return new FormSubmissionExecutionContext(
                traceKey,
                "ENTITY_UPDATE",
                Map.of(
                        "recordId",
                        "record-1"));
    }

    /** 构造非钉版的已解析表单发布 */
    private ResolvedEntityFormRelease resolution(
            EntityForm form,
            String releaseId,
            Integer releaseVersion) {
        return new ResolvedEntityFormRelease(
                form,
                releaseId,
                releaseVersion);
    }

    /** 构造指定钉版标志的已解析表单发布 */
    private ResolvedEntityFormRelease resolution(
            EntityForm form,
            String releaseId,
            Integer releaseVersion,
            boolean pinned) {
        return new ResolvedEntityFormRelease(
                form,
                releaseId,
                releaseVersion,
                pinned);
    }

    /** 从数据源执行请求中提取幂等键 */
    private String idempotencyKey(
            UiExtensionExecuteRequest request) {
        return String.valueOf(
                request.getInput().get("idempotencyKey"));
    }
}
