package com.workflow.embed.infrastructure.persistence.record;

import java.time.LocalDateTime;

/** 嵌入运行时状态，用于校验应用、授权及人员来源。 */
public record EmbedLaunchLockRow(
        String id,
        String status,
        String applicationId,
        String grantId,
        String viewId,
        String viewReleaseId,
        String identitySourceKey,
        String flowUserId,
        String launchCodeDigest,
        String channelId,
        String parentOrigin,
        LocalDateTime expiresAt,
        long applicationVersion,
        long grantSecurityVersion,
        long viewSecurityVersion) {
}
