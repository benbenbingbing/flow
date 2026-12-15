package com.workflow.admin.identity.user.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 验证下一审批人候选分页 SQL 把允许范围与关键字都放在数据库执行。 */
class SysUserCandidateQuerySqlContractTest {
    private final MybatisConfiguration configuration = configuration();

    @Test
    void allUsersAndKeywordFilterAreAppliedInDatabaseWithStableOrder() {
        String sql = sql(Map.of(
                "all", true,
                "keywordPattern", "%alice%"));
        assertTrue(sql.contains("u.deleted = 0 and u.status = '0'"));
        assertFalse(sql.contains("sys_user_role"));
        assertFalse(sql.contains("sys_user_group"));
        assertTrue(sql.contains("lower(u.username) like ? escape '!'"));
        assertTrue(sql.contains("trim(u.nickname) = ''"));
        assertTrue(sql.endsWith("order by u.username asc, u.id asc"));
    }

    @Test
    void scopedAllowListUsesOrGroupsAndEscapingKeyword() {
        String sql = sql(Map.of(
                "all", false,
                "userKeys", List.of("alice", "user-1"),
                "roleIds", List.of("role-1"),
                "groupIds", List.of("group-1"),
                "usernames", List.of("bob"),
                "orgIds", List.of("dept-1"),
                "keywordPattern", "%a!_b%"));
        assertTrue(sql.contains("u.username in (?,?)"));
        assertTrue(sql.contains("sys_user_role"));
        assertTrue(sql.contains("sys_user_group"));
        assertTrue(sql.contains("u.username in (?)"));
        assertTrue(sql.contains("u.org_id in (?)"));
        assertTrue(sql.contains("u.dept_id in (?)"));
        assertFalse(sql.contains("and ()"));
    }

    private String sql(Map<String, Object> arguments) {
        return configuration.getMappedStatement(SysUserMapper.class.getName() + ".selectCandidatePage")
                .getBoundSql(arguments).getSql().toLowerCase().replaceAll("\\s+", " ").trim();
    }

    private static MybatisConfiguration configuration() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        GlobalConfigUtils.setGlobalConfig(configuration, new GlobalConfig()
                .setDbConfig(new GlobalConfig.DbConfig().setLogicDeleteField("deleted")));
        configuration.addMapper(SysUserMapper.class);
        return configuration;
    }
}
