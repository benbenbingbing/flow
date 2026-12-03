package com.workflow.entity.definition.application;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.workflow.admin.authorization.application.PermissionUtil;
import com.workflow.admin.authorization.menu.infrastructure.persistence.mapper.SysMenuMapper;
import com.workflow.admin.authorization.role.infrastructure.persistence.mapper.SysRoleMenuMapper;
import com.workflow.admin.authorization.role.infrastructure.persistence.mapper.SysRoleMapper;
import com.workflow.admin.dictionary.infrastructure.persistence.mapper.SysDictItemMapper;
import com.workflow.admin.dictionary.infrastructure.persistence.mapper.SysDictMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserRoleMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.admin.organization.infrastructure.persistence.mapper.SysOrganizationMapper;
import com.workflow.admin.organization.infrastructure.persistence.record.SysOrganization;
import com.workflow.admin.security.context.UserContext;
import com.workflow.core.error.ForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SystemEntityServiceTest {

    private final SysUserMapper userMapper = mock(SysUserMapper.class);
    private final SysOrganizationMapper organizationMapper =
            mock(SysOrganizationMapper.class);
    private final SysRoleMapper roleMapper = mock(SysRoleMapper.class);
    private final SysGroupMapper groupMapper = mock(SysGroupMapper.class);
    private final SysMenuMapper menuMapper = mock(SysMenuMapper.class);
    private final SysDictMapper dictMapper = mock(SysDictMapper.class);
    private final SysDictItemMapper dictItemMapper =
            mock(SysDictItemMapper.class);
    private final SystemEntityService service = new SystemEntityService(
            userMapper,
            organizationMapper,
            roleMapper,
            groupMapper,
            menuMapper,
            dictMapper,
            dictItemMapper);

    @BeforeEach
    void setUpPermissionContext() {
        new PermissionUtil(
                mock(SysUserRoleMapper.class),
                mock(SysRoleMenuMapper.class),
                menuMapper).init();
        UserContext.setCurrentUser("test-user", "tester");
        when(menuMapper.selectPermsByUserId("test-user"))
                .thenReturn(Set.of("*"));
    }

    @AfterEach
    void clearPermissionContext() {
        UserContext.clear();
    }

    @Test
    void selectsUsersByUsernameAndKeepsRequestedOrder() {
        SysUser admin = user("user-1", "admin", "管理员");
        SysUser reviewer = user("user-2", "reviewer", "审批人");
        when(userMapper.selectList(any())).thenReturn(
                List.of(reviewer, admin));

        List<Map<String, Object>> result = service.selectBatch(
                "USER",
                List.of("admin", "reviewer"),
                "code");

        assertEquals(
                List.of("admin", "reviewer"),
                result.stream().map(item -> item.get("code")).toList());
        assertEquals(
                List.of("管理员", "审批人"),
                result.stream().map(item -> item.get("name")).toList());
    }

    @Test
    void runtimeUserPageIncludesOrganizationAndDepartmentNames() {
        grantPermissions("entity:ZDWREQ:list");
        SysUser assigned = user("user-1", "assigned", "研发人员");
        assigned.setOrgId("org-1");
        assigned.setDeptId("dept-1");
        SysUser partiallyAssigned = user("user-2", "partial", "待分配人员");
        partiallyAssigned.setOrgId("org-1");
        SysUser missingDepartment = user("user-3", "missing", "历史用户");
        missingDepartment.setDeptId("deleted-dept");
        Page<SysUser> page = new Page<>(1, 10, 12);
        page.setRecords(List.of(assigned, partiallyAssigned, missingDepartment));
        when(userMapper.selectPage(any(), any())).thenReturn(page);
        Set<String> unitIds = Set.of("org-1", "dept-1", "deleted-dept");
        when(organizationMapper.selectByIds(unitIds)).thenReturn(List.of(
                department("dept-1", "RD", "研发部"),
                department("org-1", "HQ", "总部")));

        Map<String, Object> result = service.selectList("USER", null, 1, 10);
        List<?> records = (List<?>) result.get("records");
        Map<?, ?> assignedRecord = (Map<?, ?>) records.get(0);
        Map<?, ?> partialRecord = (Map<?, ?>) records.get(1);
        Map<?, ?> missingRecord = (Map<?, ?>) records.get(2);

        assertEquals(12L, result.get("total"));
        assertEquals("总部", assignedRecord.get("orgName"));
        assertEquals("研发部", assignedRecord.get("deptName"));
        assertEquals("总部", partialRecord.get("orgName"));
        assertNull(partialRecord.get("deptName"));
        assertNull(missingRecord.get("orgName"));
        assertNull(missingRecord.get("deptName"));
        verify(organizationMapper).selectByIds(unitIds);
    }

    @Test
    void runtimeDeptBatchDoesNotRequireOrganizationAdminPermission() {
        grantPermissions("entity:ZDWREQ:list");
        SysOrganization dept = department("2", "RD", "研发部");
        when(organizationMapper.selectList(any())).thenReturn(List.of(dept));

        List<Map<String, Object>> result = service.selectBatch(
                "DEPT",
                List.of("2"),
                "id");

        assertEquals(1, result.size());
        assertEquals("2", result.get(0).get("id"));
        assertEquals("研发部", result.get(0).get("name"));
        assertEquals("RD", result.get(0).get("code"));
    }

    @Test
    void menuBatchStillRequiresMenuAdminPermission() {
        grantPermissions("entity:ZDWREQ:list");

        ForbiddenException error = assertThrows(
                ForbiddenException.class,
                () -> service.selectBatch("MENU", List.of("1"), "id"));
        assertEquals(
                "没有权限查看系统引用数据: system:menu:view",
                error.getMessage());
    }

    private void grantPermissions(String... permissions) {
        when(menuMapper.selectPermsByUserId("test-user"))
                .thenReturn(Set.of(permissions));
    }

    private SysOrganization department(String id, String code, String name) {
        SysOrganization dept = new SysOrganization();
        dept.setId(id);
        dept.setOrgCode(code);
        dept.setOrgName(name);
        dept.setStatus("0");
        return dept;
    }

    private SysUser user(String id, String username, String nickname) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setUsername(username);
        user.setNickname(nickname);
        user.setStatus("0");
        return user;
    }
}
