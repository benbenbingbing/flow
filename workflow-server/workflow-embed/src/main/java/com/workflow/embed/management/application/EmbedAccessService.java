package com.workflow.embed.management.application;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.workflow.core.result.PageResult;
import com.workflow.embed.application.port.EmbedContextProtectionPort;
import com.workflow.embed.domain.EmbedDirectTarget;
import com.workflow.embed.management.api.error.EmbedManagementException;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper.CatalogGrant;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper.CatalogOption;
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
import java.util.ArrayList;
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
    public static final String ALL = "*";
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

    /** 可选项来自与运行时相同的发布表，草稿不进入可授权清单。 */
    public List<Target> options(String applicationId, String entity) {
        requireApplication(mapper.findApplication(applicationId));
        return publishedTargets(entity);
    }

    /** 先按应用授权和可选的实体编码查询，再展开匹配实体的发布资源。打开时仍会校验 Flow 用户权限。 */
    @Override
    @Transactional(readOnly = true)
    public List<Entity> listResources(String applicationId, long applicationVersion, String entityCode) {
        var grants = mapper.activeCatalogGrants(applicationId, applicationVersion,
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), entityCode);
        if (grants.isEmpty()) return List.of();

        var byEntity = grants.stream().collect(Collectors.groupingBy(CatalogGrant::entityCode,
                LinkedHashMap::new, Collectors.toList()));
        var entityCodes = List.copyOf(byEntity.keySet());
        var lists = mapper.catalogLists(entityCodes).stream().collect(Collectors.groupingBy(CatalogOption::entityCode));
        var forms = mapper.catalogForms(entityCodes).stream().collect(Collectors.groupingBy(CatalogOption::entityCode));
        return byEntity.entrySet().stream().map(entry -> {
            String code = entry.getKey();
            var entityGrants = entry.getValue();
            var resources = new ArrayList<Resource>();
            appendResources(resources, lists.getOrDefault(code, List.of()), entityGrants, Surface.LIST, "list:" + code + ":");
            appendResources(resources, forms.getOrDefault(code, List.of()), entityGrants, Surface.FORM, "form:");
            return new Entity(code, entityGrants.get(0).entityName(), List.copyOf(resources));
        }).toList();
    }

    private static void appendResources(List<Resource> resources, List<CatalogOption> published,
            List<CatalogGrant> grants, Surface surface, String prefix) {
        // 整体授权也按入口种类生效，列表授权不能带出同一实体的表单。
        var allowed = grants.stream().filter(grant -> surface.name().equals(grant.surface()))
                .map(CatalogGrant::resourceTarget).collect(Collectors.toSet());
        boolean all = allowed.contains(ALL);
        for (CatalogOption option : published) {
            String target = prefix + option.id();
            if (all || allowed.contains(target)) {
                resources.add(new Resource(target, option.name(), surface));
            }
        }
    }

    /**
     * 以一次完整保存替换清单。空目标表示授权整个实体；密钥和来源变更使该应用的既有授权会话失效。
     * @param applicationId 已注册的接入系统
     * @param change 期望版本、接入设置和每个实体授权的已发布资源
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
        var desired = desiredGrants(applicationId, change.rules());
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
            String status = desired.remove(grant.id()) == null ? "DISABLED" : "ACTIVE";
            if (!status.equals(grant.status()) || (settingsChanged && "ACTIVE".equals(status))) {
                mapper.updateGrant(grant.id(), status, actor.userId());
            }
        }
        desired.values().forEach(grant -> {
            mapper.insertView(grant.id(), grant.surface());
            mapper.insertGrant(grant.id(), applicationId, grant.entityCode(), grant.resourceTarget(),
                    "LIST".equals(grant.surface()) ? "[\"LIST_QUERY\"]" : "[\"RECORD_CREATE\",\"RECORD_VIEW\"]",
                    actor.userId());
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

    private List<Target> publishedTargets(String entity) {
        requirePublishedEntity(entity);
        var targets = new ArrayList<Target>();
        mapper.publishedLists(entity).forEach(row -> targets.add(new Target("list:" + entity + ":" + row.id(), row.name())));
        mapper.publishedForms(entity).forEach(row -> targets.add(new Target("form:" + row.id(), row.name())));
        return targets;
    }

    private Map<String, Grant> desiredGrants(String applicationId, List<Rule> rules) {
        var entities = new java.util.HashSet<String>();
        var result = new LinkedHashMap<String, Grant>();
        for (Rule rule : rules) {
            if (!entities.add(rule.entityCode())) {
                throw invalid("同一实体只允许配置一次");
            }
            if (rule.targets().isEmpty()) {
                requirePublishedEntity(rule.entityCode());
                // 给两类入口各分配一个运行授权。完整资源坐标仍写入每次打开的运行快照。
                add(result, applicationId, rule.entityCode(), ALL, true);
                add(result, applicationId, rule.entityCode(), ALL, false);
            } else {
                var published = publishedTargets(rule.entityCode()).stream().map(Target::target).collect(Collectors.toSet());
                if (!published.containsAll(rule.targets())) {
                    throw invalid("资源必须属于所选实体，并且已发布");
                }
                rule.targets().forEach(target -> add(result, applicationId, rule.entityCode(), target, target.startsWith("list:")));
            }
        }
        return result;
    }

    private static void add(Map<String, Grant> grants, String application, String entity, String target, boolean list) {
        String key = EmbedDirectTarget.viewKey(application, entity, target, list);
        grants.put(key, new Grant(key, entity, target, list ? "LIST" : "FORM", "ACTIVE"));
    }

    private static Configuration configuration(Setting setting, List<Grant> grants) {
        var settings = setting == null ? new Settings(0, null, null, false)
                : new Settings(setting.editVersion(), setting.sourceCode(), setting.parentOrigin(), true);
        var byEntity = new LinkedHashMap<String, List<String>>();
        for (Grant grant : grants) {
            if ("ACTIVE".equals(grant.status())) {
                var targets = byEntity.computeIfAbsent(grant.entityCode(), ignored -> new ArrayList<>());
                if (!ALL.equals(grant.resourceTarget())) targets.add(grant.resourceTarget());
            }
        }
        return new Configuration(settings, byEntity.entrySet().stream()
                .map(entry -> new Rule(entry.getKey(), List.copyOf(entry.getValue()))).toList());
    }

    private static void requireApplication(String id) {
        if (id == null) throw new EmbedManagementException(404, "EMBED_APPLICATION_INVALID", "接入系统不存在或已吊销");
    }

    private static EmbedManagementException invalid(String message) {
        return new EmbedManagementException(422, "EMBED_CONFIGURATION_INVALID", message);
    }

    public record Change(long expectedVersion, String sourceCode, String parentOrigin, String identityKey, List<Rule> rules) {
        @Override
        public String toString() {
            return "Change[expectedVersion=" + expectedVersion + "]";
        }
    }
    public record Rule(String entityCode, List<String> targets) {}
    public record Target(String target, String name) {}
    public record Settings(long version, String sourceCode, String parentOrigin, boolean keyConfigured) {}
    public record Configuration(Settings settings, List<Rule> rules) {}
}
