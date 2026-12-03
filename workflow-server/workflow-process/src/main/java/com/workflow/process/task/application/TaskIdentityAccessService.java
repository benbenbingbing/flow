package com.workflow.process.task.application;

import com.workflow.admin.authorization.role.infrastructure.persistence.mapper.SysRoleMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.security.context.UserContext;
import com.workflow.port.system.model.identity.IdentityUser;
import com.workflow.port.system.SysUserLookupPort;
import com.workflow.process.assignment.domain.AllEnabledUserAssignment;
import com.workflow.core.error.ForbiddenException;
import lombok.RequiredArgsConstructor;
import org.flowable.engine.TaskService;
import org.flowable.identitylink.api.IdentityLinkType;
import org.flowable.task.api.Task;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.Set;

/**
 * 统一任务办理身份校验。Flowable 保存任务候选身份，业务目录保存用户组和角色成员关系；
 * 不能依赖 Flowable IDM 的成员查询，否则业务组成员能看到待办却无法认领。
 */
@Service
@RequiredArgsConstructor
public class TaskIdentityAccessService {

    private final TaskService taskService;
    private final SysGroupMapper groupMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserLookupPort identityDirectoryPort;

    /**
     * 校验当前登录人能否查看、认领或办理运行中的任务，不执行认领或其他写操作。
     * 已分配任务仅允许实际办理人；未分配任务允许候选用户或当前有效组/角色成员。
     *
     * @param task 已从引擎查询到的当前任务
     * @throws ForbiddenException 未登录、任务属于他人或当前用户不在候选范围时抛出
     */
    public void requireCurrentUserAccess(Task task) {
        String userId = UserContext.getUserId();
        String username = UserContext.getUsername();
        if (!StringUtils.hasText(userId) && !StringUtils.hasText(username)) {
            throw new ForbiddenException("用户未登录");
        }
        if (StringUtils.hasText(task.getAssignee())) {
            // 候选关系在认领后仍可能保留，不能让原候选成员继续办理别人的任务。
            if (!matchesUser(task.getAssignee(), userId, username)) {
                throw new ForbiddenException("当前任务已分配给其他办理人");
            }
            return;
        }

        if (!isCandidate(task, userId, username, true)) {
            throw new ForbiddenException("当前用户不是该任务的候选办理人");
        }
    }

    /**
     * 只读判断当前用户是否具有任务办理身份，供流程实例参与者可见性判断使用。
     * 与认领授权使用同一候选规则；未登录返回 false。
     *
     * @param task 任务，供本方法判断能否当前用户访问时使用
     * @return 当前用户访问条件成立时为 true，否则为 false
     */
    public boolean canCurrentUserAccess(Task task) {
        String userId = UserContext.getUserId();
        String username = UserContext.getUsername();
        if (!StringUtils.hasText(userId) && !StringUtils.hasText(username)) {
            return false;
        }
        return StringUtils.hasText(task.getAssignee())
                ? matchesUser(task.getAssignee(), userId, username)
                : isCandidate(task, userId, username, true);
    }

    /** 校验引擎任务是否仍分配给指定业务身份，用于识别发起人的退回重提待办。 */
    public boolean isAssignedOrCandidate(Task task, String identity) {
        if (task == null || !StringUtils.hasText(identity)) return false;
        var user = identityDirectoryPort.findUser(identity);
        String id = user.map(IdentityUser::id).orElse(identity);
        String username = user.map(IdentityUser::username).orElse(identity);
        // 共享候选资格不能证明这是专门回到发起人名下的重提任务。
        return StringUtils.hasText(task.getAssignee())
                ? matchesUser(task.getAssignee(), id, username) : isCandidate(task, id, username, false);
    }

    /**
     * 判断是否候选人；判断结果决定调用方的后续分支。
     *
     * @param task 任务，供本方法判断是否候选人时使用
     * @param userId 用户身份 ID，后续用于权限判断、目标分配或操作记录
     * @param username 用户名称，后续用于身份匹配或操作展示
     * @param allowSharedCandidate 是否校验全员候选范围；仅用于当前会话的任务访问
     * @return 候选人条件成立时为 true，否则为 false
     */
    private boolean isCandidate(Task task, String userId, String username, boolean allowSharedCandidate) {
        Set<String> candidateGroups = new HashSet<>();
        for (var link : taskService.getIdentityLinksForTask(task.getId())) {
            // owner、participant 等关系不代表办理授权。
            if (!IdentityLinkType.CANDIDATE.equals(link.getType())) {
                continue;
            }
            if (matchesUser(link.getUserId(), userId, username)) {
                return true;
            }
            if (AllEnabledUserAssignment.CANDIDATE_GROUP.equals(link.getGroupId())) {
                // 全员候选只验证当前账号，不读取或展开用户目录。
                if (allowSharedCandidate && identityDirectoryPort.isEnabledUser(userId, username)) return true;
            } else if (StringUtils.hasText(link.getGroupId())) {
                candidateGroups.add(link.getGroupId());
            }
        }
        return !candidateGroups.isEmpty() && belongsToCandidateGroup(candidateGroups, userId, username);
    }

    /**
     * 按当前业务成员关系匹配组与 ROLE_ 角色身份，兼容历史流程保存的 ID 和编码。
     * Mapper 只返回启用且未删除的组/角色，不将会话中可能过期的角色缓存用于授权。
     *
     * @param candidates 候选集合，供本方法处理{@code belongs}截止候选人分组时使用
     * @param userId 用户身份 ID，后续用于权限判断、目标分配或操作记录
     * @param username 用户名称，后续用于身份匹配或操作展示
     * @return {@code belongs}截止候选人分组条件成立时为 true，否则为 false
     */
    private boolean belongsToCandidateGroup(Set<String> candidates, String userId, String username) {
        String directoryUserId = userId;
        if (!StringUtils.hasText(directoryUserId)) {
            directoryUserId = identityDirectoryPort.findUser(username)
                    .map(IdentityUser::id)
                    .orElse(null);
        }
        if (!StringUtils.hasText(directoryUserId)) {
            return false;
        }
        if (candidates.stream().anyMatch(value -> !value.startsWith("ROLE_"))) {
            for (var group : groupMapper.selectGroupsByUserId(directoryUserId)) {
                if (matchesGroupCandidate(candidates, group.getId())
                        || matchesGroupCandidate(candidates, group.getGroupCode())) {
                    return true;
                }
            }
        }
        if (candidates.stream().anyMatch(value -> value.startsWith("ROLE_"))) {
            for (var role : roleMapper.selectRolesByUserId(directoryUserId)) {
                if (candidates.contains("ROLE_" + role.getId())
                        || candidates.contains("ROLE_" + role.getRoleCode())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 判断是否匹配分组候选人；判断结果决定调用方的后续分支。
     *
     * @param candidates 候选集合，供本方法判断是否匹配分组候选人时使用
     * @param groupIdentity 分组身份，供本方法判断是否匹配分组候选人时使用
     * @return 分组候选人条件成立时为 true，否则为 false
     */
    private boolean matchesGroupCandidate(Set<String> candidates, String groupIdentity) {
        // 混合候选中 ROLE_ 专属于角色，不能被恰好同名的普通用户组匹配。
        return StringUtils.hasText(groupIdentity)
                && !groupIdentity.startsWith("ROLE_") && candidates.contains(groupIdentity);
    }

    /**
     * 判断是否匹配用户；判断结果决定调用方的后续分支。
     *
     * @param value 待判断是否匹配用户的原始输入，结果供调用方继续使用
     * @param userId 用户身份 ID，后续用于权限判断、目标分配或操作记录
     * @param username 用户名称，后续用于身份匹配或操作展示
     * @return 用户条件成立时为 true，否则为 false
     */
    private boolean matchesUser(String value, String userId, String username) {
        return StringUtils.hasText(value) && (value.equals(userId) || value.equals(username));
    }
}
