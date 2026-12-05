package com.workflow.embed.infrastructure.persistence.record;

import java.time.LocalDateTime;

/**
 * Flat MyBatis projection for the launch configuration aggregate.
 *
 * @param applicationId 应用ID，后续用于处理嵌入式启动记录配置行时定位或关联目标
 * @param applicationStatus 应用状态标识，决定后续嵌入式启动记录配置行采用的处理分支
 * @param applicationExpiresAt 应用过期时间，后续用于判断有效期或展示该事件的发生时间
 * @param applicationVersion 应用版本，保存在对象中供后续校验、查询或展示
 * @param viewId 视图ID，后续用于处理嵌入式启动记录配置行时定位或关联目标
 * @param viewKey 视图键，后续用于授权校验、关联或幂等去重
 * @param viewSurfaceType 视图界面类型标识，决定后续嵌入式启动记录配置行采用的处理分支
 * @param viewStatus 视图状态标识，决定后续嵌入式启动记录配置行采用的处理分支
 * @param viewSecurityVersion 视图安全版本，保存在对象中供后续校验、查询或展示
 * @param grantId 授权ID，后续用于处理嵌入式启动记录配置行时定位或关联目标
 * @param grantStatus 授权状态标识，决定后续嵌入式启动记录配置行采用的处理分支
 * @param capabilityCeilingJson 能力{@code ceiling}JSON，保存在对象中供后续校验、查询或展示
 * @param maxSessionSeconds 最大会话秒数，保存在对象中供后续校验、查询或展示
 * @param grantExpiresAt 授权过期时间，后续用于判断有效期或展示该事件的发生时间
 * @param grantSecurityVersion 授权安全版本，保存在对象中供后续校验、查询或展示
 */
public record EmbedLaunchConfigurationRow(
        String applicationId,
        String applicationStatus,
        LocalDateTime applicationExpiresAt,
        long applicationVersion,
        String viewId,
        String viewKey,
        String viewSurfaceType,
        String viewStatus,
        long viewSecurityVersion,
        String grantId,
        String grantStatus,
        String capabilityCeilingJson,
        int maxSessionSeconds,
        LocalDateTime grantExpiresAt,
        long grantSecurityVersion
) {}
