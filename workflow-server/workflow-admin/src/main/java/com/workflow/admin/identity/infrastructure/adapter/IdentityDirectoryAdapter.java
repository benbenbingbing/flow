package com.workflow.admin.identity.infrastructure.adapter;

import com.workflow.port.system.SysGroupPort;
import com.workflow.port.system.SysUserHandoverPort;
import com.workflow.port.system.SysUserLookupPort;
import com.workflow.port.system.model.identity.IdentityGroup;
import com.workflow.port.system.model.identity.IdentityHandoverUser;
import com.workflow.port.system.model.identity.IdentityUser;
import com.workflow.admin.identity.group.infrastructure.persistence.record.SysGroup;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.identity.user.application.SysUserService;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 基于系统用户服务实现统一身份目录查询。
 */
@Component
@RequiredArgsConstructor
public class IdentityDirectoryAdapter implements SysUserLookupPort, SysUserHandoverPort, SysGroupPort {

    private final SysUserService userService;
    private final SysGroupMapper groupMapper;
    private final SysUserMapper userMapper;

    /**
     * 查询用户；查询结果供调用方展示或继续处理。
     *
     * @param idOrUsername ID或用户名，后续用于查询用户时匹配或展示
     * @return 匹配的用户；未找到时为空
     */
    @Override
    public Optional<IdentityUser> findUser(String idOrUsername) {
        if (!StringUtils.hasText(idOrUsername)) {
            return Optional.empty();
        }
        SysUser user = userService.getByUsername(idOrUsername);
        if (user == null) {
            user = userService.getById(idOrUsername);
        }
        return Optional.ofNullable(user).map(this::toIdentityUser);
    }

    @Override
    public boolean isEnabledUser(String id, String username) {
        if (!StringUtils.hasText(id) && !StringUtils.hasText(username)) return false;
        SysUser user = StringUtils.hasText(id) ? userMapper.selectById(id) : userMapper.selectByUsername(username);
        return user != null && Integer.valueOf(0).equals(user.getDeleted())
                && SysUser.Status.ENABLED.getValue().equals(user.getStatus());
    }

    /** 交接来源包含历史账号，不能复用普通目录的逻辑删除过滤或用户名回退。 */
    @Override
    public Optional<IdentityHandoverUser> findHandoverUser(String id) {
        return StringUtils.hasText(id)
                ? Optional.ofNullable(userMapper.selectHandoverUser(id)).map(this::toHandoverUser)
                : Optional.empty();
    }

    /** 数据库分页查询交接候选人，空关键字可列出来源，目标查询必须显式过滤正常状态。 */
    @Override
    public com.workflow.port.system.model.identity.IdentityHandoverUserPage searchHandoverUsers(
            String keyword, boolean targetOnly, String excludeUserId, long pageNum, long pageSize) {
        String normalizedKeyword = StringUtils.hasText(keyword) ? keyword.trim() : null;
        String normalizedExclude = StringUtils.hasText(excludeUserId) ? excludeUserId.trim() : null;
        long safePageNum = Math.max(1L, pageNum);
        long safePageSize = Math.max(1L, Math.min(100L, pageSize));
        Page<SysUser> page = userMapper.selectHandoverUsers(
                new Page<>(safePageNum, safePageSize, true), normalizedKeyword, targetOnly, normalizedExclude);
        return new com.workflow.port.system.model.identity.IdentityHandoverUserPage(
                page.getRecords().stream().map(this::toHandoverUser).toList(),
                page.getTotal(),
                safePageNum,
                safePageSize);
    }

    /** 必须加入调用方交接事务，避免查询返回后立即释放锁而失去并发状态校验保障。 */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<IdentityHandoverUser> lockHandoverUser(String id) {
        return StringUtils.hasText(id)
                ? Optional.ofNullable(userMapper.selectHandoverUserForUpdate(id)).map(this::toHandoverUser)
                : Optional.empty();
    }

    private IdentityHandoverUser toHandoverUser(SysUser user) {
        // 非零删除值一律按已删除处理；不把异常历史值误判为可接收任务的账号。
        return new IdentityHandoverUser(user.getId(), user.getUsername(), user.getNickname(),
                user.getStatus(), user.getDeleted() == null || user.getDeleted() != 0);
    }

    /**
     * 查询分组；查询结果供调用方展示或继续处理。
     *
     * @param idOrCode ID或编码，后续用于查询分组时定位或关联目标
     * @return 匹配的分组；未找到时为空
     */
    @Override
    public Optional<IdentityGroup> findGroup(String idOrCode) {
        if (!StringUtils.hasText(idOrCode)) {
            return Optional.empty();
        }
        SysGroup group = groupMapper.selectByGroupCode(idOrCode);
        if (group == null) {
            group = groupMapper.selectById(idOrCode);
        }
        return Optional.ofNullable(group)
                .map(value -> new IdentityGroup(
                        value.getId(),
                        value.getGroupCode(),
                        value.getGroupName()));
    }

    /**
     * 查询分组用户集合；查询结果供调用方展示或继续处理。
     *
     * @param idOrCode ID或编码，后续用于查询分组用户集合时定位或关联目标
     * @return 身份用户集合，供调用方遍历或展示
     */
    public List<IdentityUser> findGroupUsers(String idOrCode) {
        return findGroup(idOrCode)
                .map(group -> {
                    List<SysUser> users = groupMapper.selectGroupUsers(group.id());
                    return users == null
                            ? List.<IdentityUser>of()
                            : users.stream().map(this::toIdentityUser).toList();
                })
                .orElseGet(List::of);
    }

    /**
     * 读取用户可见名称，供页面和操作日志展示。
     *
     * @param idOrUsername ID或用户名，后续用于读取展示名称时匹配或展示
     * @return 读取后的展示名称文本，供调用方比较或展示
     */
    @Override
    public String getDisplayName(String idOrUsername) {
        return userService.getDisplayName(idOrUsername);
    }

    /**
     * 读取展示名称集合；查询结果供调用方展示或继续处理。
     *
     * @param idsOrUsernames ID 集合或{@code usernames}，供本方法读取展示名称集合时使用
     * @return 读取后的展示名称集合文本，供调用方比较或展示
     */
    @Override
    public String getDisplayNames(Collection<String> idsOrUsernames) {
        return idsOrUsernames == null
                ? ""
                : userService.getDisplayNames(idsOrUsernames.stream().toList());
    }

    /**
     * 转换为身份用户；输出作为后续校验或处理的输入。
     *
     * @param user 目标用户信息，后续用于权限计算或业务规则判断
     * @return 转换为后的身份用户结果，供调用方继续处理
     */
    private IdentityUser toIdentityUser(SysUser user) {
        return new IdentityUser(
                user.getId(),
                user.getUsername(),
                user.getNickname(),
                user.getOrgId(),
                user.getDeptId());
    }
}
