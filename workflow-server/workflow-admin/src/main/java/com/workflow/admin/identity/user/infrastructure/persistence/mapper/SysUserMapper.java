package com.workflow.admin.identity.user.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.time.LocalDateTime;

/**
 * 用户管理 Mapper
 */
// 搜索模式在 MyBatis 中组装并以 VARCHAR 绑定，保留通配符语义，避免数据库 CONCAT 差异。
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    /**
     * 交接来源需要包括已删除、已禁用用户；显式 SQL 绕过普通目录的逻辑删除过滤，且只读最小身份列。
     *
     * @param id 精确用户 ID，禁止将用户名作为备用匹配条件
     * @return 用户身份与状态；不存在时为空
     */
    @Select("SELECT id, username, nickname, status, deleted FROM sys_user WHERE id = #{id}")
    SysUser selectHandoverUser(@Param("id") String id);

    /**
     * 查询交接候选人；分页插件负责适配数据库分页语法，来源不能套用普通用户列表的 deleted 过滤。
     * excludeUserId 在数据库内排除，保证分页 total 与前端展示一致，来源人不会占用接收人名额。
     *
     * @param page 固定第一页与上限，不查询总数
     * @param keyword ID、用户名、昵称关键字
     * @param targetOnly 仅接收人需满足正常且未删除
     * @param excludeUserId 需要排除的用户 ID（待交接来源人），可为空
     * @return 按用户名、ID 排序的最小身份数据
     */
    @Select("""
            <script>
            <bind name="pattern" value="keyword == null ? null : &quot;%&quot; + keyword + &quot;%&quot;"/>
            SELECT id, username, nickname, status, deleted FROM sys_user
            <where>
              <if test="targetOnly">deleted = 0 AND status = '0'</if>
              <if test="keyword != null and keyword != ''">
                AND (id LIKE #{pattern,jdbcType=VARCHAR} OR username LIKE #{pattern,jdbcType=VARCHAR}
                  OR nickname LIKE #{pattern,jdbcType=VARCHAR})
              </if>
              <if test="excludeUserId != null and excludeUserId != ''">
                AND id != #{excludeUserId,jdbcType=VARCHAR}
              </if>
            </where>
            ORDER BY username, id
            </script>
            """)
    Page<SysUser> selectHandoverUsers(Page<SysUser> page,
                                    @Param("keyword") String keyword,
                                    @Param("targetOnly") boolean targetOnly,
                                    @Param("excludeUserId") String excludeUserId);

    /**
     * 交接提交时锁住接收人行，锁与禁用、删除操作的更新锁互斥；必须在外层交接事务中调用。
     *
     * @param id 精确用户 ID
     * @return 最新身份状态；不预先过滤状态，供调用方说明接收人已失效的原因
     */
    @Select("SELECT id, username, nickname, status, deleted FROM sys_user WHERE id = #{id} FOR UPDATE")
    SysUser selectHandoverUserForUpdate(@Param("id") String id);

    /**
     * 批量读取展示所需列，调用方每批最多 100 个键。比较交给数据库以保持大小写/排序规则，
     * 每个分支都从用户表查询，避免 Oracle 等产品对无 FROM 常量表的方言差异。
     * CONCAT 明确 UNION 输出参数的字符串类型，避免数据库在准备语句时无法推导类型。
     */
    @Select("""
            <script>
            <foreach collection="keys" item="key" separator=" UNION ALL ">
              SELECT CONCAT(#{key,jdbcType=VARCHAR}, '') AS lookup_key, username, nickname,
                CASE WHEN username = #{key,jdbcType=VARCHAR} THEN 0 ELSE 1 END AS match_rank
              FROM sys_user WHERE deleted = 0
                AND (username = #{key,jdbcType=VARCHAR} OR id = #{key,jdbcType=VARCHAR})
            </foreach>
            ORDER BY match_rank
            </script>
            """)
    List<com.workflow.admin.identity.user.infrastructure.persistence.record.UserDisplayNameRow> selectDisplayNameRows(
            @Param("keys") List<String> keys);

    /**
     * 批量查询仍存在的用户 ID，供用户组成员写入前校验。
     *
     * <p>禁用用户仍可保留成员关系，因此这里只排除已逻辑删除用户。</p>
     *
     * @param ids 待校验用户 ID
     * @return 未删除且存在的用户 ID
     */
    default List<String> selectExistingIdsByIds(List<String> ids) {
        // 空集合不能退化为无条件查询，否则成员校验可能扩大到所有用户。
        return ids == null || ids.isEmpty() ? List.of() : selectObjs(Wrappers.<SysUser>lambdaQuery()
                .select(SysUser::getId).in(SysUser::getId, ids));
    }

    /**
     * 仅在内置管理员仍被禁用且密码匹配历史哈希时原子激活，防止覆盖已更换的凭据。
     *
     * @param passwordHash 密码哈希，供本方法激活初始化管理员时使用
     * @param expectedPasswordHash 预期密码哈希，供本方法激活初始化管理员时使用
     * @return 激活后的初始化管理员结果，供调用方继续处理
     */
    default int activateBootstrapAdministrator(String passwordHash, String expectedPasswordHash) {
        // 保留数据库时间和数字布尔值，避免改变审计时钟或依赖驱动的 Boolean 转换。
        return update(null, Wrappers.<SysUser>lambdaUpdate()
                .set(SysUser::getPassword, passwordHash)
                .set(SysUser::getPasswordResetRequired, 0)
                .set(SysUser::getStatus, "0")
                .setSql("update_time = CURRENT_TIMESTAMP")
                .eq(SysUser::getId, "1")
                .eq(SysUser::getUsername, "admin")
                .eq(SysUser::getStatus, "1")
                .eq(SysUser::getPassword, expectedPasswordHash));
    }

    /**
     * 检查内置管理员是否仍处于可激活状态；密码哈希保持参数绑定。
     *
     * @param expectedPasswordHash 预期密码哈希，供本方法判断是否初始化管理员待处理时使用
     * @return 初始化管理员待处理条件成立时为 true，否则为 false
     */
    default boolean isBootstrapAdministratorPending(String expectedPasswordHash) {
        return selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getId, "1").eq(SysUser::getUsername, "admin")
                .eq(SysUser::getStatus, "1").eq(SysUser::getPassword, expectedPasswordHash)) > 0;
    }
    
    /**
     * 根据用户名查询用户
     *
     * @param username 用户名
     * @return 用户对象，不存在返回 null
     */
    default SysUser selectByUsername(String username) {
        return selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, username));
    }

    /**
     * 查询更新；查询结果供调用方展示或继续处理。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 查询后的更新结果，供调用方继续处理
     */
    @Select("SELECT * FROM sys_user WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    SysUser selectForUpdate(@Param("id") String id);

    /**
     * 查询更新ID 集合；查询结果供调用方展示或继续处理。
     *
     * @param ids ID 集合，供本方法查询更新ID 集合时使用
     * @return 系统用户集合，供调用方遍历或展示
     */
    @Select("""
            <script>
            SELECT * FROM sys_user
            WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">
              #{id}
            </foreach>
              AND deleted = 0
            ORDER BY id
            FOR UPDATE
            </script>
            """)
    List<SysUser> selectForUpdateByIds(@Param("ids") List<String> ids);

    /**
     * 原子递增活动用户的令牌版本，使已有登录会话在后续版本校验时失效。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 受影响行数；用户不存在或已删除时返回 0
     */
    default int incrementTokenVersion(String id) {
        return update(null, Wrappers.<SysUser>lambdaUpdate()
                .setIncrBy(SysUser::getTokenVersion, 1)
                .setSql("update_time = CURRENT_TIMESTAMP")
                .eq(SysUser::getId, id));
    }
    
    /**
     * 检查用户名是否存在
     *
     * @param username  用户名
     * @param excludeId 排除的ID（更新时传入自身ID，新增传空串或 null）
     * @return 存在返回 true，否则 false
     */
    default boolean existsUsername(String username, String excludeId) {
        return selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, username)
                .ne(excludeId != null && !excludeId.isEmpty(), SysUser::getId, excludeId)) > 0;
    }

    /**
     * 分页查询已分配指定角色的用户
     *
     * @param page    分页参数
     * @param roleId  角色ID
     * @param keyword 用户名、昵称、邮箱或手机号关键字
     * @return 用户分页结果
     */
    @Select({
            "<script>",
            "<bind name=\"_contains_keyword\" value=\"keyword == null ? null : &quot;%&quot; + keyword + &quot;%&quot;\"/>",
            "SELECT u.* FROM sys_user u",
            "INNER JOIN sys_user_role ur ON ur.user_id = u.id",
            "WHERE u.deleted = 0 AND ur.role_id = #{roleId}",
            "<if test='keyword != null and keyword != \"\"'>",
            "AND (u.username LIKE #{_contains_keyword,jdbcType=VARCHAR}",
            "OR u.nickname LIKE #{_contains_keyword,jdbcType=VARCHAR}",
            "OR u.email LIKE #{_contains_keyword,jdbcType=VARCHAR}",
            "OR u.phone LIKE #{_contains_keyword,jdbcType=VARCHAR})",
            "</if>",
            "ORDER BY u.create_time DESC",
            "</script>"
    })
    Page<SysUser> selectPageByRoleId(
            Page<SysUser> page,
            @Param("roleId") String roleId,
            @Param("keyword") String keyword);

    /**
     * 下一审批人候选分页：只查启用用户，在数据库完成允许范围、关键字过滤、排序与分页。
     * 允许范围各条件按 OR 合并，空集合不参与条件；关键字按用户名或展示姓名不区分大小写包含。
     *
     * @param page 分页参数（页码、页大小与总数统计）
     * @param all 是否允许全部启用用户
     * @param userKeys 直接配置的用户名或用户 ID
     * @param roleIds 允许的角色 ID，通过用户角色关系匹配
     * @param groupIds 允许的用户组 ID，通过用户组关系匹配
     * @param usernames 解析器返回的用户名
     * @param orgIds 允许的组织/部门 ID，匹配用户所属组织或部门
     * @param keywordPattern 已转义 LIKE 通配符并转小写的关键字模式，可为空
     * @return 当前页用户与总数
     */
    @Select("""
            <script>
            SELECT u.* FROM sys_user u WHERE u.deleted = 0 AND u.status = '0'
            <if test="!all">
              <trim prefix="AND (" suffix=")" prefixOverrides="OR ">
                <if test="userKeys != null and userKeys.size() > 0">
                  OR (u.username IN
                      <foreach collection="userKeys" item="key" open="(" separator="," close=")">#{key,jdbcType=VARCHAR}</foreach>
                      OR u.id IN
                      <foreach collection="userKeys" item="key" open="(" separator="," close=")">#{key,jdbcType=VARCHAR}</foreach>)
                </if>
                <if test="roleIds != null and roleIds.size() > 0">
                  OR EXISTS (SELECT 1 FROM sys_user_role ur WHERE ur.user_id = u.id AND ur.role_id IN
                      <foreach collection="roleIds" item="roleId" open="(" separator="," close=")">#{roleId,jdbcType=VARCHAR}</foreach>)
                </if>
                <if test="groupIds != null and groupIds.size() > 0">
                  OR EXISTS (SELECT 1 FROM sys_user_group ug WHERE ug.user_id = u.id AND ug.group_id IN
                      <foreach collection="groupIds" item="groupId" open="(" separator="," close=")">#{groupId,jdbcType=VARCHAR}</foreach>)
                </if>
                <if test="usernames != null and usernames.size() > 0">
                  OR u.username IN
                      <foreach collection="usernames" item="name" open="(" separator="," close=")">#{name,jdbcType=VARCHAR}</foreach>
                </if>
                <if test="orgIds != null and orgIds.size() > 0">
                  OR u.org_id IN
                      <foreach collection="orgIds" item="orgId" open="(" separator="," close=")">#{orgId,jdbcType=VARCHAR}</foreach>
                  OR u.dept_id IN
                      <foreach collection="orgIds" item="orgId" open="(" separator="," close=")">#{orgId,jdbcType=VARCHAR}</foreach>
                </if>
              </trim>
            </if>
            <if test="keywordPattern != null">
              AND (LOWER(u.username) LIKE #{keywordPattern,jdbcType=VARCHAR} ESCAPE '!'
                OR LOWER(CASE WHEN u.nickname IS NULL OR TRIM(u.nickname) = '' THEN u.username ELSE u.nickname END)
                   LIKE #{keywordPattern,jdbcType=VARCHAR} ESCAPE '!')
            </if>
            ORDER BY u.username ASC, u.id ASC
            </script>
            """)
    Page<SysUser> selectCandidatePage(
            Page<SysUser> page,
            @Param("all") boolean all,
            @Param("userKeys") java.util.Collection<String> userKeys,
            @Param("roleIds") java.util.Collection<String> roleIds,
            @Param("groupIds") java.util.Collection<String> groupIds,
            @Param("usernames") java.util.Collection<String> usernames,
            @Param("orgIds") java.util.Collection<String> orgIds,
            @Param("keywordPattern") String keywordPattern);

    /**
     * 查询用户分页；查询结果供调用方展示或继续处理。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param keyword 关键字，供本方法查询用户分页时使用
     * @param status 状态标识，决定后续用户分页采用的处理分支
     * @param orgId 组织ID，后续用于查询用户分页时定位或关联目标
     * @param deptId 部门ID，后续用于查询用户分页时定位或关联目标
     * @param roleId 角色ID，后续用于查询用户分页时定位或关联目标
     * @param positionCode 位置编码，后续用于查询用户分页时定位或关联目标
     * @param assignmentUnitIds 分配单元ID 集合，供本方法查询用户分页时使用
     * @return 查询后的用户分页结果，供调用方继续处理
     */
    @Select({
            "<script>",
            "<bind name=\"_contains_keyword\" value=\"keyword == null ? null : &quot;%&quot; + keyword + &quot;%&quot;\"/>",
            "SELECT DISTINCT u.* FROM sys_user u",
            "<if test='roleId != null and roleId != \"\"'>",
            "INNER JOIN sys_user_role ur ON ur.user_id = u.id",
            "</if>",
            "WHERE u.deleted = 0",
            "<if test='keyword != null and keyword != \"\"'>",
            "AND (u.username LIKE #{_contains_keyword,jdbcType=VARCHAR}",
            "OR u.nickname LIKE #{_contains_keyword,jdbcType=VARCHAR}",
            "OR u.email LIKE #{_contains_keyword,jdbcType=VARCHAR}",
            "OR u.phone LIKE #{_contains_keyword,jdbcType=VARCHAR})",
            "</if>",
            "<if test='status != null and status != \"\"'>AND u.status = #{status}</if>",
            "<if test='orgId != null and orgId != \"\"'>AND u.org_id = #{orgId}</if>",
            "<if test='deptId != null and deptId != \"\"'>AND u.dept_id = #{deptId}</if>",
            "<if test='roleId != null and roleId != \"\"'>AND ur.role_id = #{roleId}</if>",
            "<if test='positionCode != null and positionCode != \"\"'>",
            "AND EXISTS (SELECT 1 FROM sys_position_assignment pa",
            "INNER JOIN sys_position p ON p.id = pa.position_id",
            "WHERE pa.user_id = u.id AND p.position_code = #{positionCode}",
            "AND p.status = 'ENABLED' AND p.deleted = 0",
            "<choose>",
            "<when test='assignmentUnitIds == null'></when>",
            "<when test='assignmentUnitIds.size() &gt; 0'>",
            "AND pa.organization_unit_id IN",
            "<foreach collection='assignmentUnitIds' item='unitId' open='(' separator=',' close=')'>#{unitId}</foreach>",
            "</when>",
            "<otherwise>AND 1 = 0</otherwise>",
            "</choose>",
            ")",
            "</if>",
            "ORDER BY u.create_time DESC",
            "</script>"
    })
    Page<SysUser> selectUserPage(
            Page<SysUser> page,
            @Param("keyword") String keyword,
            @Param("status") String status,
            @Param("orgId") String orgId,
            @Param("deptId") String deptId,
            @Param("roleId") String roleId,
            @Param("positionCode") String positionCode,
            @Param("assignmentUnitIds") List<String> assignmentUnitIds);
    
    /**
     * 查询用户的角色列表
     *
     * @param userId 用户ID
     * @return 用户的角色列表
     */
    @Select("SELECT r.id, r.role_name, r.role_code FROM sys_role r " +
            "INNER JOIN sys_user_role ur ON r.id = ur.role_id " +
            "WHERE ur.user_id = #{userId} AND r.deleted = 0 AND r.status = '0'")
    List<SysUser> selectUserRoles(@Param("userId") String userId);

    /**
     * 统计关联到组织或部门的未删除用户；同一用户两个字段均匹配时只计一次。
     *
     * @param orgId 组织ID，后续用于统计组织时定位或关联目标
     * @return 符合条件的组织数量
     */
    default int countByOrganization(String orgId) {
        return selectCount(Wrappers.<SysUser>lambdaQuery()
                .and(organization -> organization.eq(SysUser::getOrgId, orgId)
                        .or().eq(SysUser::getDeptId, orgId))).intValue();
    }
}
