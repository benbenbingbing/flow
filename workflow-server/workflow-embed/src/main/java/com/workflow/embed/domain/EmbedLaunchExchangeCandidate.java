package com.workflow.embed.domain;

import java.time.Instant;

/** 嵌入运行时状态，用于校验应用、授权及人员来源。 */
public record EmbedLaunchExchangeCandidate(
        PersistedEmbedLaunch launch,
        String status,
        Instant consumedAt,
        Instant revokedAt,
        int maxSessionSeconds,
        String releaseCapabilitiesJson,
        String grantCapabilitiesJson) {
}
