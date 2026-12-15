package com.workflow.process.task.application.nextapproval;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.authorization.role.infrastructure.persistence.mapper.SysRoleMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysUserGroupMapper;
import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserRoleMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.admin.organization.infrastructure.persistence.mapper.SysOrganizationMapper;
import com.workflow.admin.organization.infrastructure.persistence.record.SysOrganization;
import com.workflow.admin.security.context.UserContext;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.core.error.BusinessConflictException;
import com.workflow.port.system.SysOrganizationPort;
import com.workflow.process.assignment.application.PersonResolverRuntimeService;
import com.workflow.process.audit.infrastructure.persistence.mapper.ProcessOperationLogMapper;
import com.workflow.process.task.api.request.NextApproverOptionsRequest;
import com.workflow.process.task.api.request.NextApproverSelectionRequest;
import com.workflow.process.task.api.response.NextApprovalPreviewStatus;
import com.workflow.process.task.api.response.NextApproverCandidateDTO;
import com.workflow.process.task.application.nextapproval.model.NextApprovalResolution;
import com.workflow.process.task.application.nextapproval.model.NextApprovalTarget;
import com.workflow.process.task.application.nextapproval.model.NextApproverSelectionPolicy;
import com.workflow.process.task.application.nextapproval.model.NextApproverSelectionPolicy.Scope;
import com.workflow.process.task.application.nextapproval.model.NextApproverSelectionPolicy.ScopeType;
import com.workflow.process.task.application.nextapproval.model.RelativeOrganizationScope;
import com.workflow.process.task.application.nextapproval.model.RelativeOrganizationScope.Anchor;
import com.workflow.process.task.application.nextapproval.model.RelativeOrganizationScope.Lookup;
import com.workflow.process.task.application.nextapproval.model.RelativeOrganizationScope.Subject;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.flowable.bpmn.model.UserTask;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.runtime.ProcessInstanceQuery;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NextApproverRelativeOrganizationTest {
    private final NextApprovalRouteService routes = mock(NextApprovalRouteService.class);
    private final SysUserMapper users = mock(SysUserMapper.class);
    private final SysOrganizationMapper organizations = mock(SysOrganizationMapper.class);
    private final RuntimeService runtime = mock(RuntimeService.class);
    private final SysOrganizationPort directory = mock(SysOrganizationPort.class);
    private final NextApproverCandidateService candidates = new NextApproverCandidateService(
            routes, mock(PersonResolverRuntimeService.class), users, mock(SysRoleMapper.class),
            mock(SysUserRoleMapper.class), mock(SysGroupMapper.class), mock(SysUserGroupMapper.class), organizations);
    private final Task task = mock(Task.class);

    @BeforeEach
    void connectDirectory() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), SysUser.class);
        ReflectionTestUtils.setField(candidates, "runtimeService", runtime);
        ReflectionTestUtils.setField(candidates, "organizationDirectory", directory);
        when(task.getProcessInstanceId()).thenReturn("instance");
    }

    @Test
    void usesRealInitiatorAndNearestLevelIncludingAnchorAndEnabledDescendants() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class);
        ProcessInstance instance = mock(ProcessInstance.class);
        when(runtime.createProcessInstanceQuery()).thenReturn(query);
        when(query.processInstanceId("instance")).thenReturn(query);
        when(query.singleResult()).thenReturn(instance);
        when(instance.getStartUserId()).thenReturn("starter");
        user("starter", "division", "team");
        SysOrganization team = unit("team", "dept", "division", "TEAM");
        SysOrganization division = unit("division", "org", "root", "COMPANY");
        unit("root", "org", "0", "COMPANY");
        SysOrganization inactive = unit("inactive", "dept", "division", "TEAM");
        inactive.setStatus("1");
        when(directory.isOrganizationBusinessLevelEnabled("COMPANY")).thenReturn(true);
        when(organizations.selectAllChildrenByPath(division.getPath())).thenReturn(List.of(team, inactive));
        SysUser member = user("member", "division", "team");
        when(users.selectList(any())).thenAnswer(call -> {
            assertEquals(Set.of("division", "team"), memberUnitIds(call.getArgument(0)));
            return List.of(member);
        });
        NextApprovalTarget target = target("starter", scope(
                Subject.PROCESS_INITIATOR, Anchor.ORGANIZATION, Lookup.BUSINESS_LEVEL, "COMPANY", true));

        // 即使预览投影带有同名变量，也以引擎登记的真实发起人为准。
        var resolution = new NextApprovalResolution(task, NextApprovalPreviewStatus.READY, null, "route",
                List.of(target), Map.of("startUserId", "spoofed"));
        assertEquals(List.of(member), candidates.resolveAllowed(resolution, target, PersonResolveUsage.CANDIDATE));
    }

    @Test
    void missingRelativeAnchorCannotExpandScopeAndOtherRulesStillApply() {
        SysUser fixed = user("fixed", "company", null);
        Scope missingDepartment = scope(Subject.FIXED_USER, Anchor.DEPARTMENT, Lookup.SELF, "", false, "fixed");
        NextApprovalTarget target = target("fixed", missingDepartment);
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> candidates.resolveAllowed(null, target, PersonResolveUsage.CANDIDATE))
                .getMessage().contains("所属部门未设置或不可用"));

        NextApprovalTarget mixed = target("fixed", missingDepartment, new Scope(ScopeType.USER, List.of("fixed"), false));
        assertEquals(List.of(fixed), candidates.resolveAllowed(null, mixed, PersonResolveUsage.CANDIDATE));
    }

    @Test
    void selectionIsRejectedAfterTheOperatorsDepartmentChanges() {
        SysUser operator = user("operator", "company", "team-a");
        SysUser oldMember = user("old-member", "company", "team-a");
        SysUser newMember = user("new-member", "company", "team-b");
        user("default", "company", "team-b");
        unit("team-a", "dept", "area-a", "TEAM");
        unit("team-b", "dept", "area-b", "TEAM");
        unit("area-a", "dept", "company", "CENTER");
        unit("area-b", "dept", "company", "CENTER");
        when(users.selectList(any())).thenAnswer(call -> {
            Set<String> ids = memberUnitIds(call.getArgument(0));
            if (ids.equals(Set.of("area-a"))) return List.of(oldMember);
            assertEquals(Set.of("area-b"), ids);
            return List.of(newMember);
        });
        when(users.selectCandidatePage(any(Page.class), eq(false), anyCollection(), anyCollection(),
                anyCollection(), anyCollection(), anyCollection(), any())).thenAnswer(call -> {
            Page<SysUser> requested = call.getArgument(0);
            Set<String> ids = new java.util.HashSet<>(call.getArgument(6));
            Page<SysUser> page = new Page<>(requested.getCurrent(), requested.getSize(), true);
            page.setTotal(1L);
            page.setRecords(List.of(ids.equals(Set.of("area-a")) ? oldMember : newMember));
            return page;
        });
        NextApprovalTarget target = target("default", scope(
                Subject.APPROVAL_OPERATOR, Anchor.DEPARTMENT, Lookup.PARENT, "", false));
        var resolution = new NextApprovalResolution(task, NextApprovalPreviewStatus.READY, null, "route",
                List.of(target), Map.of());
        when(routes.resolve(eq("source"), any())).thenReturn(resolution);
        when(routes.resolve(eq(task), any(), eq(false))).thenReturn(resolution);
        NextApproverOptionsRequest request = new NextApproverOptionsRequest();
        request.setScopeKey("route");
        request.setTargetNodeId("review");
        UserContext.setCurrentUser("operator-id", "operator");
        try {
            assertEquals(List.of("old-member"), candidates.options("source", request).getRecords().stream()
                    .map(NextApproverCandidateDTO::getUsername).toList());
        } finally {
            UserContext.clear();
        }

        operator.setDeptId("team-b");
        NextApproverSelectionRequest selection = new NextApproverSelectionRequest();
        selection.setNodeId("review");
        selection.setUserKeys(List.of("old-member"));
        NextApproverOverrideService overrides = new NextApproverOverrideService(
                runtime, routes, candidates, mock(ProcessOperationLogMapper.class), mock(SysUserService.class), new ObjectMapper());
        assertTrue(assertThrows(BusinessConflictException.class, () -> overrides.validateAndStage(
                task, "approve", "", "", "route", List.of(selection), false, "operator"))
                .getMessage().contains("不在允许范围内"));
    }

    private static Set<String> memberUnitIds(AbstractWrapper<?, ?, ?> query) {
        query.getSqlSegment();
        var ids = new java.util.HashSet<>(query.getParamNameValuePairs().values());
        ids.removeAll(Set.of(0, "0"));
        return ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.toSet());
    }

    private SysUser user(String username, String organizationId, String departmentId) {
        SysUser user = new SysUser();
        user.setId(username + "-id");
        user.setUsername(username);
        user.setStatus(SysUser.Status.ENABLED.getValue());
        user.setDeleted(0);
        user.setOrgId(organizationId);
        user.setDeptId(departmentId);
        when(users.selectByUsername(username)).thenReturn(user);
        return user;
    }

    private SysOrganization unit(String id, String type, String parent, String level) {
        SysOrganization unit = new SysOrganization();
        unit.setId(id);
        unit.setType(type);
        unit.setParentId(parent);
        unit.setBusinessLevelCode(level);
        unit.setStatus("0");
        unit.setPath("/" + id + "/");
        when(organizations.selectById(id)).thenReturn(unit);
        return unit;
    }

    private Scope scope(Subject subject, Anchor anchor, Lookup lookup, String level, boolean children, String... values) {
        return new Scope(ScopeType.RELATIVE_ORGANIZATION, List.of(values), children,
                new RelativeOrganizationScope(subject, anchor, lookup, level));
    }

    private NextApprovalTarget target(String defaultUser, Scope... rules) {
        UserTask target = new UserTask();
        target.setId("review");
        target.setAssignee(defaultUser);
        var policy = new NextApproverSelectionPolicy(true, 1, true, true, "DIRECT", false,
                NextApproverSelectionPolicy.SourceType.SCOPE, List.of(rules), null, Map.of(), "target");
        return new NextApprovalTarget(target, Map.of(), policy);
    }
}
