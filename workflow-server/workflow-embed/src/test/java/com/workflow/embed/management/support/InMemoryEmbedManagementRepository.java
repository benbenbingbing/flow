package com.workflow.embed.management.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.workflow.embed.management.application.port.EmbedManagementRepository;
import com.workflow.embed.management.domain.EmbedManagementModel.ReleaseState;
import com.workflow.embed.management.domain.EmbedManagementModel.ResolvedResource;
import com.workflow.embed.management.domain.EmbedManagementModel.SurfaceType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 保存物化快照，模拟已发布资源目录。 */
public class InMemoryEmbedManagementRepository implements EmbedManagementRepository {
    public final Map<String, List<ReleaseState>> releases = new LinkedHashMap<>();
    public ResolvedResource resolvedResource;

    @Override
    public long nextReleaseRevision(String viewId) {
        return releases.getOrDefault(viewId, List.of()).stream()
                .map(ReleaseState::revision).max(Long::compareTo).orElse(0L) + 1;
    }

    @Override
    public void insertRelease(ReleaseState release) {
        releases.computeIfAbsent(release.viewId(), ignored -> new ArrayList<>()).add(release);
    }

    @Override
    public ReleaseState findReleaseByConfigHash(
            String viewId, String configHash) {
        return releases.getOrDefault(viewId, List.of()).stream()
                .filter(release -> release.configHash().equals(configHash))
                .max(java.util.Comparator.comparingLong(ReleaseState::revision))
                .orElse(null);
    }

    @Override
    public ResolvedResource resolvePublishedResource(
            SurfaceType surfaceType, JsonNode target, JsonNode releasePolicy) {
        return resolvedResource;
    }

    @Override
    public String findPublishedFormEntityCode(String formId) {
        return resolvedResource != null && java.util.Objects.equals(formId, resolvedResource.defaultFormId())
                ? resolvedResource.entityCode() : null;
    }

}
