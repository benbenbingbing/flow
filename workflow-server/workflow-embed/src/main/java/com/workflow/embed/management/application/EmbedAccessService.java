package com.workflow.embed.management.application;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.workflow.core.result.PageResult;
import com.workflow.embed.application.port.EmbedContextProtectionPort;
import com.workflow.embed.domain.EmbedDirectTarget;
import com.workflow.embed.management.api.error.EmbedManagementException;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper.EntityOption;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper.Grant;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper.Setting;
import com.workflow.embed.management.security.ExactOriginPolicy;
import com.workflow.port.embed.EmbedResourceCatalogPort;
import com.workflow.port.platform.SystemOperationLogPort;
import com.workflow.port.platform.model.audit.AuditAction;
import com.workflow.port.system.CurrentActorPort;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 维护应用级接入信息与按实体授权的清单，每个授权对应可独立撤销的运行授权。 */
@Service
@ConditionalOnProperty(prefix = "workflow.embed", name = "enabled", havingValue = "true")
public class EmbedAccessService implements EmbedResourceCatalogPort {
    public static final String KEY_CONTEXT = "embed-identity-key";
    private static final Pattern SOURCE = Pattern.compile("[a-zA-Z0-9_.-]{1,64}");

    private final EmbedAccessMapper mapper;
    private final EmbedContextProtectionPort protection;
    private final ExactOriginPolicy origins;
    private final CurrentActorPort actors;
    private final SystemOperationLogPort audit;
    private final Clock clock;

    public EmbedAccessService(EmbedAccessMapper mapper, EmbedContextProtectionPort protection, ExactOriginPolicy origins,
                              CurrentActorPort actors, SystemOperationLogPort audit, @Qualifier("embedClock") Clock clock) {
        this.mapper = mapper;
        this.protection = protection;
        this.origins = origins;
        this.actors = actors;
        this.audit = audit;
        this.clock = clock;
    }

    /** 返回授权清单及配置状态，密钥只在写入时接收。 */
    @Transactional(readOnly = true)
    public Configuration read(String applicationId) {
        requireApplication(mapper.findApplication(applicationId));
        return configuration(mapper.findSetting(applicationId), mapper.grants(applicationId));
    }

    /** 分页返回可授权的已发布实体。传入实体编码时，按编码回显已有选择。 */
    @Transactional(readOnly = true)
    public PageResult<EntityOption> entities(String applicationId, String entityCode, String keyword,
            String lifecycleMode, int pageNum, int pageSize) {
        requireApplication(mapper.findApplication(applicationId));
        int boundedPageSize = Math.min(50, Math.max(1, pageSize));
        var page = new Page<EntityOption>(Math.max(1, pageNum), boundedPageSize);
        // 用户输入按普通文本搜索，避免实体编码中的下划线被当成通配符。
        String contains = StringUtils.hasText(keyword) ? "%" + keyword.strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%" : null;
        var records = mapper.publishedEntities(page, entityCode, contains, lifecycleMode);
        return new PageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize());
    }

    /** 枚举已授权实体和可指定的发布列表，打开时再检查映射用户的原生权限。 */
    @Override
    @Transactional(readOnly = true)
    public List<Entity> listResources(String applicationId, long applicationVersion, String entityCode) {
        var byEntity = mapper.activeCatalogGrants(applicationId, applicationVersion,
                        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), entityCode).stream()
                .collect(Collectors.groupingBy(EmbedAccessMapper.CatalogGrant::entityCode,
                        LinkedHashMap::new, Collectors.toList()));
        return byEntity.entrySet().stream().map(entry -> new Entity(entry.getKey(),
                entry.getValue().get(0).entityName(),
                entry.getValue().stream().filter(row -> row.listKey() != null)
                        .map(row -> new ListOption(row.listKey(), row.listName())).toList())).toList();
    }

    /**
     * 以一次完整保存替换实体清单；撤回实体或变更接入设置时使对应会话失效。
     * @param applicationId 已注册的接入系统
     * @param change 期望版本、接入设置和授权实体编码
     * @return 保存后的可回显配置
     */
    @Transactional(rollbackFor = Exception.class)
    public Configuration save(String applicationId, Change change) {
        var actor = EmbedManagementSupport.requireActor(actors);
        // 先锁应用再读设置和授权，避免两个管理员同时覆盖清单或与签发交叉写入。
        requireApplication(mapper.lockApplication(applicationId));
        Setting old = mapper.lockSetting(applicationId);
        long currentVersion = old == null ? 0 : old.editVersion();
        if (currentVersion != change.expectedVersion()) {
            throw new EmbedManagementException(409, "EMBED_CONFIGURATION_CHANGED", "嵌入资源配置已变更，请重新打开");
        }
        var oldGrants = mapper.grants(applicationId);
        var desired = new java.util.LinkedHashSet<>(change.entityCodes());
        if (desired.size() != change.entityCodes().size()) throw invalid("同一实体只允许配置一次");
        desired.forEach(this::requirePublishedEntity);
        if (old == null && desired.isEmpty() && change.sourceCode() == null
                && change.parentOrigin() == null && change.identityKey() == null) {
            return configuration(null, oldGrants);
        }
        if (change.sourceCode() == null || !SOURCE.matcher(change.sourceCode()).matches()) {
            throw invalid("用户来源编码无效");
        }
        String origin = origins.normalize(change.parentOrigin());
        String ciphertext = old == null ? null : old.keyCiphertext();
        String cipherVersion = old == null ? null : old.keyCipherVersion();
        boolean keyUpdated = change.identityKey() != null;
        if (keyUpdated) {
            byte[] key;
            try {
                key = Base64.getDecoder().decode(change.identityKey());
            } catch (IllegalArgumentException invalid) {
                throw invalid("请输入 Base64 编码的 32 字节密钥");
            }
            if (key.length != 32) {
                throw invalid("请输入 Base64 编码的 32 字节密钥");
            }
            var protectedKey = protection.protectSession(applicationId, KEY_CONTEXT,
                    Map.of("key", Base64.getEncoder().encodeToString(key)));
            ciphertext = protectedKey.ciphertext();
            cipherVersion = protectedKey.cipherKeyVersion();
        }
        if (ciphertext == null) {
            throw invalid("请配置身份加密密钥");
        }
        boolean settingsChanged = old == null || keyUpdated || !Objects.equals(old.sourceCode(), change.sourceCode())
                || !Objects.equals(old.parentOrigin(), origin);
        var next = new Setting(applicationId, change.sourceCode(), origin, ciphertext, cipherVersion, currentVersion + 1);
        if (old == null) {
            mapper.insertSetting(next);
        } else {
            mapper.updateSetting(next);
        }
        for (Grant grant : oldGrants) {
            String status = !desired.remove(grant.entityCode()) ? "DISABLED" : "ACTIVE";
            if (!status.equals(grant.status()) || (settingsChanged && "ACTIVE".equals(status))) {
                mapper.updateGrant(grant.id(), status, actor.userId());
            }
        }
        desired.forEach(entity -> {
            // 每个实体一条可撤销授权。列表和表单仍独立生成运行快照，避免不同发布版本互相覆盖。
            String formView = EmbedDirectTarget.viewKey(applicationId, entity, false);
            mapper.insertView(formView, "FORM");
            mapper.insertView(EmbedDirectTarget.viewKey(applicationId, entity, true), "LIST");
            mapper.insertGrant(formView, applicationId, entity, actor.userId());
        });
        Configuration after = configuration(next, mapper.grants(applicationId));
        EmbedManagementSupport.audit(audit, actor, AuditAction.CONFIGURE, "配置应用嵌入资源", "INTEGRATION_APPLICATION",
                applicationId, applicationId, configuration(old, oldGrants), after,
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        return after;
    }

    private void requirePublishedEntity(String entity) {
        if (entity == null || !entity.equals(mapper.publishedEntity(entity))) {
            throw invalid("请选择已发布实体");
        }
    }

    private static Configuration configuration(Setting setting, List<Grant> grants) {
        var settings = setting == null ? new Settings(0, null, null, false)
                : new Settings(setting.editVersion(), setting.sourceCode(), setting.parentOrigin(), true);
        return new Configuration(settings, grants.stream().filter(grant -> "ACTIVE".equals(grant.status()))
                .map(Grant::entityCode).toList());
    }

    private static void requireApplication(String id) {
        if (id == null) throw new EmbedManagementException(404, "EMBED_APPLICATION_INVALID", "接入系统不存在或已吊销");
    }

    private static EmbedManagementException invalid(String message) {
        return new EmbedManagementException(422, "EMBED_CONFIGURATION_INVALID", message);
    }

    public record Change(long expectedVersion, String sourceCode, String parentOrigin, String identityKey, List<String> entityCodes) {
        @Override
        public String toString() {
            return "Change[expectedVersion=" + expectedVersion + "]";
        }
    }
    public record Settings(long version, String sourceCode, String parentOrigin, boolean keyConfigured) {}
    public record Configuration(Settings settings, List<String> entityCodes) {}
}
