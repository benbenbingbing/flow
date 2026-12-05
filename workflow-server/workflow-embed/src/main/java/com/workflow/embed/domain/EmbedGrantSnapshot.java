package com.workflow.embed.domain;

import java.time.Instant;

/**
 * Application-to-view grant and its security limits.
 *
 * @param id 对象标识，供后续引用、更新或关联
 * @param applicationId 应用ID，后续用于处理嵌入式授权快照时定位或关联目标
 * @param viewId 视图ID，后续用于处理嵌入式授权快照时定位或关联目标
 * @param status 状态标识，决定后续嵌入式授权快照采用的处理分支
 * @param capabilityCeilingJson 能力{@code ceiling}JSON，保存在对象中供后续校验、查询或展示
 * @param maxSessionSeconds 最大会话秒数，保存在对象中供后续校验、查询或展示
 * @param expiresAt 过期时间，后续用于判断有效期或展示该事件的发生时间
 * @param securityVersion 安全版本，保存在对象中供后续校验、查询或展示
 */
public record EmbedGrantSnapshot(
        String id,
        String applicationId,
        String viewId,
        String status,
        String capabilityCeilingJson,
        int maxSessionSeconds,
        Instant expiresAt,
        long securityVersion) {

    /**
     * 判断是否活动时间；判断结果决定调用方的后续分支。
     *
     * @param now 当前时间，供本方法判断是否活动时间时使用
     * @return 活动时间条件成立时为 true，否则为 false
     */
    public boolean isActiveAt(Instant now) {
        return "ACTIVE".equals(status) && (expiresAt == null || expiresAt.isAfter(now));
    }
}
