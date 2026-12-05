package com.workflow.embed.application.launch;

import com.workflow.embed.application.audit.EmbedAuditCorrelation;
import com.workflow.embed.application.audit.EmbedLifecycleAudit;
import com.workflow.embed.application.port.EmbedAssertionReplayPort;
import com.workflow.embed.application.port.EmbedContextProtectionPort;
import com.workflow.embed.application.port.EmbedDigestPort;
import com.workflow.embed.application.port.EmbedFlowUserPort;
import com.workflow.embed.application.port.EmbedIdGeneratorPort;
import com.workflow.embed.application.port.EmbedLaunchConfigurationPort;
import com.workflow.embed.application.port.EmbedLaunchStorePort;
import com.workflow.embed.application.port.EmbedSecretGeneratorPort;
import com.workflow.embed.application.validation.EmbedOriginNormalizer;
import com.workflow.embed.domain.EmbedDirectTarget;
import com.workflow.embed.domain.EmbedEntryMode;
import com.workflow.embed.domain.EmbedErrorCode;
import com.workflow.embed.domain.EmbedException;
import com.workflow.embed.domain.EmbedFlowUser;
import com.workflow.embed.domain.EmbedLaunchConfiguration;
import com.workflow.embed.domain.PersistedEmbedLaunch;
import com.workflow.embed.infrastructure.config.EmbedProperties;
import com.workflow.embed.management.application.EmbedAccessService;
import com.workflow.embed.management.application.EmbedDirectTargetService;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper;
import com.workflow.port.embed.EmbedDirectLaunchPort;
import com.workflow.port.embed.model.launch.EmbedApplicationActor;
import com.workflow.port.embed.model.launch.EmbedLaunchIssued;
import com.workflow.port.embed.model.launch.EmbedLaunchView;
import com.workflow.port.system.model.identity.ExternalIdentityKey;
import com.workflow.port.system.model.identity.IdentityObjectType;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 对已认证应用校验具体资源及加密用户身份，并将签发结果固定为一次性 Launch。 */
@Service
@ConditionalOnProperty(prefix = "workflow.embed", name = "enabled", havingValue = "true")
public class EmbedLaunchIssueService implements EmbedDirectLaunchPort {
    private final EmbedLaunchConfigurationPort configurations;
    private final EmbedAccessMapper access;
    private final EmbedIdentityEnvelope identity;
    private final EmbedFlowUserPort users;
    private final EmbedAssertionReplayPort replay;
    private final EmbedContextProtectionPort protection;
    private final EmbedSecretGeneratorPort secrets;
    private final EmbedDigestPort digest;
    private final EmbedIdGeneratorPort ids;
    private final EmbedLaunchStorePort launches;
    private final EmbedDirectTargetService targets;
    private final EmbedProperties properties;
    private final Clock clock;
    private final EmbedLifecycleAudit audit;

    public EmbedLaunchIssueService(EmbedLaunchConfigurationPort configurations, EmbedAccessMapper access,
                                  EmbedIdentityEnvelope identity, EmbedFlowUserPort users, EmbedAssertionReplayPort replay,
                                  EmbedContextProtectionPort protection, EmbedSecretGeneratorPort secrets,
                                  EmbedDigestPort digest, EmbedIdGeneratorPort ids, EmbedLaunchStorePort launches,
                                  EmbedDirectTargetService targets,
                                  EmbedProperties properties, @Qualifier("embedClock") Clock clock,
                                  EmbedLifecycleAudit audit) {
        this.configurations = configurations;
        this.access = access;
        this.identity = identity;
        this.users = users;
        this.replay = replay;
        this.protection = protection;
        this.secrets = secrets;
        this.digest = digest;
        this.ids = ids;
        this.launches = launches;
        this.targets = targets;
        this.properties = properties;
        this.clock = clock;
        this.audit = audit;
    }

    /**
     * 签发前验证实体范围、用户和当前发布资源。用户 ID 只取自接入系统后端的认证密文。
     * @param actor 已通过应用凭据认证的接入系统
     * @param applicationVersion 应用凭据认证时的版本
     * @param request 目标坐标、宿主来源及封装用户身份的密文
     * @return 原有 iframe SDK 可兑换的一次性启动信息
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Issued issueDirect(EmbedApplicationActor actor, long applicationVersion, Request request) {
        var correlation = EmbedAuditCorrelation.of(actor.traceId(), actor.requestId());
        try {
            Issued issued = issue(actor, applicationVersion, request, correlation);
            audit.launchIssued(issued.launch().launchId(), correlation);
            return issued;
        } catch (EmbedException error) {
            audit.launchRejected(error.getErrorCode(), correlation);
            throw error;
        } catch (RuntimeException error) {
            audit.launchRejected(null, correlation);
            throw error;
        }
    }

    /** 查询使用与签发相同的授权和一次性身份校验，且不创建 Launch 或内部快照。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<String> recordEntryOptions(EmbedApplicationActor actor, long version, RecordRequest request) {
        var target = EmbedDirectTarget.parse(request.target(), request.recordId(), "VIEW", null);
        var authorized = authorize(actor, version, target, request.target(), request.parentOrigin(),
                request.identityEnvelope());
        return targets.recordEntryOptions(target, authorized.entity(), authorized.user(),
                Objects.requireNonNullElse(actor.requestId(), "embed-form-options"));
    }

    private Issued issue(EmbedApplicationActor actor, long version, Request request, EmbedAuditCorrelation correlation) {
        var target = EmbedDirectTarget.parse(request.target(), request.recordId(), request.mode(), request.taskId());
        var authorized = authorize(actor, version, target, request.target(), request.parentOrigin(),
                request.identityEnvelope());
        var current = authorized.configuration();
        var user = authorized.user();
        Instant now = authorized.verifiedAt();
        String launchId = ids.nextLaunchId();
        // 物化前用发布源重新核对表单归属，防止签发时使用了另一实体的授权。
        var prepared = targets.materialize(target, current.view().id(), user, launchId, now,
                request.parameters() == null ? Map.of() : request.parameters());
        if (!authorized.entity().equals(prepared.entityCode())) throw denied();
        String launchCode = secrets.generate(properties.getSecretBytes());
        String channelId = UUID.randomUUID().toString();
        Instant expiresAt = now.plusSeconds(properties.getLaunchTtlSeconds());
        launches.insert(new PersistedEmbedLaunch(
                launchId, actor.applicationId(), current.grant().id(), current.view().id(), prepared.snapshot().id(),
                current.application().version(), current.grant().securityVersion(), current.view().securityVersion(),
                user.id(), authorized.sourceKey(), authorized.origin(), channelId, target.mode().name(), target.recordId(),
                protection.protectLaunch(actor.applicationId(), launchId, prepared.context()),
                "zh-CN", "light", "seamless", digest.sha256(launchCode), expiresAt,
                correlation.traceId(), correlation.requestId(), now));
        String base = properties.getPublicBaseUrl().trim().replaceFirst("/+$", "");
        return new Issued(new EmbedLaunchIssued(launchId, base + "/embed/v1/launches/" + launchId,
                launchCode, expiresAt, new EmbedLaunchView(current.view().viewKey(), current.view().surfaceType()),
                "flow-embed/1"), channelId);
    }

    private AuthorizedTarget authorize(EmbedApplicationActor actor, long version, EmbedDirectTarget target,
            String coordinate, String parentOrigin, String envelope) {
        Instant now = clock.instant();
        String origin = EmbedOriginNormalizer.normalize(parentOrigin);
        String entity = targets.publishedEntity(target);
        if (entity == null) throw denied();
        boolean isList = target.mode() == EmbedEntryMode.LIST;
        String explicitKey = EmbedDirectTarget.viewKey(actor.applicationId(), entity, coordinate, isList);
        String entityKey = EmbedDirectTarget.viewKey(actor.applicationId(), entity, EmbedAccessService.ALL, isList);
        Instant preflightTime = now;
        var preflight = configurations.find(actor.applicationId(), explicitKey, preflightTime)
                .filter(config -> config.grant().isActiveAt(preflightTime))
                .or(() -> configurations.find(actor.applicationId(), entityKey, preflightTime))
                .orElseThrow(EmbedLaunchIssueService::denied);
        requireActive(preflight, now);

        if (access.lockApplication(actor.applicationId()) == null) throw denied();
        var setting = access.lockSetting(actor.applicationId());
        var current = configurations.lockForUpdate(actor.applicationId(), preflight.view().viewKey(), now)
                .orElseThrow(EmbedLaunchIssueService::denied);
        requireActive(current, now);
        if (setting == null || !origin.equals(setting.parentOrigin()) || current.application().version() != version) {
            throw denied();
        }
        now = clock.instant();
        var proof = identity.open(setting, envelope, coordinate, origin, now);
        if (!replay.claim(actor.applicationId(), digest.sha256(proof.jti()), proof.expiresAt(), now)) {
            throw new EmbedException(403, EmbedErrorCode.EMBED_IDENTITY_ASSERTION_INVALID, "Identity envelope was already used");
        }

        var personKey = new ExternalIdentityKey(setting.sourceCode(), proof.externalUserId());
        var person = access.findPerson(personKey.sourceKey(IdentityObjectType.USER));
        if (person == null || !Objects.equals(setting.sourceCode(), person.sourceCode())
                || !Objects.equals(proof.externalUserId(), person.externalId())) {
            throw new EmbedException(403, EmbedErrorCode.EXTERNAL_IDENTITY_NOT_MAPPED, "External user is unavailable");
        }
        var user = users.findById(person.localId()).filter(value -> value.mayUseEmbed())
                .orElseThrow(() -> new EmbedException(403, EmbedErrorCode.FLOW_USER_DISABLED, "Flow user is unavailable"));

        return new AuthorizedTarget(current, user, person.sourceKey(), entity, origin, now);
    }

    private record AuthorizedTarget(EmbedLaunchConfiguration configuration, EmbedFlowUser user,
            String sourceKey, String entity, String origin, Instant verifiedAt) {}

    private static void requireActive(EmbedLaunchConfiguration config, Instant now) {
        if (!config.application().isActiveAt(now) || !config.view().isActive() || !config.grant().isActiveAt(now)) {
            throw denied();
        }
    }

    private static EmbedException denied() {
        return new EmbedException(403, EmbedErrorCode.EMBED_VIEW_NOT_GRANTED, "Embed resource is not granted to this application");
    }
}
