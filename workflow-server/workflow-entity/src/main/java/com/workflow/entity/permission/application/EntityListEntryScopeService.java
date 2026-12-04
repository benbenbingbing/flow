package com.workflow.entity.permission.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.authorization.application.CurrentUserRoleService;
import com.workflow.admin.security.context.UserContext;
import com.workflow.entity.list.infrastructure.persistence.mapper.EntityListConfigMapper;
import com.workflow.entity.permission.api.response.EntityListScopePolicyDTO;
import com.workflow.entity.permission.infrastructure.persistence.mapper.EntityListEntryScopeMapper;
import com.workflow.entity.permission.infrastructure.persistence.record.EntityListEntryScope;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class EntityListEntryScopeService {
    private final EntityListEntryScopeMapper entries;
    private final EntityListConfigMapper lists;
    private final EntityListScopeService scopes;
    private final EntityListScopeAuditService audit;
    private final CurrentUserRoleService roles;
    private final ObjectMapper mapper;

    public enum Type { MENU, FORM_FIELD, FORM_BUTTON, LIST_BUTTON, COMPOSITION, EXCEL, EMBED }

    public record Entry(Type ownerType, String ownerId, String entryKey) {
        public Entry {
            Objects.requireNonNull(ownerType, "入口类型不能为空");
            if (ownerId == null || ownerId.isBlank() || ownerId.length() > 64
                    || entryKey == null || entryKey.isBlank() || entryKey.length() > 100
                    || ownerId.contains("\n") || entryKey.contains("\n")) {
                throw new IllegalArgumentException("入口标识无效");
            }
        }

        String id(String entityCode, String listKey) {
            if (entityCode == null || entityCode.isBlank() || entityCode.contains("\n")
                    || listKey == null || listKey.isBlank() || listKey.contains("\n")) {
                throw new IllegalArgumentException("入口目标列表无效");
            }
            String coordinates = String.join("\n", ownerType.name(), ownerId, entryKey, entityCode, listKey);
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(coordinates.getBytes(StandardCharsets.UTF_8)));
            } catch (NoSuchAlgorithmException exception) {
                throw new IllegalStateException(exception);
            }
        }
    }

    public record Selection(String entityCode, String listKey, List<String> policyKeys) { }

    public Configuration get(Entry entry, String entityCode, String listKey) {
        roles.requireAdministrator("仅管理员可以配置入口数据范围");
        return new Configuration(find(entry, entityCode, listKey), availablePolicies(entityCode).stream()
                .map(policy -> new PolicyOption(policy.getPolicyKey(), policy.getPolicyName())).toList());
    }

    public record Configuration(Selection selection, List<PolicyOption> policies) { }
    public record PolicyOption(String policyKey, String policyName) { }

    Selection find(Entry entry, String entityCode, String listKey) {
        return selection(entries.selectById(entry.id(entityCode, listKey)));
    }

    /** 配置界面与保存都读取当前发布快照，避免草稿状态影响可选规则。 */
    private List<EntityListScopePolicyDTO> availablePolicies(String entityCode) {
        var snapshot = scopes.getActiveSnapshot(entityCode);
        return snapshot == null ? List.of() : snapshot.getPolicies().stream()
                .filter(policy -> Integer.valueOf(1).equals(policy.getEnabled()) && policy.getFilterConfig() != null
                        && policy.getFilterConfig().getAudience() != null).toList();
    }

    /** 保存管理员明确选中的发布规则。空选择表示删除覆盖，入口立即使用列表的默认绑定。 */
    @Transactional(rollbackFor = Exception.class)
    public Selection save(Entry entry, Selection request) {
        roles.requireAdministrator("仅管理员可以配置入口数据范围");
        Objects.requireNonNull(request, "入口数据范围不能为空");
        List<String> keys = request.policyKeys() == null ? List.of() : request.policyKeys().stream().distinct().toList();
        String id = entry.id(request.entityCode(), request.listKey());
        var target = lists.findByEntityCodeAndListKey(request.entityCode(), request.listKey());
        // 锁住目标列表的稳定行，串行化同一入口首次保存、重试和恢复默认。
        if (target != null) target = lists.selectByIdForUpdate(target.getId());
        if (keys.isEmpty()) {
            EntityListEntryScope previous = entries.selectById(id);
            if (previous != null) {
                entries.deleteById(id);
                audit.record(previous.getEntityCode(), previous.getListKey(), UserContext.getUserId(),
                        "ENTRY_SCOPE_RESET", "SUCCESS", entry);
            }
            return null;
        }
        if (target == null) {
            throw new IllegalArgumentException("入口目标列表不存在");
        }
        var policies = availablePolicies(request.entityCode());
        for (String key : keys) {
            if (key == null || policies.stream().noneMatch(policy -> key.equals(policy.getPolicyKey()))) {
                throw new IllegalArgumentException("入口权限必须选择本实体已发布并启用的规则");
            }
        }
        EntityListEntryScope record = new EntityListEntryScope();
        record.setId(id);
        record.setOwnerType(entry.ownerType().name());
        record.setOwnerId(entry.ownerId());
        record.setEntryKey(entry.entryKey());
        record.setEntityCode(request.entityCode());
        record.setListKey(request.listKey());
        String policyKeys = write(keys);
        if (policyKeys.length() > 2000) throw new IllegalArgumentException("选中的入口规则过多");
        record.setPolicyKeys(policyKeys);
        entries.insertOrUpdate(record);
        audit.record(request.entityCode(), request.listKey(), UserContext.getUserId(),
                "ENTRY_SCOPE_SAVE", "SUCCESS", entry);
        return selection(record);
    }

    /** 调用方须先从发布配置验证入口及目标，避免浏览器任意选择另一入口的规则。 */
    public EntityListScopeOverride resolveAuthorized(Entry entry, String entityCode, String listKey) {
        Selection selection = find(entry, entityCode, listKey);
        if (selection == null) {
            return null;
        }
        if (!Objects.equals(entityCode, selection.entityCode()) || !Objects.equals(listKey, selection.listKey())) {
            throw new IllegalArgumentException("入口数据权限的目标已变更，请重新配置");
        }
        return new EntityListScopeOverride(entityCode, listKey, selection.policyKeys());
    }

    private Selection selection(EntityListEntryScope record) {
        if (record == null) return null;
        try {
            List<String> keys = mapper.readValue(record.getPolicyKeys(), new TypeReference<>() { });
            if (keys == null || keys.isEmpty() || keys.stream().anyMatch(key -> key == null || key.isBlank())) {
                throw new IllegalStateException("入口规则为空");
            }
            return new Selection(record.getEntityCode(), record.getListKey(), List.copyOf(keys));
        } catch (Exception exception) {
            throw new IllegalStateException("入口数据权限配置损坏", exception);
        }
    }

    private String write(List<String> keys) {
        try {
            String result = mapper.writeValueAsString(keys);
            if (result.length() > 2000) throw new IllegalArgumentException("入口权限规则数量过多");
            return result;
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalStateException("序列化入口权限规则失败", exception);
        }
    }
}
