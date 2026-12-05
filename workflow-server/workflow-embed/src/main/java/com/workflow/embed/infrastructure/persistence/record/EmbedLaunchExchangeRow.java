package com.workflow.embed.infrastructure.persistence.record;

import java.time.LocalDateTime;

/** 嵌入运行时状态，用于校验应用、授权及人员来源。 */
public record EmbedLaunchExchangeRow(
        String id,
        String applicationId,
        String grantId,
        String viewId,
        String viewReleaseId,
        long applicationVersion,
        long grantSecurityVersion,
        long viewSecurityVersion,
        String flowUserId,
        String identitySourceKey,
        String parentOrigin,
        String channelId,
        String entryMode,
        String recordId,
        String contextCiphertext,
        String contextCipherKeyVersion,
        String contextDigest,
        String contextDigestKeyVersion,
        String uiLocale,
        String uiTheme,
        String uiFormPresentation,
        String launchCodeDigest,
        String launchStatus,
        LocalDateTime expiresAt,
        LocalDateTime consumedAt,
        LocalDateTime revokedAt,
        String traceId,
        String requestId,
        LocalDateTime createTime,
        int maxSessionSeconds,
        String releaseCapabilitiesJson,
        String grantCapabilitiesJson) {
}
