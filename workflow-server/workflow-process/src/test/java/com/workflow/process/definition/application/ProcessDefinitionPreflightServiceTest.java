package com.workflow.process.definition.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.entity.ui.application.UiConfigReleaseService;
import com.workflow.entity.ui.infrastructure.persistence.record.UiConfigRelease;
import com.workflow.process.definition.application.port.FlowActionDesignPort;
import com.workflow.process.assignment.application.EmptyAssigneePolicyBpmnValidator;
import com.workflow.process.configuration.infrastructure.persistence.mapper.AssigneeConfigMapper;
import com.workflow.process.configuration.infrastructure.persistence.mapper.NodeConfigMapper;
import com.workflow.process.definition.api.response.ProcessPublishPreviewDTO;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessDefinitionConfigMapper;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessVersionHistoryMapper;
import com.workflow.process.definition.infrastructure.persistence.record.ProcessDefinitionConfig;
import com.workflow.process.configuration.infrastructure.persistence.record.NodeConfig;
import com.workflow.process.form.infrastructure.persistence.mapper.ProcessNodeFormMapper;
import com.workflow.process.form.infrastructure.persistence.record.ProcessNodeForm;
import com.workflow.process.publish.application.ProcessUiReleaseBindingService;
import org.flowable.bpmn.converter.BpmnXMLConverter;
import org.flowable.common.engine.impl.util.io.StringStreamSource;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.runtime.ProcessInstanceQuery;
import org.flowable.validation.ProcessValidatorFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 流程发布预检服务测试。 */
@ExtendWith(MockitoExtension.class)
class ProcessDefinitionPreflightServiceTest {

    @Mock private ProcessDefinitionConfigMapper processMapper;
    @Mock private ProcessVersionHistoryMapper versionMapper;
    @Mock private NodeConfigMapper nodeConfigMapper;
    @Mock private AssigneeConfigMapper assigneeConfigMapper;
    @Mock private FlowActionDesignPort actionDesignPort;
    @Mock private ProcessBpmnPublishSanitizer sanitizer;
    @Mock private ProcessPublishHistoryService publishHistoryService;
    @Mock private RuntimeService runtimeService;
    @Mock private ProcessInstanceQuery processInstanceQuery;
    @Mock private EmptyAssigneePolicyBpmnValidator emptyAssigneePolicyValidator;

    private ProcessDefinitionPreflightService service;
    private ProcessDefinitionConfig process;

    @BeforeEach
    void setUp() {
        service = new ProcessDefinitionPreflightService(
                processMapper, versionMapper, nodeConfigMapper, assigneeConfigMapper,
                actionDesignPort, sanitizer, publishHistoryService, runtimeService, new ObjectMapper());
        service.setEmptyAssigneePolicyBpmnValidator(
                emptyAssigneePolicyValidator);
        process = new ProcessDefinitionConfig();
        process.setId("process-1");
        process.setProcessKey("expense_flow");
        process.setProcessName("费用审批");
        process.setDraftRevision(4L);
        process.setPublishedRevision(3L);
        process.setBasePublishedVersion(2);

        when(versionMapper.findByProcessConfigId("process-1")).thenReturn(List.of());
        lenient().when(nodeConfigMapper.findByProcessConfigId("process-1")).thenReturn(List.of());
        when(runtimeService.createProcessInstanceQuery()).thenReturn(processInstanceQuery);
        when(processInstanceQuery.processDefinitionKey("expense_flow")).thenReturn(processInstanceQuery);
        when(processInstanceQuery.active()).thenReturn(processInstanceQuery);
        when(processInstanceQuery.count()).thenReturn(3L);
        lenient().when(sanitizer.sanitize(
                anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    /** 验证合法流程可发布，并返回稳定 revision、影响统计和令牌。 */
    @Test
    void validProcessProducesPublishablePreview() {
        process.setBpmnXml(validXml());

        ProcessPublishPreviewDTO first = service.preview(process);
        ProcessPublishPreviewDTO second = service.preview(process);

        assertTrue(first.publishable());
        assertEquals(0, first.blockerCount());
        assertEquals(4L, first.revision());
        assertEquals(3L, first.activeInstanceCount());
        assertEquals(64, first.previewToken().length());
        assertEquals(first.previewToken(), second.previewToken());
        verify(emptyAssigneePolicyValidator, times(2))
                .validate(process.getBpmnXml());
    }

    /** 连线状态并发写入只作提醒：预检通过、可发布，且提示能定位到分叉节点与具体出线。 */
    @Test
    void entityStateWriteConflictIsWarningWithoutBlockingPublish() {
        process.setBpmnXml(parallelStatusSplitXml());

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertTrue(preview.publishable());
        assertEquals(0, preview.blockerCount());
        assertTrue(preview.issues().stream().noneMatch(value -> value.blocking()));
        var issue = preview.issues().stream()
                .filter(value -> "ENTITY_STATE_WRITE_CONFLICT".equals(value.code()))
                .findFirst()
                .orElseThrow();
        assertFalse(issue.blocking());
        assertEquals("Split", issue.elementId());
        assertEquals("parallelGateway", issue.elementType());
        assertTrue(issue.message().contains("「通过结束」写「已通过」"), issue.message());
        assertTrue(issue.message().contains("「驳回结束」写「已驳回」"), issue.message());
        assertEquals("/process/design/process-1?elementId=Split", issue.fixRoute());
    }

    @Test
    void rejectsInvalidAndDuplicateNodeCodesAtPublishPreflight() {
        String extension = """
                <bpmn:extensionElements><flowable:properties>
                  <flowable:property name="nodeCode" value="%s"/>
                </flowable:properties></bpmn:extensionElements>
                """;
        String xml = validXml().replace("<bpmn:userTask id=\"ApproveTask\" flowable:assignee=\"admin\"/>",
                "<bpmn:userTask id=\"ApproveTask\" flowable:assignee=\"admin\">"
                        + extension.formatted("finance_review") + "</bpmn:userTask>");
        process.setBpmnXml(xml);
        assertTrue(service.preview(process).publishable());

        process.setBpmnXml(xml.replace("finance_review", "9-review"));
        assertTrue(service.preview(process).issues().stream().anyMatch(issue -> issue.blocking()
                && "NODE_CODE_INVALID".equals(issue.code()) && "ApproveTask".equals(issue.elementId())));

        process.setBpmnXml(xml.replace("<bpmn:startEvent id=\"Start\"/>",
                "<bpmn:startEvent id=\"Start\">" + extension.formatted("finance_review") + "</bpmn:startEvent>"));
        assertTrue(service.preview(process).issues().stream().anyMatch(issue -> issue.blocking()
                && "NODE_CODE_DUPLICATE".equals(issue.code()) && "ApproveTask".equals(issue.elementId())));
    }

    /** 独立预检需开启可加行锁的事务，避免表单依赖检查因只读事务而误报发布阻断。 */
    @Test
    void previewByIdLocksNodeFormsInWritableTransaction() throws Exception {
        process.setBpmnXml(validXml());
        when(processMapper.selectById("process-1")).thenReturn(process);

        ProcessNodeFormMapper nodeFormMapper = mock(ProcessNodeFormMapper.class);
        UiConfigReleaseService uiConfigReleaseService = mock(UiConfigReleaseService.class);
        ProcessNodeForm nodeForm = new ProcessNodeForm();
        nodeForm.setNodeId("ApproveTask");
        nodeForm.setFormId("form-1");
        when(nodeFormMapper.selectByProcessConfigId("process-1")).thenAnswer(invocation -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertFalse(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            return List.of(nodeForm);
        });
        doAnswer(invocation -> {
            // 使用真实快照服务走到加锁入口，确保将来调整调用链时仍覆盖 SELECT FOR UPDATE 的事务要求。
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertFalse(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            return null;
        }).when(uiConfigReleaseService).lockFormForProcessPublish("form-1");
        UiConfigRelease release = new UiConfigRelease();
        release.setId("form-release-1");
        release.setVersion(1);
        when(uiConfigReleaseService.active(UiConfigReleaseService.FORM, "form-1"))
                .thenReturn(release);
        ProcessPublishHistoryService realPublishHistoryService = new ProcessPublishHistoryService(
                versionMapper, actionDesignPort, nodeFormMapper, uiConfigReleaseService,
                mock(ProcessUiReleaseBindingService.class), new ObjectMapper());
        ProcessDefinitionPreflightService target = new ProcessDefinitionPreflightService(
                processMapper, versionMapper, nodeConfigMapper, assigneeConfigMapper,
                actionDesignPort, sanitizer, realPublishHistoryService, runtimeService, new ObjectMapper());
        target.setEmptyAssigneePolicyBpmnValidator(emptyAssigneePolicyValidator);

        // 普通直接调用不会应用 @Transactional；通过 Spring 代理验证实际事务边界和 JDBC 提交。
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        TransactionInterceptor transactionInterceptor = new TransactionInterceptor();
        transactionInterceptor.setTransactionManager(new DataSourceTransactionManager(dataSource));
        transactionInterceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        ProxyFactory proxyFactory = new ProxyFactory(target);
        proxyFactory.addAdvice(transactionInterceptor);
        ProcessDefinitionPreflightService transactionalService =
                (ProcessDefinitionPreflightService) proxyFactory.getProxy();

        ProcessPublishPreviewDTO preview = transactionalService.preview("process-1");

        assertTrue(preview.publishable());
        assertEquals(0, preview.blockerCount());
        verify(uiConfigReleaseService).lockFormForProcessPublish("form-1");
        verify(uiConfigReleaseService).active(UiConfigReleaseService.FORM, "form-1");
        verify(connection, never()).setReadOnly(true);
        verify(connection).commit();
        verify(connection, never()).rollback();
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
    }

    @Test
    void emptyAssigneePolicyFailureBlocksPreflight() {
        process.setBpmnXml(validXml());
        doThrow(new IllegalArgumentException(
                "EMPTY_ASSIGNEE_POLICY_INVALID [ApproveTask]"))
                .when(emptyAssigneePolicyValidator)
                .validate(process.getBpmnXml());

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.publishable());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.message().contains("EMPTY_ASSIGNEE_POLICY_INVALID")));
    }

    /** 多流程协作图的主流程歧义应转换为稳定、可定位的发布阻断码。 */
    @Test
    void ambiguousExecutableProcessesProduceStableBlocker() {
        process.setBpmnXml(validXml());
        doThrow(new IllegalArgumentException(
                "BPMN_EXECUTABLE_PROCESS_AMBIGUOUS: 多流程协作图必须且只能包含一个主流程"))
                .when(sanitizer)
                .sanitize(
                        process.getBpmnXml(),
                        process.getProcessKey(),
                        process.getId());

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.publishable());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("BPMN_EXECUTABLE_PROCESS_AMBIGUOUS")
                        && issue.blocking()));
    }

    /** 未命名数据对象应由共享发布清洗器转换为稳定、可定位的预检阻断。 */
    @Test
    void unnamedDataObjectProducesStableBlocker() {
        process.setBpmnXml(validXml());
        doThrow(new IllegalArgumentException(
                "BPMN_DATA_OBJECT_NAME_MISSING: 数据对象必须配置名称, "
                        + "element=DataObjectReference_1"))
                .when(sanitizer)
                .sanitize(
                        process.getBpmnXml(),
                        process.getProcessKey(),
                        process.getId());

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.publishable());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("BPMN_DATA_OBJECT_NAME_MISSING")
                        && "DataObjectReference_1".equals(issue.elementId())
                        && issue.blocking()));
    }

    /** 数据存储和普通任务数据关联应提示能力边界，但不能阻断合法流程发布。 */
    @Test
    void modelingOnlyDataComponentsProduceNonBlockingWarnings() {
        process.setBpmnXml(modelingOnlyDataComponentsXml());

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertTrue(preview.publishable());
        assertEquals(0, preview.blockerCount());
        assertEquals(3, preview.warningCount());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("BPMN_DATA_STORE_MODEL_ONLY")
                        && "DataStoreReference_1".equals(issue.elementId())
                        && issue.message().contains("不会自动持久化")
                        && !issue.blocking()));
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("BPMN_DATA_ASSOCIATION_MODEL_ONLY")
                        && "DataInputAssociation_1".equals(issue.elementId())
                        && issue.message().contains("不会自动映射流程变量")
                        && !issue.blocking()));
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("BPMN_DATA_ASSOCIATION_MODEL_ONLY")
                        && "DataOutputAssociation_1".equals(issue.elementId())
                        && !issue.blocking()));
    }

    /** 默认分支可选，但取消该限制不能放过未配置办理人的任务。 */
    @Test
    void missingAssignmentRemainsBlockingWithoutGatewayDefault() {
        process.setBpmnXml(invalidXml());

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.publishable());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("USER_TASK_ASSIGNEE_MISSING")
                        && "ApproveTask".equals(issue.elementId())));
        assertFalse(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("GATEWAY_DEFAULT_FLOW_MISSING")));
        assertTrue(preview.issues().stream().allMatch(issue -> issue.fixRoute() != null));
    }

    /** 三路条件覆盖负数、零和正数时，无默认分支也应同时通过预检和 Flowable 原生模型校验。 */
    @Test
    void exhaustiveGatewayConditionsArePublishableWithoutDefault() {
        process.setBpmnXml(threeWayGatewayXml());

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertTrue(preview.publishable());
        assertEquals(0, preview.blockerCount());
        assertFalse(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("GATEWAY_DEFAULT_FLOW_MISSING")));
        var model = new BpmnXMLConverter().convertToBpmnModel(
                new StringStreamSource(process.getBpmnXml()), false, false);
        var engineIssues = new ProcessValidatorFactory()
                .createDefaultProcessValidator().validate(model);
        assertTrue(engineIssues.isEmpty(), () -> "Flowable 模型校验失败: " + engineIssues);
    }

    /** 不强制兜底分支后，遗漏连线条件仍需定位并阻断，避免意外走入无条件分支。 */
    @Test
    void missingNonDefaultConditionStillBlocksPublishing() {
        process.setBpmnXml(threeWayGatewayXml().replace(
                "<bpmn:conditionExpression>${amount == 0}</bpmn:conditionExpression>", ""));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.publishable());
        assertEquals(1, preview.blockerCount());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("GATEWAY_CONDITION_MISSING")
                        && issue.blocking()
                        && "FlowZero".equals(issue.elementId())));
    }

    /** 显式选择的默认分支仍允许不填写条件，保持原有兜底配置兼容。 */
    @Test
    void explicitDefaultFlowDoesNotRequireCondition() {
        process.setBpmnXml(threeWayGatewayXml()
                .replace("<bpmn:exclusiveGateway id=\"Decision\"/>",
                        "<bpmn:exclusiveGateway id=\"Decision\" default=\"FlowZero\"/>")
                .replace("<bpmn:conditionExpression>${amount == 0}</bpmn:conditionExpression>", ""));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertTrue(preview.publishable());
        assertEquals(0, preview.blockerCount());
    }

    /** 包容分叉无默认流时，业务字段可能全部不命中；预检应提示运行失败风险。 */
    @Test
    void inclusiveGatewayWithoutDefaultWarnsAboutZeroMatch() {
        process.setBpmnXml(threeWayGatewayXml().replace("exclusiveGateway", "inclusiveGateway"));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertTrue(preview.publishable());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("INCLUSIVE_GATEWAY_NO_DEFAULT")
                        && "Decision".equals(issue.elementId())
                        && !issue.blocking()));
    }

    /** 默认流为零命中提供兜底，存在时不再给出包容网关无兜底提醒。 */
    @Test
    void inclusiveGatewayWithDefaultDoesNotWarnAboutZeroMatch() {
        process.setBpmnXml(threeWayGatewayXml()
                .replace("exclusiveGateway", "inclusiveGateway")
                .replace("<bpmn:inclusiveGateway id=\"Decision\"/>",
                        "<bpmn:inclusiveGateway id=\"Decision\" default=\"FlowZero\"/>"));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("INCLUSIVE_GATEWAY_NO_DEFAULT")));
    }

    /** 网关转换遗留的可视化条件组没有对应执行表达式时，发布必须阻断。 */
    @Test
    void staleConditionGroupOnInclusiveFlowBlocksPublishing() {
        process.setBpmnXml(threeWayGatewayXml()
                .replace("exclusiveGateway", "inclusiveGateway")
                .replace("targetNamespace=\"http://workflow.test/gateway\"",
                        "xmlns:flowable=\"http://flowable.org/bpmn\" "
                                + "targetNamespace=\"http://workflow.test/gateway\"")
                .replace("<bpmn:sequenceFlow id=\"FlowZero\" sourceRef=\"Decision\" targetRef=\"Zero\">",
                        "<bpmn:sequenceFlow id=\"FlowZero\" sourceRef=\"Decision\" targetRef=\"Zero\">"
                                + "<bpmn:extensionElements><flowable:properties>"
                                + "<flowable:property name=\"conditionGroupConfig\" value=\"saved-group\"/>"
                                + "</flowable:properties></bpmn:extensionElements>")
                .replace("<bpmn:conditionExpression>${amount == 0}</bpmn:conditionExpression>", ""));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.publishable());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("GATEWAY_CONDITION_CONFIG_NOT_EFFECTIVE")
                        && "FlowZero".equals(issue.elementId())
                        && issue.blocking()));
    }

    @Test
    void alwaysSkipUserTaskDoesNotRequireFallbackAssignee() {
        process.setBpmnXml(skipXml("true", "${amount > 100}"));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertTrue(preview.publishable());
        assertFalse(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("USER_TASK_ASSIGNEE_MISSING")));
    }

    @Test
    void conditionalSkipRequiresAssigneeEvenWhenOldSnapshotSaidAlways() {
        NodeConfig stale = new NodeConfig();
        stale.setId("node-config-old");
        stale.setNodeId("ApproveTask");
        stale.setSkipNode(true);
        when(nodeConfigMapper.findByProcessConfigId("process-1"))
                .thenReturn(List.of(stale));
        process.setBpmnXml(skipXml(
                "false", "${amount > 100}"));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.publishable());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("USER_TASK_ASSIGNEE_MISSING")
                        && "ApproveTask".equals(issue.elementId())));
    }

    @Test
    void reachableAlwaysSkipCycleBlocksPublishing() {
        process.setBpmnXml(userTaskCycleXml(
                "flowable:skipExpression=\"${true}\""));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.publishable());
        assertTrue(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("ALWAYS_SKIP_CYCLE")
                        && issue.blocking()
                        && "LoopTask".equals(issue.elementId())));
    }

    @Test
    void cycleWithManualUserTaskRemainsPublishable() {
        process.setBpmnXml(userTaskCycleXml(
                "flowable:assignee=\"admin\""));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertTrue(preview.publishable());
        assertFalse(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("ALWAYS_SKIP_CYCLE")));
    }

    @Test
    void alwaysSkipCycleThroughImmediateActivitiesBlocksPublishing() {
        List<String> immediateActivities = List.of(
                "<bpmn:task id=\"Bridge\"/>",
                "<bpmn:manualTask id=\"Bridge\"/>",
                "<bpmn:serviceTask id=\"Bridge\" "
                        + "flowable:delegateExpression=\"${restServiceTaskDelegate}\"/>",
                "<bpmn:sendTask id=\"Bridge\"/>",
                "<bpmn:businessRuleTask id=\"Bridge\"/>",
                "<bpmn:scriptTask id=\"Bridge\" scriptFormat=\"groovy\">"
                        + "<bpmn:script>return null</bpmn:script>"
                        + "</bpmn:scriptTask>",
                "<bpmn:intermediateThrowEvent id=\"Bridge\"/>");

        for (String bridge : immediateActivities) {
            process.setBpmnXml(cycleThroughNodeXml(
                    "<bpmn:userTask id=\"LoopTask\" "
                            + "flowable:skipExpression=\"${true}\"/>",
                    bridge));

            ProcessPublishPreviewDTO preview = service.preview(process);

            assertTrue(preview.issues().stream().anyMatch(issue ->
                            issue.code().equals("ALWAYS_SKIP_CYCLE")
                                    && issue.blocking()),
                    () -> "同步节点未被纳入跳过环: " + bridge);
        }
    }

    @Test
    void falseMarkerCannotMaskLiteralAlwaysSkipCycle() {
        for (String expression : List.of(
                "${true}", "#{true}", "${skipNodeEnabled}")) {
            process.setBpmnXml(cycleThroughNodeXml(
                    userTaskWithSkipMarker(expression, "false", null),
                    "<bpmn:manualTask id=\"Bridge\"/>"));

            ProcessPublishPreviewDTO preview = service.preview(process);

            assertTrue(preview.issues().stream().anyMatch(issue ->
                            issue.code().equals("ALWAYS_SKIP_CYCLE")
                                    && "LoopTask".equals(issue.elementId())),
                    () -> "恒真表达式被 skipNode=false 掩盖: " + expression);
        }
    }

    @Test
    void arbitraryConstantExpressionIsNotEvaluatedAsAlwaysSkip() {
        process.setBpmnXml(cycleThroughNodeXml(
                userTaskWithSkipMarker(
                        "${true == true}", "false", "admin"),
                "<bpmn:manualTask id=\"Bridge\"/>"));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.issues().stream().anyMatch(issue ->
                issue.code().equals("ALWAYS_SKIP_CYCLE")));
    }

    @Test
    void waitAndExternalScopeBoundariesBreakAlwaysSkipCycleDetection() {
        List<String> waitingActivities = List.of(
                "<bpmn:receiveTask id=\"Bridge\"/>",
                "<bpmn:intermediateCatchEvent id=\"Bridge\">"
                        + "<bpmn:timerEventDefinition>"
                        + "<bpmn:timeDuration>PT1M</bpmn:timeDuration>"
                        + "</bpmn:timerEventDefinition>"
                        + "</bpmn:intermediateCatchEvent>",
                "<bpmn:callActivity id=\"Bridge\" calledElement=\"child\"/>",
                "<bpmn:serviceTask id=\"Bridge\" flowable:triggerable=\"true\" "
                        + "flowable:delegateExpression=\"${restServiceTaskDelegate}\"/>",
                "<bpmn:serviceTask id=\"Bridge\" flowable:type=\"external-worker\"/>",
                "<bpmn:serviceTask id=\"Bridge\" flowable:type=\"case\"/>");

        for (String bridge : waitingActivities) {
            process.setBpmnXml(cycleThroughNodeXml(
                    "<bpmn:userTask id=\"LoopTask\" "
                            + "flowable:skipExpression=\"${true}\"/>",
                    bridge));

            ProcessPublishPreviewDTO preview = service.preview(process);

            assertFalse(preview.issues().stream().anyMatch(issue ->
                            issue.code().equals("ALWAYS_SKIP_CYCLE")),
                    () -> "等待或外部作用域边界被误判为同步跳过环: " + bridge);
        }
    }

    @Test
    void embeddedSubProcessDependsOnItsInternalWaitStates() {
        String synchronousSubProcess = """
                <bpmn:subProcess id="Bridge">
                  <bpmn:startEvent id="SubStart"/>
                  <bpmn:manualTask id="SubWork"/>
                  <bpmn:endEvent id="SubEnd"/>
                  <bpmn:sequenceFlow id="SubFlow1" sourceRef="SubStart" targetRef="SubWork"/>
                  <bpmn:sequenceFlow id="SubFlow2" sourceRef="SubWork" targetRef="SubEnd"/>
                </bpmn:subProcess>
                """;
        process.setBpmnXml(cycleThroughNodeXml(
                "<bpmn:userTask id=\"LoopTask\" "
                        + "flowable:skipExpression=\"${true}\"/>",
                synchronousSubProcess));

        ProcessPublishPreviewDTO synchronousPreview = service.preview(process);

        assertTrue(synchronousPreview.issues().stream().anyMatch(issue ->
                issue.code().equals("ALWAYS_SKIP_CYCLE")));

        String waitingSubProcess = """
                <bpmn:subProcess id="Bridge">
                  <bpmn:startEvent id="SubStart"/>
                  <bpmn:userTask id="SubReview" flowable:assignee="admin"/>
                  <bpmn:endEvent id="SubEnd"/>
                  <bpmn:sequenceFlow id="SubFlow1" sourceRef="SubStart" targetRef="SubReview"/>
                  <bpmn:sequenceFlow id="SubFlow2" sourceRef="SubReview" targetRef="SubEnd"/>
                </bpmn:subProcess>
                """;
        process.setBpmnXml(cycleThroughNodeXml(
                "<bpmn:userTask id=\"LoopTask\" "
                        + "flowable:skipExpression=\"${true}\"/>",
                waitingSubProcess));

        ProcessPublishPreviewDTO waitingPreview = service.preview(process);

        assertFalse(waitingPreview.issues().stream().anyMatch(issue ->
                issue.code().equals("ALWAYS_SKIP_CYCLE")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"eventBasedGateway", "complexGateway"})
    void removedGatewayIsReportedOnTheNodeInsteadOfItsConnections(String type) {
        process.setBpmnXml(threeWayGatewayXml().replace("exclusiveGateway", type));

        ProcessPublishPreviewDTO preview = service.preview(process);

        assertFalse(preview.publishable());
        var issue = preview.issues().stream()
                .filter(item -> item.code().equals("BPMN_GATEWAY_UNSUPPORTED"))
                .findFirst().orElseThrow();
        assertEquals("Decision", issue.elementId());
        assertEquals(type, issue.elementType());
        assertFalse(preview.issues().stream().anyMatch(item -> item.code().startsWith("SEQUENCE_")));
    }

    private String validXml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                  xmlns:flowable="http://flowable.org/bpmn">
                  <bpmn:process id="expense_flow" isExecutable="true">
                    <bpmn:startEvent id="Start"/>
                    <bpmn:userTask id="ApproveTask" flowable:assignee="admin"/>
                    <bpmn:endEvent id="End"/>
                    <bpmn:sequenceFlow id="Flow1" sourceRef="Start" targetRef="ApproveTask"/>
                    <bpmn:sequenceFlow id="Flow2" sourceRef="ApproveTask" targetRef="End"/>
                  </bpmn:process>
                </bpmn:definitions>
                """;
    }

    /** 并行分叉两条出线各写不同状态，用于验证状态并发写入只提示不阻断。 */
    private String parallelStatusSplitXml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                  xmlns:flowable="http://flowable.org/bpmn"
                                  targetNamespace="http://workflow.test/process">
                  <bpmn:process id="expense_flow" isExecutable="true">
                    <bpmn:startEvent id="Start"/>
                    <bpmn:parallelGateway id="Split" name="审批分流"/>
                    <bpmn:endEvent id="ApprovedEnd" name="通过结束"/>
                    <bpmn:endEvent id="RejectedEnd" name="驳回结束"/>
                    <bpmn:sequenceFlow id="FlowStart" sourceRef="Start" targetRef="Split"/>
                    <bpmn:sequenceFlow id="FlowApprove" sourceRef="Split" targetRef="ApprovedEnd">
                      <bpmn:extensionElements><flowable:properties>
                        <flowable:property name="entityStatusCode" value="APPROVED"/>
                        <flowable:property name="entityStatusName" value="已通过"/>
                      </flowable:properties></bpmn:extensionElements>
                    </bpmn:sequenceFlow>
                    <bpmn:sequenceFlow id="FlowReject" sourceRef="Split" targetRef="RejectedEnd">
                      <bpmn:extensionElements><flowable:properties>
                        <flowable:property name="entityStatusCode" value="REJECTED"/>
                        <flowable:property name="entityStatusName" value="已驳回"/>
                      </flowable:properties></bpmn:extensionElements>
                    </bpmn:sequenceFlow>
                  </bpmn:process>
                </bpmn:definitions>
                """;
    }

    private String threeWayGatewayXml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                  targetNamespace="http://workflow.test/gateway">
                  <bpmn:process id="expense_flow" isExecutable="true">
                    <bpmn:startEvent id="Start"/>
                    <bpmn:exclusiveGateway id="Decision"/>
                    <bpmn:endEvent id="Negative"/>
                    <bpmn:endEvent id="Zero"/>
                    <bpmn:endEvent id="Positive"/>
                    <bpmn:sequenceFlow id="FlowStart" sourceRef="Start" targetRef="Decision"/>
                    <bpmn:sequenceFlow id="FlowNegative" sourceRef="Decision" targetRef="Negative">
                      <bpmn:conditionExpression>${amount &lt; 0}</bpmn:conditionExpression>
                    </bpmn:sequenceFlow>
                    <bpmn:sequenceFlow id="FlowZero" sourceRef="Decision" targetRef="Zero">
                      <bpmn:conditionExpression>${amount == 0}</bpmn:conditionExpression>
                    </bpmn:sequenceFlow>
                    <bpmn:sequenceFlow id="FlowPositive" sourceRef="Decision" targetRef="Positive">
                      <bpmn:conditionExpression>${amount &gt; 0}</bpmn:conditionExpression>
                    </bpmn:sequenceFlow>
                  </bpmn:process>
                </bpmn:definitions>
                """;
    }

    private String invalidXml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL">
                  <bpmn:process id="expense_flow" isExecutable="true">
                    <bpmn:startEvent id="Start"/>
                    <bpmn:userTask id="ApproveTask"/>
                    <bpmn:exclusiveGateway id="Decision"/>
                    <bpmn:endEvent id="Approved"/>
                    <bpmn:endEvent id="Rejected"/>
                    <bpmn:sequenceFlow id="Flow1" sourceRef="Start" targetRef="ApproveTask"/>
                    <bpmn:sequenceFlow id="Flow2" sourceRef="ApproveTask" targetRef="Decision"/>
                    <bpmn:sequenceFlow id="Flow3" sourceRef="Decision" targetRef="Approved">
                      <bpmn:conditionExpression>${approved == true}</bpmn:conditionExpression>
                    </bpmn:sequenceFlow>
                    <bpmn:sequenceFlow id="Flow4" sourceRef="Decision" targetRef="Rejected">
                      <bpmn:conditionExpression>${approved == false}</bpmn:conditionExpression>
                    </bpmn:sequenceFlow>
                  </bpmn:process>
                </bpmn:definitions>
                """;
    }

    private String skipXml(
            String skipNode,
            String skipExpression) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                  xmlns:flowable="http://flowable.org/bpmn">
                  <bpmn:process id="expense_flow" isExecutable="true">
                    <bpmn:startEvent id="Start"/>
                    <bpmn:userTask id="ApproveTask" flowable:skipExpression="%s">
                      <bpmn:extensionElements>
                        <flowable:properties>
                          <flowable:property name="skipNode" value="%s"/>
                        </flowable:properties>
                      </bpmn:extensionElements>
                    </bpmn:userTask>
                    <bpmn:endEvent id="End"/>
                    <bpmn:sequenceFlow id="Flow1" sourceRef="Start" targetRef="ApproveTask"/>
                    <bpmn:sequenceFlow id="Flow2" sourceRef="ApproveTask" targetRef="End"/>
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(skipExpression, skipNode);
    }

    private String userTaskCycleXml(String taskAttributes) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                  xmlns:flowable="http://flowable.org/bpmn">
                  <bpmn:process id="expense_flow" isExecutable="true">
                    <bpmn:startEvent id="Start"/>
                    <bpmn:userTask id="LoopTask" %s/>
                    <bpmn:exclusiveGateway id="LoopRoute" default="FlowEnd"/>
                    <bpmn:endEvent id="End"/>
                    <bpmn:sequenceFlow id="FlowStart" sourceRef="Start" targetRef="LoopTask"/>
                    <bpmn:sequenceFlow id="FlowRoute" sourceRef="LoopTask" targetRef="LoopRoute"/>
                    <bpmn:sequenceFlow id="FlowLoop" sourceRef="LoopRoute" targetRef="LoopTask">
                      <bpmn:conditionExpression>${retry == true}</bpmn:conditionExpression>
                    </bpmn:sequenceFlow>
                    <bpmn:sequenceFlow id="FlowEnd" sourceRef="LoopRoute" targetRef="End"/>
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(taskAttributes);
    }

    private String cycleThroughNodeXml(
            String loopTask,
            String bridgeNode) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                  xmlns:flowable="http://flowable.org/bpmn">
                  <bpmn:process id="expense_flow" isExecutable="true">
                    <bpmn:startEvent id="Start"/>
                    %s
                    %s
                    <bpmn:endEvent id="End"/>
                    <bpmn:sequenceFlow id="FlowStart" sourceRef="Start" targetRef="LoopTask"/>
                    <bpmn:sequenceFlow id="FlowToBridge" sourceRef="LoopTask" targetRef="Bridge"/>
                    <bpmn:sequenceFlow id="FlowBack" sourceRef="Bridge" targetRef="LoopTask"/>
                    <bpmn:sequenceFlow id="FlowEnd" sourceRef="LoopTask" targetRef="End"/>
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(loopTask, bridgeNode);
    }

    private String userTaskWithSkipMarker(
            String expression,
            String skipNode,
            String assignee) {
        String assignment = assignee == null
                ? ""
                : " flowable:assignee=\"" + assignee + "\"";
        return """
                <bpmn:userTask id="LoopTask" flowable:skipExpression="%s"%s>
                  <bpmn:extensionElements>
                    <flowable:properties>
                      <flowable:property name="skipNode" value="%s"/>
                    </flowable:properties>
                  </bpmn:extensionElements>
                </bpmn:userTask>
                """.formatted(expression, assignment, skipNode);
    }

    private String modelingOnlyDataComponentsXml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                  xmlns:flowable="http://flowable.org/bpmn">
                  <bpmn:dataStore id="DataStore_1" name="共享业务数据"/>
                  <bpmn:process id="expense_flow" isExecutable="true">
                    <bpmn:dataStoreReference id="DataStoreReference_1"
                                             name="共享业务数据存储"
                                             dataStoreRef="DataStore_1"/>
                    <bpmn:dataObject id="DataObject_Input" name="输入数据"/>
                    <bpmn:dataObjectReference id="DataObjectReference_Input"
                                              name="输入数据"
                                              dataObjectRef="DataObject_Input"/>
                    <bpmn:dataObject id="DataObject_Output" name="输出数据"/>
                    <bpmn:dataObjectReference id="DataObjectReference_Output"
                                              name="输出数据"
                                              dataObjectRef="DataObject_Output"/>
                    <bpmn:startEvent id="Start"/>
                    <bpmn:serviceTask id="MappedTask">
                      <bpmn:ioSpecification>
                        <bpmn:dataInput id="DataInput_1" name="input"/>
                        <bpmn:dataOutput id="DataOutput_1" name="output"/>
                        <bpmn:inputSet id="InputSet_1">
                          <bpmn:dataInputRefs>DataInput_1</bpmn:dataInputRefs>
                        </bpmn:inputSet>
                        <bpmn:outputSet id="OutputSet_1">
                          <bpmn:dataOutputRefs>DataOutput_1</bpmn:dataOutputRefs>
                        </bpmn:outputSet>
                      </bpmn:ioSpecification>
                      <bpmn:dataInputAssociation id="DataInputAssociation_1">
                        <bpmn:sourceRef>DataObjectReference_Input</bpmn:sourceRef>
                        <bpmn:targetRef>DataInput_1</bpmn:targetRef>
                      </bpmn:dataInputAssociation>
                      <bpmn:dataOutputAssociation id="DataOutputAssociation_1">
                        <bpmn:sourceRef>DataOutput_1</bpmn:sourceRef>
                        <bpmn:targetRef>DataObjectReference_Output</bpmn:targetRef>
                      </bpmn:dataOutputAssociation>
                    </bpmn:serviceTask>
                    <bpmn:endEvent id="End"/>
                    <bpmn:sequenceFlow id="Flow1" sourceRef="Start" targetRef="MappedTask"/>
                    <bpmn:sequenceFlow id="Flow2" sourceRef="MappedTask" targetRef="End"/>
                  </bpmn:process>
                </bpmn:definitions>
                """;
    }
}
