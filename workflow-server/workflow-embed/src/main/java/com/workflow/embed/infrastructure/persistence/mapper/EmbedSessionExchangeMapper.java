package com.workflow.embed.infrastructure.persistence.mapper;

import java.util.List;
import com.workflow.core.database.mybatis.OffsetPage;
import com.workflow.embed.domain.EmbedSessionExchangePlan;
import com.workflow.embed.infrastructure.persistence.record.EmbedApplicationLockRow;
import com.workflow.embed.infrastructure.persistence.record.EmbedFlowUserRow;
import com.workflow.embed.infrastructure.persistence.record.EmbedGrantLockRow;
import com.workflow.embed.infrastructure.persistence.record.EmbedLaunchExchangeRow;
import com.workflow.embed.infrastructure.persistence.record.EmbedLaunchLockRow;
import com.workflow.embed.infrastructure.persistence.record.EmbedViewLockRow;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** SQL primitives for the one-time Launch exchange transaction. */
@Mapper
public interface EmbedSessionExchangeMapper {

    /**
     * 原查询仅取首行；保留数据库中的过滤语义，返回数量由分页插件限制。
     *
     * @param launchCodeDigest 启动记录编码摘要，供本方法查询编码摘要时使用
     * @return 符合条件的嵌入式启动记录交换行结果，供调用方继续处理
     */
    default EmbedLaunchExchangeRow findByCodeDigest(String launchCodeDigest) {
        return findByCodeDigestPage(new OffsetPage<>(0, 1), launchCodeDigest).stream().findFirst().orElse(null);
    }

    /**
     * 保留原投影和连接，仅将外层首行限制交给 MyBatis-Plus。
     *
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param launchCodeDigest 启动记录编码摘要，供本方法查询编码摘要分页时使用
     * @return 嵌入式启动记录交换行集合，供调用方遍历或展示
     */
    @Select("""
            <script>
            SELECT l.id, l.application_id, l.grant_id, l.view_id, l.view_release_id,
                   l.application_version, l.grant_security_version, l.view_security_version,
                   l.flow_user_id, l.identity_source_key,
                   l.parent_origin, l.channel_id, l.entry_mode, l.record_id,
                   l.context_ciphertext, l.context_cipher_key_version,
                   l.context_digest, l.context_digest_key_version,
                   l.ui_locale, l.ui_theme, l.ui_form_presentation, l.launch_code_digest,
                   l.status AS launch_status, l.expires_at, l.consumed_at, l.revoked_at,
                   l.trace_id, l.request_id, l.create_time,
                   g.max_session_seconds,
                   r.capabilities_json AS release_capabilities_json,
                   g.capability_ceiling_json AS grant_capabilities_json
              FROM embed_launch l
              JOIN embed_application_grant g ON g.id = l.grant_id
              JOIN embed_view_release r ON r.id = l.view_release_id
             WHERE l.launch_code_digest = #{launchCodeDigest}

            </script>
            """)
    List<EmbedLaunchExchangeRow> findByCodeDigestPage(
            @Param("page") OffsetPage<EmbedLaunchExchangeRow> page,
            @Param("launchCodeDigest") String launchCodeDigest);

    /**
     * 锁定应用；避免后续并发处理覆盖状态。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 锁定后的应用结果，供调用方继续处理
     */
    @Select("""
            SELECT id, status, expires_at, version
              FROM integration_application
             WHERE id = #{id}
             FOR UPDATE
            """)
    EmbedApplicationLockRow lockApplication(@Param("id") String id);

    /**
     * 锁定视图；避免后续并发处理覆盖状态。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 锁定后的视图结果，供调用方继续处理
     */
    @Select("""
            SELECT id, status, security_version
              FROM embed_view
             WHERE id = #{id}
             FOR UPDATE
            """)
    EmbedViewLockRow lockView(@Param("id") String id);

    /**
     * 锁定授权；避免后续并发处理覆盖状态。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 锁定后的授权结果，供调用方继续处理
     */
    @Select("""
            SELECT id, status, expires_at, security_version,
                   max_session_seconds
              FROM embed_application_grant
             WHERE id = #{id}
             FOR UPDATE
            """)
    EmbedGrantLockRow lockGrant(@Param("id") String id);

    /** 兑换时锁住来源记录，阻止用户停用或改绑和签发会话交叉提交。 */
    @Select("""
            SELECT local_id FROM sys_identity_source_binding
             WHERE source_key = #{sourceKey} AND object_type = 'USER'
               AND binding_status = 'ACTIVE' AND source_enabled = 1 AND local_allowed = 1
             FOR UPDATE
            """)
    String lockSourceUser(@Param("sourceKey") String sourceKey);

    /**
     * 锁定流程用户；避免后续并发处理覆盖状态。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 锁定后的流程用户结果，供调用方继续处理
     */
    @Select("""
            SELECT id, username, status, deleted, password_reset_required
              FROM sys_user
             WHERE id = #{id}
             FOR UPDATE
            """)
    EmbedFlowUserRow lockFlowUser(@Param("id") String id);

    /**
     * 锁定启动记录；避免后续并发处理覆盖状态。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 锁定后的启动记录结果，供调用方继续处理
     */
    @Select("""
            SELECT id, status, application_id, grant_id, view_id, view_release_id,
                   identity_source_key, flow_user_id,
                   launch_code_digest, channel_id, parent_origin, expires_at,
                   application_version, grant_security_version, view_security_version
              FROM embed_launch
             WHERE id = #{id}
             FOR UPDATE
            """)
    EmbedLaunchLockRow lockLaunch(@Param("id") String id);

    /**
     * 处理消费启动记录，并将结果传给后续步骤。
     *
     * @param launchId 启动记录ID，后续用于处理消费启动记录时定位或关联目标
     * @param sessionId 会话ID，后续用于处理消费启动记录时定位或关联目标
     * @param launchCodeDigest 启动记录编码摘要，供本方法处理消费启动记录时使用
     * @param channelId 通道ID，后续用于处理消费启动记录时定位或关联目标
     * @param parentOrigin 父级来源，供本方法处理消费启动记录时使用
     * @param now 当前时间，供本方法处理消费启动记录时使用
     * @return 处理后的消费启动记录结果，供调用方继续处理
     */
    @Update("""
            UPDATE embed_launch
               SET status = 'CONSUMED',
                   consumed_at = #{now},
                   consumed_session_id = #{sessionId},
                   update_time = #{now}
             WHERE id = #{launchId}
               AND status = 'ISSUED'
               AND expires_at > #{now}
               AND launch_code_digest = #{launchCodeDigest}
               AND channel_id = #{channelId}
               AND parent_origin = #{parentOrigin}
            """)
    int consumeLaunch(
            @Param("launchId") String launchId,
            @Param("sessionId") String sessionId,
            @Param("launchCodeDigest") String launchCodeDigest,
            @Param("channelId") String channelId,
            @Param("parentOrigin") String parentOrigin,
            @Param("now") LocalDateTime now);

    /**
     * 插入会话；后续读取或执行将使用更新后的状态。
     *
     * @param plan 执行方案，后续决定操作步骤和校验约束
     * @param issuedAt 已签发时间，后续用于判断有效期或展示该事件的发生时间
     * @param idleExpiresAt 空闲过期时间，后续用于判断有效期或展示该事件的发生时间
     * @param absoluteExpiresAt 绝对过期时间，后续用于判断有效期或展示该事件的发生时间
     * @return 插入后的会话结果，供调用方继续处理
     */
    @Insert("""
            INSERT INTO embed_session (
              id, session_token_digest, launch_id,
              application_id, grant_id, view_id, view_release_id,
              flow_user_id, identity_source_key,
              parent_origin, channel_id, entry_mode, record_id,
              parent_nonce_digest, child_nonce_digest,
              context_ciphertext, context_cipher_key_version,
              context_digest, context_digest_key_version,
              ui_locale, ui_theme, ui_form_presentation, capability_snapshot_json,
              application_version, grant_security_version, view_security_version,
              status, issued_at, last_seen_at,
              idle_expires_at, absolute_expires_at, create_time, update_time
            ) VALUES (
              #{plan.sessionId}, #{plan.sessionTokenDigest}, #{plan.candidate.launch.id},
              #{plan.candidate.launch.applicationId}, #{plan.candidate.launch.grantId},
              #{plan.candidate.launch.viewId}, #{plan.candidate.launch.viewReleaseId},
              #{plan.candidate.launch.flowUserId}, #{plan.candidate.launch.identitySourceKey},
              #{plan.candidate.launch.parentOrigin}, #{plan.candidate.launch.channelId},
              #{plan.candidate.launch.entryMode}, #{plan.candidate.launch.recordId},
              #{plan.parentNonceDigest}, #{plan.childNonceDigest},
              #{plan.sessionContext.ciphertext}, #{plan.sessionContext.cipherKeyVersion},
              #{plan.sessionContext.digest}, #{plan.sessionContext.digestKeyVersion},
              #{plan.candidate.launch.uiLocale}, #{plan.candidate.launch.uiTheme},
              #{plan.candidate.launch.uiFormPresentation},
              #{plan.capabilitySnapshotJson},
              #{plan.candidate.launch.applicationVersion},
              #{plan.candidate.launch.grantSecurityVersion},
              #{plan.candidate.launch.viewSecurityVersion},
              'ACTIVE', #{issuedAt}, #{issuedAt},
              #{idleExpiresAt}, #{absoluteExpiresAt}, #{issuedAt}, #{issuedAt}
            )
            """)
    int insertSession(
            @Param("plan") EmbedSessionExchangePlan plan,
            @Param("issuedAt") LocalDateTime issuedAt,
            @Param("idleExpiresAt") LocalDateTime idleExpiresAt,
            @Param("absoluteExpiresAt") LocalDateTime absoluteExpiresAt);
}
