package com.workflow.embed.domain;

import java.time.Instant;

/** 嵌入运行时状态，用于校验应用、授权及人员来源。 */
public record EmbedSessionSecuritySnapshot(
        String id,
        String tokenDigest,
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
        String status,
        Instant lastSeenAt,
        Instant idleExpiresAt,
        Instant absoluteExpiresAt,
        String applicationStatus,
        Instant applicationExpiresAt,
        long currentApplicationVersion,
        String grantStatus,
        Instant grantExpiresAt,
        long currentGrantSecurityVersion,
        String viewStatus,
        long currentViewSecurityVersion,
        int identityActive,
        boolean flowUserEnabled,
        boolean flowUserDeleted,
        boolean flowUserPasswordResetRequired) {

    /**
     * Checks every mutable revocation source against the session's immutable security snapshot.
     *
     * @param now 当前时间，作为 {@code bindingEffectiveAt.isAfter} 的输入影响后续处理
     * @return 安全快照{@code still}有效条件成立时为 true，否则为 false
     */
    public boolean securitySnapshotStillValid(Instant now) {
        return "ACTIVE".equals(applicationStatus)
                && (applicationExpiresAt == null || applicationExpiresAt.isAfter(now))
                && currentApplicationVersion == applicationVersion
                && "ACTIVE".equals(grantStatus)
                && (grantExpiresAt == null || grantExpiresAt.isAfter(now))
                && currentGrantSecurityVersion == grantSecurityVersion
                && "ACTIVE".equals(viewStatus)
                && currentViewSecurityVersion == viewSecurityVersion
                && identityActive == 1
                && flowUserEnabled
                && !flowUserDeleted
                && !flowUserPasswordResetRequired;
    }
}
