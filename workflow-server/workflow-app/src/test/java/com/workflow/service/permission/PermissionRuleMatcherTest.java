package com.workflow.service.permission;

import com.workflow.contracts.entity.permission.spi.EntityDataPermissionMatchProvider;
import com.workflow.entity.permission.application.PermissionRuleMatcher;
import com.workflow.entity.permission.application.PermissionSqlFragmentCompiler;

import com.workflow.contracts.entity.permission.model.PermissionMatchConfig;
import com.workflow.admin.organization.infrastructure.persistence.record.SysOrganization;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.admin.organization.infrastructure.persistence.mapper.SysOrganizationMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysUserGroupMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupTagMapper;
import org.junit.jupiter.api.Test;
import com.workflow.entity.data.infrastructure.persistence.mapper.PermissionSqlEvaluationMapper;
import com.workflow.core.database.mybatis.ParameterizedSql;
import static org.mockito.ArgumentMatchers.*;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 权限规则匹配器测试。
 *
 * <p>被测对象：{@link PermissionRuleMatcher}，覆盖角色、用户组、子部门路径、组织子树匹配、
 * 嵌套条件组求值、自定义作用域提供者委托、移除的表达式作用域拒绝等场景。
 */
class PermissionRuleMatcherTest {

    private final SysOrganizationMapper orgMapper = mock(SysOrganizationMapper.class);
    private final SysUserGroupMapper userGroupMapper = mock(SysUserGroupMapper.class);

    @Test
    void matchesSpecifiedUserByUsernameOrId() {
        PermissionRuleMatcher matcher = matcher();
        SysUser user = new SysUser();
        user.setId("2038628006255251457");
        user.setUsername("lisi");

        assertTrue(matcher.matches(
                match("OR", condition("USER", List.of("lisi"), "ANY", false)),
                user));
        assertTrue(matcher.matches(
                match("OR", condition("USER", List.of("2038628006255251457"), "ANY", false)),
                user));
        assertFalse(matcher.matches(
                match("OR", condition("USER", List.of("zhangsan"), "ANY", false)),
                user));
    }

    /** 测试匹配任意角色：验证用户含目标角色时匹配为真 */
    @Test
    void matchesAnyRole() {
        PermissionRuleMatcher matcher = matcher();
        SysUser user = new SysUser();
        user.setRoleIds(List.of("role-a", "role-b"));
        PermissionMatchConfig match = match("OR", condition("ROLE", List.of("role-b"), "ANY", false));

        assertTrue(matcher.matches(match, user));
    }

    /** 测试匹配用户组：验证用户属于目标用户组时匹配为真 */
    @Test
    void matchesUserGroup() {
        PermissionRuleMatcher matcher = matcher();
        SysUser user = new SysUser();
        user.setId("u1");
        when(userGroupMapper.selectGroupIdsByUserId("u1")).thenReturn(List.of("group-a", "group-b"));
        PermissionMatchConfig match = match("OR", condition("GROUP", List.of("group-b"), "ANY", false));

        assertTrue(matcher.matches(match, user));
    }

    @Test
    void filtersMembersWithinEachGroupBeforeApplyingAnyOrAll() {
        var tagMapper = mock(SysGroupTagMapper.class);
        var matcher = new PermissionRuleMatcher(orgMapper, userGroupMapper, List.of(), null, tagMapper);
        var user = new SysUser();
        user.setId("u1");
        var tagged = new SysGroupTagMapper.GroupMembershipTagRow();
        tagged.setGroupId("group-a");
        tagged.setTagId("review");
        var untagged = new SysGroupTagMapper.GroupMembershipTagRow();
        untagged.setGroupId("group-b");
        when(tagMapper.selectMembershipTagsByUserId("u1")).thenReturn(List.of(tagged, untagged));

        var condition = condition("GROUP", List.of("group-a", "group-b"), "ALL", false);
        condition.setGroupTags(Map.of("group-a", List.of("audit", "review")));
        var config = match("OR", condition);
        when(tagMapper.selectCount(any())).thenReturn(2L);
        matcher.validate(config);
        assertTrue(matcher.matches(config, user));

        condition.setGroupTags(Map.of("group-a", List.of("deleted"), "group-b", List.of()));
        assertFalse(matcher.matches(config, user));
        condition.setOperator("ANY");
        assertTrue(matcher.matches(config, user));

        condition.setGroupTags(Map.of("group-a", List.of("deleted"), "group-b", List.of("review")));
        assertFalse(matcher.matches(config, user));
        assertThrows(IllegalArgumentException.class, () -> matcher.validate(config));
        condition.setGroupTags(Map.of("unselected", List.of("review")));
        assertThrows(IllegalArgumentException.class, () -> matcher.validate(config));
    }

    /** 测试按路径匹配子部门：验证用户部门路径包含目标父部门时匹配为真 */
    @Test
    void matchesSubDepartmentByPath() {
        PermissionRuleMatcher matcher = matcher();
        SysUser user = new SysUser();
        user.setDeptId("dept-child");
        SysOrganization org = new SysOrganization();
        org.setPath("/root/dept-parent/dept-child/");
        when(orgMapper.selectById("dept-child")).thenReturn(org);
        PermissionMatchConfig match = match("OR", condition("DEPT", List.of("dept-parent"), "ANY", true));

        assertTrue(matcher.matches(match, user));
    }

    /** 测试匹配组织子树：验证用户组织路径包含目标父组织时匹配为真 */
    @Test
    void matchesOrganizationSubtree() {
        PermissionRuleMatcher matcher = matcher();
        SysUser user = new SysUser();
        user.setOrgId("org-child");
        SysOrganization org = new SysOrganization();
        org.setPath("/root/org-parent/org-child/");
        when(orgMapper.selectById("org-child")).thenReturn(org);
        PermissionMatchConfig match = match("OR", condition("ORG", List.of("org-parent"), "ANY", true));

        assertTrue(matcher.matches(match, user));
    }

    /** 测试求值嵌套条件组：验证 AND/OR 嵌套结构按预期求值为真 */
    @Test
    void evaluatesNestedConditionGroups() {
        PermissionRuleMatcher matcher = matcher();
        SysUser user = new SysUser();
        user.setId("u1");
        user.setRoleIds(List.of("role-a"));

        PermissionMatchConfig.MatchNodeDTO root = group("AND",
                leaf(condition("USER", List.of("u1"), "ANY", false)),
                group("OR",
                        leaf(condition("ROLE", List.of("role-a"), "ANY", false)),
                        leaf(condition("ROLE", List.of("role-b"), "ANY", false))));
        PermissionMatchConfig config = new PermissionMatchConfig();
        config.setRoot(root);

        assertTrue(matcher.matches(config, user));
    }

    /** 测试自定义作用域委托给提供者：验证自定义类型经提供者匹配为真 */
    @Test
    void delegatesCustomScopeToProvider() {
        EntityDataPermissionMatchProvider provider = new EntityDataPermissionMatchProvider() {
            @Override
            public String getScopeType() {
                return "CRM:CUSTOMER_MANAGER";
            }

            @Override
            public boolean matches(PermissionMatchConfig.MatchConditionDTO condition, com.workflow.port.system.model.identity.IdentityUser user) {
                return "u1".equals(user.id());
            }
        };
        PermissionRuleMatcher matcher = new PermissionRuleMatcher(
                orgMapper,
                userGroupMapper,
                List.of(provider));
        SysUser user = new SysUser();
        user.setId("u1");
        PermissionMatchConfig match = match(
                "OR",
                condition("CRM:CUSTOMER_MANAGER", List.of(), "ANY", false));

        assertTrue(matcher.matches(match, user));
    }

    @Test
    void matchesControlledSqlAudience() {
        PermissionSqlEvaluationMapper businessMapper = mock(PermissionSqlEvaluationMapper.class);
        when(businessMapper.evaluateUserPredicate(any())).thenReturn(1);
        PermissionSqlFragmentCompiler compiler =
                new PermissionSqlFragmentCompiler(businessMapper, null, com.workflow.integration.database.api.query.DatabaseQueryDialects.forDatabaseId("MYSQL"));
        PermissionRuleMatcher matcher = new PermissionRuleMatcher(
                orgMapper, userGroupMapper, List.of(), compiler);
        SysUser user = new SysUser();
        user.setId("u1");
        PermissionMatchConfig.MatchConditionDTO condition =
                condition("SQL", List.of(), "ANY", false);
        condition.setSql("#{userId} = 'u1'");

        matcher.validate(match("OR", condition));
        assertTrue(matcher.matches(match("OR", condition), user));
    }

    @Test
    void rejectsAudienceSqlThatUsesMainAlias() {
        PermissionSqlFragmentCompiler compiler =
                new PermissionSqlFragmentCompiler(mock(PermissionSqlEvaluationMapper.class), null, com.workflow.integration.database.api.query.DatabaseQueryDialects.forDatabaseId("MYSQL"));
        PermissionRuleMatcher matcher = new PermissionRuleMatcher(
                orgMapper, userGroupMapper, List.of(), compiler);
        PermissionMatchConfig.MatchConditionDTO condition =
                condition("SQL", List.of(), "ANY", false);
        condition.setSql("biz.create_by = #{userId}");

        assertThrows(IllegalArgumentException.class, () -> matcher.validate(match("OR", condition)));
    }

    /** 测试拒绝已移除的表达式作用域：验证 EXPRESSION 类型匹配为假 */
    @Test
    void rejectsRemovedExpressionScope() {
        PermissionRuleMatcher matcher = matcher();
        SysUser user = new SysUser();
        user.setId("u1");
        PermissionMatchConfig match = match(
                "OR",
                condition("EXPRESSION", List.of(), "ANY", false));

        assertFalse(matcher.matches(match, user));
    }

    /** 构造无扩展提供者的匹配器 */
    private PermissionRuleMatcher matcher() {
        return new PermissionRuleMatcher(orgMapper, userGroupMapper, List.of());
    }

    /** 构造指定逻辑与条件列表的匹配配置 */
    private PermissionMatchConfig match(
            String logic,
            PermissionMatchConfig.MatchConditionDTO... conditions) {
        PermissionMatchConfig match = new PermissionMatchConfig();
        match.setLogic(logic);
        match.setConditions(List.of(conditions));
        return match;
    }

    /** 构造匹配条件（作用域类型、目标 ID、操作符、是否含子部门） */
    private PermissionMatchConfig.MatchConditionDTO condition(
            String scopeType,
            List<String> targetIds,
            String operator,
            boolean includeSubDept) {
        PermissionMatchConfig.MatchConditionDTO condition = new PermissionMatchConfig.MatchConditionDTO();
        condition.setScopeType(scopeType);
        condition.setTargetIds(targetIds);
        condition.setOperator(operator);
        condition.setIncludeSubDept(includeSubDept);
        return condition;
    }

    /** 构造逻辑分组节点（AND/OR），含子节点 */
    private PermissionMatchConfig.MatchNodeDTO group(
            String logic,
            PermissionMatchConfig.MatchNodeDTO... children) {
        PermissionMatchConfig.MatchNodeDTO node = new PermissionMatchConfig.MatchNodeDTO();
        node.setType("GROUP");
        node.setLogic(logic);
        node.setChildren(List.of(children));
        return node;
    }

    /** 构造包装单个条件的叶子节点 */
    private PermissionMatchConfig.MatchNodeDTO leaf(PermissionMatchConfig.MatchConditionDTO condition) {
        PermissionMatchConfig.MatchNodeDTO node = new PermissionMatchConfig.MatchNodeDTO();
        node.setType("CONDITION");
        node.setCondition(condition);
        return node;
    }
}
