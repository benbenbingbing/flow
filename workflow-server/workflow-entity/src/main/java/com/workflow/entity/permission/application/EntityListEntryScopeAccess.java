package com.workflow.entity.permission.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.admin.authorization.application.CurrentUserRoleService;
import com.workflow.admin.authorization.application.PermissionUtil;
import com.workflow.admin.authorization.menu.infrastructure.persistence.mapper.SysMenuMapper;
import com.workflow.admin.authorization.menu.infrastructure.persistence.record.SysMenu;
import com.workflow.admin.security.context.UserContext;
import com.workflow.core.error.ForbiddenException;
import com.workflow.entity.data.application.EntityDataDynamicService;
import com.workflow.entity.definition.infrastructure.persistence.mapper.EntityDefinitionMapper;
import com.workflow.entity.excel.runtime.EntityExcelRuntimeResolver;
import com.workflow.entity.form.api.request.FormActionResolveRequest;
import com.workflow.entity.form.application.EntityFormActionService;
import com.workflow.entity.list.infrastructure.persistence.mapper.EntityListConfigMapper;
import com.workflow.entity.permission.application.EntityListEntryScopeService.Entry;
import com.workflow.entity.ui.api.request.UiViewCompositionResolveRequest;
import com.workflow.entity.ui.application.UiConfigReleaseService;
import com.workflow.entity.ui.application.UiViewCompositionRuntimeService;
import com.workflow.port.entity.model.ui.UiRuntimePurpose;
import com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** HTTP 只携带入口坐标，由服务端重新验证入口、目标及用户权限后决定是否使用覆盖。 */
@Service
@RequiredArgsConstructor
public class EntityListEntryScopeAccess {
    public static final String HEADER = "X-List-Scope-Entry";
    private final ObjectMapper mapper;
    private final EntityListEntryScopeService scopes;
    private final SysMenuMapper menus;
    private final CurrentUserRoleService roles;
    private final EntityListConfigMapper lists;
    private final EntityDefinitionMapper definitions;
    private final ObjectProvider<UiConfigReleaseService> releases;
    private final ObjectProvider<UiViewCompositionRuntimeService> compositions;
    private final ObjectProvider<EntityFormActionService> formActions;
    private final ObjectProvider<EntityDataDynamicService> data;
    private final ObjectProvider<EntityActionCapabilityService> capabilities;
    private final ObjectProvider<EntityExcelRuntimeResolver> excel;
    private final ThreadLocal<Boolean> authorizing = new ThreadLocal<>();

    public record Source(Entry entry, Map<String, Object> context) {
        public Source { context = context == null ? Map.of() : context; }
    }

    /** 授权入口时可能读取来源行；该读取仍使用其原有权限，禁止递归使用目标的覆盖。 */
    public EntityListScopeOverride resolve(String entityCode, String listKey, String userId) {
        if (Boolean.TRUE.equals(authorizing.get()) || listKey == null || userId == null
                || !Objects.equals(userId, UserContext.getUserId())) return null;
        var root = EmbedDelegatedRequestContext.rootListEntry().orElse(null);
        if (root != null && Objects.equals(root.entityCode(), entityCode) && Objects.equals(root.listKey(), listKey)) {
            return scopes.resolveAuthorized(new Entry(EntityListEntryScopeService.Type.EMBED, root.viewId(), "main"),
                    entityCode, listKey);
        }
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) return null;
        String value = attributes.getRequest().getHeader(HEADER);
        if (value == null) return null;
        if (value.length() > 8192) throw forbidden();
        Source source;
        try {
            source = mapper.readValue(java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8), Source.class);
            if (source == null || source.entry() == null) throw forbidden();
        } catch (Exception exception) {
            throw forbidden();
        }
        return resolveSource(entityCode, listKey, source, userId);
    }

    /** 复核业务上下文保存的入口坐标，供 Excel 和关联内容重放来源授权。 */
    public EntityListScopeOverride resolveSavedSource(String entityCode, String listKey, Object locator) {
        if (locator == null) return null;
        try {
            return resolveSource(entityCode, listKey, mapper.convertValue(locator, Source.class), UserContext.getUserId());
        } catch (IllegalArgumentException exception) {
            throw forbidden();
        }
    }

    private EntityListScopeOverride resolveSource(String entityCode, String listKey, Source source, String userId) {
        if (listKey == null || listKey.isBlank()) return null;
        if (source == null || source.entry() == null || userId == null) throw forbidden();
        boolean nested = Boolean.TRUE.equals(authorizing.get());
        // 关联目标入口重查根记录时允许复核显式菜单。菜单只检查配置和授权，不会再次读取来源行。
        if (nested && source.entry().ownerType() != EntityListEntryScopeService.Type.MENU) return null;
        var selection = scopes.find(source.entry(), entityCode, listKey);
        if (selection == null || !Objects.equals(entityCode, selection.entityCode())
                || !Objects.equals(listKey, selection.listKey())) return null;
        authorizing.set(true);
        try {
            requireListAccess(entityCode, listKey);
            switch (source.entry().ownerType()) {
                case MENU -> requireMenu(source.entry(), entityCode, listKey, userId);
                case FORM_FIELD -> requireFormField(source, entityCode, listKey);
                case FORM_BUTTON -> requireFormButton(source, entityCode, listKey);
                case COMPOSITION -> requireComposition(source, entityCode, listKey);
                case LIST_BUTTON -> requireListButton(source, entityCode, listKey);
                case EXCEL -> requireExcel(source, entityCode, listKey);
                case EMBED -> throw forbidden();
            }
            return new EntityListScopeOverride(entityCode, listKey, selection.policyKeys());
        } finally {
            if (!nested) authorizing.remove();
        }
    }

    private void requireExcel(Source source, String entityCode, String listKey) {
        var plan = excel.getObject().resolve(text(source.context().get("actionContextToken")), "EXPORT");
        var origin = plan.claims().origin();
        if (!EntityExcelRuntimeResolver.hasSelectionDialog(plan.claims())
                || !Objects.equals(origin.getConfigId(), source.entry().ownerId())
                || !Objects.equals(origin.getTargetKey(), source.entry().entryKey())
                || !Objects.equals(entityCode, plan.scheme().entityCode())
                || !Objects.equals(listKey, plan.list().getListKey())) throw forbidden();
    }

    private void requireMenu(Entry entry, String entityCode, String listKey, String userId) {
        SysMenu menu = menus.selectById(entry.ownerId());
        if (menu == null || !"main".equals(entry.entryKey()) || !"C".equals(menu.getMenuType())
                || !SysMenu.Status.ENABLED.getValue().equals(menu.getStatus())
                || !"ENTITY_LIST".equals(menu.getResourceType())
                || !Objects.equals(entityCode, menu.getEntityCode()) || !Objects.equals(listKey, menu.getListKey())
                || !roles.isSuperAdmin() && !menus.selectMenuIdsByUserId(userId).contains(menu.getId())) {
            throw forbidden();
        }
    }

    private void requireComposition(Source source, String entityCode, String listKey) {
        var request = mapper.convertValue(source.context().get("compositionContext"), UiViewCompositionResolveRequest.class);
        if (request == null) throw forbidden();
        var target = compositions.getObject().resolve(request);
        if (!"LIST".equals(target.getTargetContentType()) || !Objects.equals(source.entry().ownerId(), target.getOwnerId())
                || !Objects.equals(source.entry().entryKey(), target.getCompositionKey())
                || !Objects.equals(entityCode, target.getTargetEntityCode())
                || !Objects.equals(listKey, target.getTargetContentKey())) throw forbidden();
    }

    private void requireFormField(Source source, String entityCode, String listKey) {
        var service = releases.getObject();
        Map<String, Object> context = object(source.context().get("runtimeContext"));
        String formId = source.entry().ownerId();
        var form = service.resolveAuthorizedRuntimeFormRelease(formId, text(source.context().get("configHash")), context).form();
        var scope = service.authorizeRuntimeContext(formId, context);
        var definition = definitions.selectById(form.getEntityId());
        if (definition == null) throw forbidden();
        if (scope.purpose() == UiRuntimePurpose.STANDALONE || scope.purpose() == UiRuntimePurpose.NEW_INSTANCE) {
            String recordId = text(context.get("recordId"));
            if (recordId.isBlank()) {
                capabilities.getObject().requireStandardPermission(definition.getEntityCode(), EntityPermissionAction.CREATE);
            } else {
                capabilities.getObject().requireAnyStandardPermission(definition.getEntityCode(),
                        EntityPermissionAction.VIEW, EntityPermissionAction.UPDATE);
                data.getObject().requireAccessibleById(definition.getEntityCode(), recordId, text(context.get("listKey")));
            }
        }
        var field = form.getFields() == null ? null : form.getFields().stream()
                .filter(item -> source.entry().entryKey().equals(item.getId())).findFirst().orElse(null);
        if (field == null || Integer.valueOf(1).equals(field.getIsHidden())) throw forbidden();
        var props = json(field.getComponentProps());
        Map<String, Object> target = object(props.get("pickerList"));
        if (target.isEmpty()) target = object(props.get("subListConfig"));
        if (target.isEmpty()) target = object(props.get("refConfig"));
        String targetList = text(target.get("listKey"));
        if (targetList.isBlank()) targetList = field.getRefListKey();
        String targetId = text(target.get("entityId"));
        if (targetId.isBlank()) targetId = field.getRefEntityId();
        var targetDefinition = targetId == null || targetId.isBlank() ? null : definitions.selectById(targetId);
        if (targetDefinition == null || !Objects.equals(entityCode, targetDefinition.getEntityCode())
                || !Objects.equals(listKey, targetList)) throw forbidden();
    }

    private void requireFormButton(Source source, String entityCode, String listKey) {
        FormActionResolveRequest request = mapper.convertValue(source.context(), FormActionResolveRequest.class);
        request.setFormId(source.entry().ownerId());
        boolean authorized = formActions.getObject().resolve(request).stream().anyMatch(button ->
                source.entry().entryKey().equals(button.getKey()) && button.isVisible() && button.isEnabled()
                        && "open-list".equals(button.getCustomMode())
                        && Objects.equals(entityCode, text(button.getExecution().get("entityCode")))
                        && Objects.equals(listKey, text(button.getExecution().get("listKey"))));
        if (!authorized) throw forbidden();
    }

    private void requireListButton(Source source, String entityCode, String listKey) {
        var list = lists.selectById(source.entry().ownerId());
        if (list == null) throw forbidden();
        requireListAccess(list.getEntityCode(), list.getListKey());
        var published = publishedList(list.getId());
        Map<String, Object> button = java.util.stream.Stream.of(published.getToolbarConfig(), published.getRowActionConfig())
                .filter(Objects::nonNull).flatMap(List::stream)
                .filter(item -> source.entry().entryKey().equals(text(item.get("key"))))
                .findFirst().orElseThrow(EntityListEntryScopeAccess::forbidden);
        if (!"custom".equals(text(button.get("type"))) || !"open-list".equals(text(button.get("customMode")))
                || !Objects.equals(entityCode, text(button.get("targetEntityCode")))
                || !Objects.equals(listKey, text(button.get("targetListKey")))) throw forbidden();
        String recordId = text(source.context().get("recordId"));
        var row = recordId.isBlank() ? null : data.getObject().findAccessibleById(list.getEntityCode(), recordId, list.getListKey());
        if (published.getRowActionConfig() != null && published.getRowActionConfig().contains(button) && row == null) throw forbidden();
        capabilities.getObject().requirePublishedListButton(list.getEntityCode(), source.entry().entryKey(), button, row);
    }

    private void requireListAccess(String entityCode, String listKey) {
        var list = lists.findByEntityCodeAndListKey(entityCode, listKey);
        if (list == null) throw forbidden();
        String permission = publishedList(list.getId()).getAccessPermissionCode();
        if (permission == null || permission.isBlank()) {
            capabilities.getObject().requireStandardPermission(entityCode, EntityPermissionAction.LIST);
        } else if (!PermissionUtil.hasPermission(permission)) throw forbidden();
    }

    private com.workflow.entity.list.api.response.EntityListConfigDTO publishedList(String listId) {
        return releases.getObject().resolveRuntimeList(listId);
    }

    private Map<String, Object> json(String value) {
        if (value == null || value.isBlank()) return Map.of();
        try { return mapper.readValue(value, new TypeReference<>() { }); }
        catch (Exception exception) { throw forbidden(); }
    }

    private Map<String, Object> object(Object value) {
        return value instanceof Map<?, ?> ? mapper.convertValue(value, new TypeReference<>() { }) : Map.of();
    }

    private static String text(Object value) { return Objects.toString(value, ""); }

    private static ForbiddenException forbidden() { return new ForbiddenException("无权使用选定入口的数据范围"); }
}
