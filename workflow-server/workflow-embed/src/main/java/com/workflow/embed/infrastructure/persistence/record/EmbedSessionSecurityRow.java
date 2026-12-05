package com.workflow.embed.infrastructure.persistence.record;

import java.time.LocalDateTime;

/** 嵌入运行时状态，用于校验应用、授权及人员来源。 */
public record EmbedSessionSecurityRow(
        String id,
        String sessionTokenDigest,
        String applicationId,
        String grantId,
        String viewId,
        String viewReleaseId,
        String flowUserId,
        String flowUsername,
        String identitySourceKey,
        String parentOrigin,
        String channelId,
        String entryMode,
        String recordId,
        String contextCiphertext,
        String contextCipherKeyVersion,
        String capabilitySnapshotJson,
        long applicationVersion,
        long grantSecurityVersion,
        long viewSecurityVersion,
        String sessionStatus,
        LocalDateTime lastSeenAt,
        LocalDateTime idleExpiresAt,
        LocalDateTime absoluteExpiresAt,
        String applicationStatus,
        LocalDateTime applicationExpiresAt,
        long currentApplicationVersion,
        String grantStatus,
        LocalDateTime grantExpiresAt,
        long currentGrantSecurityVersion,
        String viewStatus,
        long currentViewSecurityVersion,
        int identityActive,
        String flowUserStatus,
        int flowUserDeleted,
        int flowUserPasswordResetRequired) {
}
