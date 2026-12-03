package com.workflow.process.task;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.authorization.role.infrastructure.persistence.mapper.SysRoleMapper;
import com.workflow.admin.authorization.role.infrastructure.persistence.record.SysRole;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.record.SysGroup;
import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.admin.security.context.UserContext;
import com.workflow.core.error.ForbiddenException;
import com.workflow.port.entity.EntityProcessStatePort;
import com.workflow.port.system.ProcessCandidateMemberPort;
import com.workflow.port.system.model.identity.IdentityUser;
import com.workflow.port.system.SysUserLookupPort;
import com.workflow.contracts.process.assignment.model.PersonResolveResult;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.contracts.process.assignment.model.PersonPrincipal;
import com.workflow.contracts.process.assignment.model.PersonResolverDescriptor;
import com.workflow.contracts.process.assignment.spi.PersonResolverProvider;
import com.workflow.process.assignment.application.PersonResolverRuntimeService;
import com.workflow.process.assignment.domain.AllEnabledUserAssignment;
import com.workflow.process.assignment.infrastructure.flowable.MultiInstanceCollectionListener;
import com.workflow.process.assignment.infrastructure.flowable.PersonResolverTaskAssignmentListener;
import com.workflow.process.audit.infrastructure.persistence.mapper.ProcessOperationLogMapper;
import com.workflow.process.cc.application.ProcessCcService;
import com.workflow.process.definition.application.ProcessBpmnPublishSanitizer;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessVersionHistoryMapper;
import com.workflow.process.form.application.NodeFormSubmissionService;
import com.workflow.process.task.application.MultiInstanceOutcomeService;
import com.workflow.process.task.application.ProcessTaskService;
import com.workflow.process.task.application.TaskActionService;
import com.workflow.process.task.application.TaskIdentityAccessService;
import com.workflow.process.task.application.nextapproval.NextApproverOverrideService;
import com.workflow.process.task.application.operation.NodeOperationCapabilityService;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.ProcessEngineConfiguration;
import org.flowable.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 通过真实 Flowable 身份链接验证各审批人类型的访问、认领和审批闭环。
 * 业务组和角色只存在于业务目录中，刻意不注册 Flowable IDM 成员关系，
 * 防止原先只调用 taskCandidateUser 的实现被测试数据掩盖。
 */
class TaskAssignmentAccessFlowableIntegrationTest {

    private static ProcessEngine engine;
    private PersonResolverTaskAssignmentListener assignmentListener;
    private TaskActionService taskActionService;
    private ProcessTaskService processTaskService;
    private SysUserLookupPort identityDirectory;

    @BeforeAll
    static void startEngine() {
        ProcessEngineConfigurationImpl configuration =
                (ProcessEngineConfigurationImpl) ProcessEngineConfiguration
                        .createStandaloneInMemProcessEngineConfiguration();
        configuration.setJdbcUrl("jdbc:h2:mem:assignment_access_"
                + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        configuration.setDatabaseSchemaUpdate(ProcessEngineConfiguration.DB_SCHEMA_UPDATE_TRUE);
        configuration.setAsyncExecutorActivate(false);
        engine = configuration.buildProcessEngine();
    }

    @AfterAll
    static void closeEngine() {
        if (engine != null) {
            engine.close();
        }
    }

    @BeforeEach
    void setUp() {
        UserContext.setCurrentUser("alice-id", "alice");
        SysGroupMapper groupMapper = mock(SysGroupMapper.class);
        SysGroup group = new SysGroup();
        group.setId("review-group-id");
        group.setGroupCode("reviewers");
        group.setStatus("0");
        group.setDeleted(0);
        when(groupMapper.selectGroupsByUserId("alice-id")).thenReturn(List.of(group));
        SysRoleMapper roleMapper = mock(SysRoleMapper.class);
        SysRole role = new SysRole();
        role.setId("review-role-id");
        role.setRoleCode("reviewer");
        role.setStatus("0");
        role.setDeleted(0);
        when(roleMapper.selectRolesByUserId("alice-id")).thenReturn(List.of(role));
        identityDirectory = mock(SysUserLookupPort.class);
        when(identityDirectory.isEnabledUser("alice-id", "alice")).thenReturn(true);
        IdentityUser alice = new IdentityUser("alice-id", "alice", "Alice", null, null);
        when(identityDirectory.findUser("alice-id")).thenReturn(Optional.of(alice));
        when(identityDirectory.findUser("alice")).thenReturn(Optional.of(alice));

        ObjectMapper objectMapper = new ObjectMapper();
        PersonResolverRuntimeService resolverRuntime = mock(PersonResolverRuntimeService.class);
        when(resolverRuntime.supportsConfigured(anyString(), eq(PersonResolveUsage.ASSIGNEE)))
                .thenReturn(true);
        when(resolverRuntime.resolveUsernames(anyString(), any())).thenAnswer(call ->
                "relativeTwoHolders".equals(call.getArgument(0))
                        ? List.of("alice", "bob") : List.of("alice"));
        when(resolverRuntime.resolvePrincipalUsernames(any())).thenAnswer(call ->
                ((java.util.Collection<?>) call.getArgument(0)).contains(PersonPrincipal.user("bob"))
                        ? List.of("alice", "bob") : List.of("alice"));
        assignmentListener = new PersonResolverTaskAssignmentListener(
                mock(ProcessVersionHistoryMapper.class), engine.getRepositoryService(),
                engine.getRuntimeService(), engine.getTaskService(), resolverRuntime, objectMapper);
        engine.getRuntimeService().addEventListener(assignmentListener);

        processTaskService = mock(ProcessTaskService.class);
        taskActionService = new TaskActionService(new com.workflow.process.action.application.FlowActionOperationDispatcher(mock(com.workflow.process.action.application.FlowActionDispatcher.class), engine.getRuntimeService(), engine.getHistoryService()),
                engine.getTaskService(), engine.getRuntimeService(), engine.getHistoryService(),
                processTaskService, engine.getRepositoryService(),
                mock(ProcessOperationLogMapper.class), mock(SysUserService.class),
                mock(NodeFormSubmissionService.class),
                mock(EntityProcessStatePort.class), mock(ProcessCcService.class),
                mock(NextApproverOverrideService.class),
                new MultiInstanceOutcomeService(engine.getRuntimeService(), engine.getRepositoryService(),
                        engine.getTaskService(), objectMapper),
                mock(NodeOperationCapabilityService.class),
                new TaskIdentityAccessService(engine.getTaskService(), groupMapper, roleMapper, identityDirectory), org.mockito.Mockito.mock(com.workflow.process.instance.application.ProcessEntityVariableService.class));
    }

    @AfterEach
    void tearDown() {
        engine.getRuntimeService().removeEventListener(assignmentListener);
        UserContext.clear();
    }

    /** 每种普通审批人规则同时验证显式认领和审批时自动认领。 */
    @ParameterizedTest(name = "{0}; explicitClaim={1}")
    @MethodSource("assignmentModes")
    void assignmentCanBeAccessedClaimedAndApproved(AssignmentMode mode, boolean explicitClaim) {
        ProcessInstance instance = deployAndStart(mode.taskXml(), mode.sourceXml(), mode.variables());
        if (!mode.sourceXml().isEmpty()) {
            Task source = engine.getTaskService().createTaskQuery()
                    .processInstanceId(instance.getId()).taskDefinitionKey("source").singleResult();
            engine.getTaskService().complete(source.getId());
        }
        Task task = engine.getTaskService().createTaskQuery()
                .processInstanceId(instance.getId()).taskDefinitionKey("review").singleResult();
        assertNotNull(task);
        assertEquals(mode.assignee(), task.getAssignee());
        assertEquals(mode.candidateUsers(), candidateValues(task, false));
        assertEquals(mode.candidateGroups(), candidateValues(task, true));

        if (!mode.candidateGroups().isEmpty()) {
            // 复现关键前提：引擎 IDM 不认识业务组关系，但真实候选成员应能办理。
            assertEquals(0, engine.getTaskService().createTaskQuery()
                    .taskId(task.getId()).taskCandidateUser("alice").count());
            assertEquals(0, engine.getTaskService().createTaskQuery()
                    .taskId(task.getId()).taskCandidateUser("alice-id").count());
        }
        taskActionService.requireTaskAccess(task.getId());
        if (explicitClaim) {
            taskActionService.claimTask(task.getId());
            String expectedAssignee = mode.assignee() == null ? "alice" : mode.assignee();
            assertEquals(expectedAssignee, engine.getTaskService().createTaskQuery()
                    .taskId(task.getId()).singleResult().getAssignee());
        }
        taskActionService.completeTask(task.getId(), "alice", "approve", "同意", null, null);

        assertNull(engine.getTaskService().createTaskQuery().taskId(task.getId()).singleResult());
        assertNull(engine.getRuntimeService().createProcessInstanceQuery()
                .processInstanceId(instance.getId()).singleResult());
        verify(processTaskService).completeTask(task.getId(), "approve", "同意", null);
    }

    @Test
    void allEnabledUsersCanClaimOnlyWhileEligibleAndUnassigned() {
        String key = "shared_claim_review";
        String publishedXml = new ProcessBpmnPublishSanitizer(new ObjectMapper())
                .sanitize(processXml(key, allEnabledTask(), ""), key);
        engine.getRepositoryService().createDeployment().addString(key + ".bpmn20.xml", publishedXml).deploy();
        var instance = engine.getRuntimeService().startProcessInstanceByKey(key);
        var tasks = engine.getTaskService();
        Task task = tasks.createTaskQuery().processInstanceId(instance.getId()).singleResult();
        assertNull(task.getAssignee());
        assertEquals(Set.of(), candidateValues(task, false));
        assertEquals(Set.of(AllEnabledUserAssignment.CANDIDATE_GROUP), candidateValues(task, true));

        UserContext.setCurrentUser("new-id", "new-user");
        assertThrows(ForbiddenException.class, () -> taskActionService.requireTaskAccess(task.getId()));
        assertThrows(ForbiddenException.class, () -> taskActionService.claimTask(task.getId()));
        when(identityDirectory.isEnabledUser("new-id", "new-user")).thenReturn(true);
        taskActionService.claimTask(task.getId());
        assertEquals("new-user", tasks.createTaskQuery().taskId(task.getId()).singleResult().getAssignee());

        UserContext.setCurrentUser("alice-id", "alice");
        assertThrows(ForbiddenException.class, () -> taskActionService.requireTaskAccess(task.getId()));
        UserContext.setCurrentUser("new-id", "new-user");
        taskActionService.completeTask(task.getId(), "new-user", "approve", "同意", null, null);
        assertEquals(0, tasks.createTaskQuery().processInstanceId(instance.getId()).count());
    }

    @Test
    void publishesSharedSourceOnlyForClaimTasksWithRuntimeManagedCandidates() {
        var sanitizer = new ProcessBpmnPublishSanitizer(new ObjectMapper());
        String key = "shared_claim_validation";
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitize(
                processXml(key, allEnabledTask().replace("CLAIM", "COUNTERSIGN"), ""), key));
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitize(
                processXml(key, allEnabledTask().replace("CLAIM", "SEQUENTIAL"), ""), key));
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitize(
                processXml(key, task("flowable:candidateGroups=\"" + AllEnabledUserAssignment.CANDIDATE_GROUP + "\"", ""), ""), key));
    }

    private static String allEnabledTask() {
        return task("", """
                {"assignmentConfigVersion":2,"handlingMode":"CLAIM","assigneeType":"all_enabled_users"}
                """);
    }

    /** 会签各实例与或签首个实例都使用直接办理人权限，并保留引擎汇聚行为。 */
    @ParameterizedTest(name = "multi-instance decision={0}")
    @ValueSource(strings = {"countersign", "orsign"})
    void multiInstanceApproversCanCompleteTheirOwnTasks(String decision) {
        String completion = "orsign".equals(decision)
                ? "<bpmn:completionCondition>${nrOfCompletedInstances >= 1}</bpmn:completionCondition>"
                : "";
        String taskXml = """
                <bpmn:userTask id="review" name="多人审批" flowable:assignee="${participant}">
                  <bpmn:multiInstanceLoopCharacteristics isSequential="false"
                    flowable:collection="${participants}" flowable:elementVariable="participant">
                    %s
                  </bpmn:multiInstanceLoopCharacteristics>
                </bpmn:userTask>
                """.formatted(completion);
        ProcessInstance instance = deployAndStart(taskXml, "", Map.of("participants", List.of("alice", "bob")));
        Task alice = engine.getTaskService().createTaskQuery()
                .processInstanceId(instance.getId()).taskAssignee("alice").singleResult();
        taskActionService.requireTaskAccess(alice.getId());
        taskActionService.completeTask(alice.getId(), "alice", "approve", "同意", null, null);
        if ("countersign".equals(decision)) {
            Task bob = engine.getTaskService().createTaskQuery()
                    .processInstanceId(instance.getId()).taskAssignee("bob").singleResult();
            assertNotNull(bob);
            UserContext.setCurrentUser("bob-id", "bob");
            taskActionService.requireTaskAccess(bob.getId());
            taskActionService.completeTask(bob.getId(), "bob", "approve", "同意", null, null);
        }
        assertNull(engine.getRuntimeService().createProcessInstanceQuery()
                .processInstanceId(instance.getId()).singleResult());
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject"})
    void sequentialReviewUsesConfiguredOrderAndStopsOnRejection(String firstAction) {
        String taskXml = """
                <bpmn:userTask id="review" flowable:assignee="${participant}">
                  <bpmn:extensionElements><flowable:properties>
                    <flowable:property name="assigneeConfig" value="%s" />
                  </flowable:properties></bpmn:extensionElements>
                  <bpmn:multiInstanceLoopCharacteristics isSequential="true"
                      flowable:collection="${participants}" flowable:elementVariable="participant">
                    <bpmn:completionCondition>${_wf_mi_approved_count_review * 100 &gt;= nrOfInstances * 100
                        || (_wf_mi_approved_count_review + nrOfInstances - nrOfCompletedInstances) * 100 &lt; nrOfInstances * 100}</bpmn:completionCondition>
                  </bpmn:multiInstanceLoopCharacteristics>
                </bpmn:userTask>
                """.formatted(escape("""
                {"assignmentConfigVersion":2,"handlingMode":"SEQUENTIAL","assigneeType":"user",
                 "candidateUsers":"alice,bob","multiInstanceDecision":"countersign",
                 "multiInstanceCompletionRate":100,"multiInstanceNeedAllApprovers":false}
                """));
        ProcessInstance instance = deployAndStart(taskXml, "", Map.of(
                "participants", List.of("alice", "bob"), "_wf_mi_approved_count_review", 0));
        Task alice = engine.getTaskService().createTaskQuery()
                .processInstanceId(instance.getId()).singleResult();
        assertEquals("alice", alice.getAssignee());
        taskActionService.completeTask(alice.getId(), "alice", firstAction, "办理", null, null);
        if ("approve".equals(firstAction)) {
            Task bob = engine.getTaskService().createTaskQuery()
                    .processInstanceId(instance.getId()).singleResult();
            assertEquals("bob", bob.getAssignee());
            UserContext.setCurrentUser("bob-id", "bob");
            taskActionService.completeTask(bob.getId(), "bob", "approve", "同意", null, null);
        }
        assertEquals(0, engine.getTaskService().createTaskQuery().processInstanceId(instance.getId()).count());
        assertNull(engine.getRuntimeService().createProcessInstanceQuery()
                .processInstanceId(instance.getId()).singleResult());
    }

    /** 真实发布和运行路径应按接口顺序逐个派发，且重复用户只办理一次。 */
    @Test
    void sequentialReviewUsesResolverOrder() {
        ObjectMapper json = new ObjectMapper();
        PersonResolverProvider provider = mock(PersonResolverProvider.class);
        when(provider.descriptor()).thenReturn(new PersonResolverDescriptor(
                "orderedReviewers", "按业务顺序审批", "", 1, 1,
                Set.of(PersonResolveUsage.MULTI_INSTANCE), Map.of(), false));
        when(provider.resolve(any())).thenReturn(
                PersonResolveResult.users(List.of("bob", "alice", "bob", "zara")));
        ProcessCandidateMemberPort memberships = mock(ProcessCandidateMemberPort.class);
        when(memberships.users(any())).thenAnswer(call -> call.getArgument(0));
        PersonResolverRuntimeService resolver = new PersonResolverRuntimeService(
                List.of(provider), memberships, "orderedReviewers"::equals);
        SysUserMapper users = mock(SysUserMapper.class);
        List<String> expectedOrder = List.of("bob", "alice", "zara");
        for (String username : expectedOrder) {
            SysUser user = new SysUser();
            user.setUsername(username);
            user.setStatus(SysUser.Status.ENABLED.getValue());
            user.setDeleted(0);
            when(users.selectByUsername(username)).thenReturn(user);
        }
        String taskXml = """
                <bpmn:userTask id="review" flowable:assignee="${assignee}">
                  <bpmn:extensionElements><flowable:properties>
                    <flowable:property name="assigneeConfig" value="%s" />
                  </flowable:properties></bpmn:extensionElements>
                  <bpmn:multiInstanceLoopCharacteristics isSequential="true"
                      flowable:collection="${_wfMultiInstanceUsers_review}" flowable:elementVariable="assignee">
                    <bpmn:completionCondition>${_wf_mi_approved_count_review * 100 &gt;= nrOfInstances * 100
                        || (_wf_mi_approved_count_review + nrOfInstances - nrOfCompletedInstances) * 100 &lt; nrOfInstances * 100}</bpmn:completionCondition>
                  </bpmn:multiInstanceLoopCharacteristics>
                </bpmn:userTask>
                """.formatted(escape("""
                {"assignmentConfigVersion":2,"handlingMode":"SEQUENTIAL","assigneeType":"interface",
                 "resolverCode":"orderedReviewers","multiInstanceDecision":"countersign",
                 "multiInstanceCompletionRate":100,"multiInstanceNeedAllApprovers":false}
                """));
        var sanitizer = new ProcessBpmnPublishSanitizer(json);
        ReflectionTestUtils.setField(sanitizer, "personResolverRuntimeService", resolver);
        String processKey = "sequential_resolver_review";
        String publishedXml = sanitizer.sanitize(processXml(processKey, taskXml, ""), processKey);
        var repository = engine.getRepositoryService();
        var deployment = repository.createDeployment().addString(processKey + ".bpmn20.xml", publishedXml).deploy();
        var definition = repository.createProcessDefinitionQuery().deploymentId(deployment.getId()).singleResult();

        var listener = new MultiInstanceCollectionListener();
        ReflectionTestUtils.setField(listener, "repositoryService", repository);
        ReflectionTestUtils.setField(listener, "processVersionMapper", mock(ProcessVersionHistoryMapper.class));
        ReflectionTestUtils.setField(listener, "objectMapper", json);
        ReflectionTestUtils.setField(listener, "userMapper", users);
        ReflectionTestUtils.setField(listener, "personResolverRuntimeService", resolver);
        Map<String, Object> variables = new HashMap<>();
        listener.prepareVariables(definition.getId(), variables);
        assertEquals(expectedOrder, variables.get("_wfMultiInstanceUsers_review"));
        ProcessInstance instance = engine.getRuntimeService().startProcessInstanceById(definition.getId(), variables);
        for (String username : expectedOrder) {
            Task task = engine.getTaskService().createTaskQuery()
                    .processInstanceId(instance.getId()).singleResult();
            assertNotNull(task);
            assertEquals(username, task.getAssignee());
            UserContext.setCurrentUser(username + "-id", username);
            taskActionService.completeTask(task.getId(), username, "approve", "同意", null, null);
        }
        assertNull(engine.getRuntimeService().createProcessInstanceQuery()
                .processInstanceId(instance.getId()).singleResult());
    }

    private static Stream<Arguments> assignmentModes() {
        Stream.Builder<AssignmentMode> modes = Stream.builder();
        modes.add(staticMode("固定用户 username", "assignee", "alice", "alice"));
        modes.add(staticMode("固定用户 ID", "assignee", "alice-id", "alice-id"));
        modes.add(staticMode("固定候选 username", "candidateUsers", "alice", null));
        modes.add(staticMode("固定候选 ID", "candidateUsers", "alice-id", null));
        for (String group : List.of("reviewers", "review-group-id", "ROLE_reviewer", "ROLE_review-role-id")) {
            modes.add(staticMode("组或角色 " + group, "candidateGroups", group, null));
        }
        for (String resolver : List.of("customAssigneeResolver", "entityUserReferenceField", "relativeOrgPosition")) {
            for (String mode : List.of("DIRECT", "CANDIDATE")) {
                String config = "{\"assigneeType\":\"interface\",\"resolverCode\":\"" + resolver
                        + "\",\"assignmentMode\":\"" + mode + "\"}";
                modes.add(new AssignmentMode(resolver + " " + mode, task("", config), "", Map.of(),
                        "DIRECT".equals(mode) ? "alice" : null,
                        "CANDIDATE".equals(mode) ? Set.of("alice") : Set.of(), Set.of()));
            }
        }
        String source = """
                <bpmn:userTask id="source" name="源审批" flowable:candidateGroups="reviewers">
                  <bpmn:extensionElements><flowable:properties>
                    <flowable:property name="assigneeConfig" value="%s" />
                  </flowable:properties></bpmn:extensionElements>
                </bpmn:userTask>
                """.formatted(escape("{\"assigneeType\":\"group\",\"assigneeValue\":\"reviewers\"}"));
        modes.add(new AssignmentMode("引用用户组节点", task("", """
                {"assignmentConfigVersion":2,"assigneeType":"node_reference",
                "referencedNodeId":"source","assignmentMode":"CANDIDATE"}
                """), source, Map.of(), null, Set.of("alice"), Set.of()));
        modes.add(new AssignmentMode("抢占固定单人", task("flowable:candidateUsers=\"alice\"", """
                {"assignmentConfigVersion":2,"handlingMode":"CLAIM","assigneeType":"user","candidateUsers":"alice"}
                """), "", Map.of(), "alice", Set.of(), Set.of()));
        modes.add(new AssignmentMode("抢占固定多人", task("flowable:candidateUsers=\"alice,bob\"", """
                {"assignmentConfigVersion":2,"handlingMode":"CLAIM","assigneeType":"user","candidateUsers":"alice,bob"}
                """), "", Map.of(), null, Set.of("alice", "bob"), Set.of()));
        modes.add(new AssignmentMode("抢占全部启用用户", allEnabledTask(), "", Map.of(), null,
                Set.of(), Set.of(AllEnabledUserAssignment.CANDIDATE_GROUP)));
        modes.add(new AssignmentMode("抢占用户组仅一人", task("flowable:candidateGroups=\"reviewers\"", """
                {"assignmentConfigVersion":2,"handlingMode":"CLAIM","assigneeType":"group","assigneeValue":"reviewers"}
                """), "", Map.of(), "alice", Set.of(), Set.of()));
        modes.add(new AssignmentMode("抢占引用单人", task("", """
                {"assignmentConfigVersion":2,"handlingMode":"CLAIM","assigneeType":"node_reference","referencedNodeId":"source"}
                """), source, Map.of(), "alice", Set.of(), Set.of()));
        modes.add(new AssignmentMode("抢占动态多人", task("", """
                {"assignmentConfigVersion":2,"handlingMode":"CLAIM","assigneeType":"interface","resolverCode":"relativeTwoHolders"}
                """), "", Map.of(), null, Set.of("alice", "bob"), Set.of()));
        return modes.build().flatMap(mode -> Stream.of(Arguments.of(mode, true), Arguments.of(mode, false)));
    }

    private static AssignmentMode staticMode(String name, String attribute, String value, String assignee) {
        return new AssignmentMode(name,
                task("flowable:" + attribute + "=\"" + value + "\"", ""),
                "", Map.of(), assignee,
                "candidateUsers".equals(attribute) ? Set.of(value) : Set.of(),
                "candidateGroups".equals(attribute) ? Set.of(value) : Set.of());
    }

    private static String task(String attributes, String config) {
        String extensions = config.isEmpty() ? "" : """
                <bpmn:extensionElements><flowable:properties>
                  <flowable:property name="assigneeConfig" value="%s" />
                </flowable:properties></bpmn:extensionElements>
                """.formatted(escape(config));
        return "<bpmn:userTask id=\"review\" name=\"审批\" " + attributes + ">"
                + extensions + "</bpmn:userTask>";
    }

    private ProcessInstance deployAndStart(String taskXml, String sourceXml, Map<String, Object> variables) {
        String key = "assignment_access_" + UUID.randomUUID().toString().replace("-", "");
        engine.getRepositoryService().createDeployment()
                .addString(key + ".bpmn20.xml", processXml(key, taskXml, sourceXml)).deploy();
        return engine.getRuntimeService().startProcessInstanceByKey(key, variables);
    }

    private static String processXml(String key, String taskXml, String sourceXml) {
        String sourceFlow = sourceXml.isEmpty() ? "" : """
                <bpmn:sequenceFlow id="sourceToReview" sourceRef="source" targetRef="review" />
                """;
        return """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:flowable="http://flowable.org/bpmn" targetNamespace="http://workflow.test/process">
                  <bpmn:process id="%s" isExecutable="true">
                    <bpmn:startEvent id="start" />%s%s
                    <bpmn:endEvent id="end" />
                    <bpmn:sequenceFlow id="toReview" sourceRef="start" targetRef="%s" />%s
                    <bpmn:sequenceFlow id="toEnd" sourceRef="review" targetRef="end" />
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(key, sourceXml, taskXml, sourceXml.isEmpty() ? "review" : "source", sourceFlow);
    }

    private Set<String> candidateValues(Task task, boolean groups) {
        return engine.getTaskService().getIdentityLinksForTask(task.getId()).stream()
                .filter(link -> "candidate".equals(link.getType()))
                .map(groups ? IdentityLink::getGroupId : IdentityLink::getUserId)
                .filter(value -> value != null).collect(Collectors.toSet());
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;")
                .replace("<", "&lt;").replace(">", "&gt;");
    }

    private record AssignmentMode(String name, String taskXml, String sourceXml,
                                  Map<String, Object> variables, String assignee,
                                  Set<String> candidateUsers, Set<String> candidateGroups) {
        @Override
        public String toString() {
            return name;
        }
    }
}
