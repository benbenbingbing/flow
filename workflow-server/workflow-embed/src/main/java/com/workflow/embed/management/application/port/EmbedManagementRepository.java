package com.workflow.embed.management.application.port;

import com.fasterxml.jackson.databind.JsonNode;
import com.workflow.embed.management.domain.EmbedManagementModel.ReleaseState;
import com.workflow.embed.management.domain.EmbedManagementModel.ResolvedResource;
import com.workflow.embed.management.domain.EmbedManagementModel.SurfaceType;

/** 发布资源查询与内部快照的持久化。签发时已持有所属授权的写锁。 */
public interface EmbedManagementRepository {
    long nextReleaseRevision(String viewId);

    void insertRelease(ReleaseState release);

    ReleaseState findReleaseByConfigHash(String viewId, String configHash);

    ResolvedResource resolvePublishedResource(SurfaceType surfaceType, JsonNode target, JsonNode releasePolicy);

    String findPublishedFormEntityCode(String formId);
}
