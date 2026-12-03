package com.workflow.entity.definition.application;

import com.workflow.core.result.PageRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.workflow.admin.identity.group.infrastructure.persistence.record.SysGroup;
import com.workflow.admin.organization.infrastructure.persistence.record.SysOrganization;
import com.workflow.admin.authorization.role.infrastructure.persistence.record.SysRole;
import com.workflow.admin.authorization.menu.infrastructure.persistence.record.SysMenu;
import com.workflow.admin.identity.user.infrastructure.persistence.record.SysUser;
import com.workflow.admin.dictionary.infrastructure.persistence.record.SysDict;
import com.workflow.admin.dictionary.infrastructure.persistence.record.SysDictItem;
import com.workflow.admin.authorization.application.PermissionUtil;
import com.workflow.core.error.ForbiddenException;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.organization.infrastructure.persistence.mapper.SysOrganizationMapper;
import com.workflow.admin.authorization.role.infrastructure.persistence.mapper.SysRoleMapper;
import com.workflow.admin.authorization.menu.infrastructure.persistence.mapper.SysMenuMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import com.workflow.admin.dictionary.infrastructure.persistence.mapper.SysDictMapper;
import com.workflow.admin.dictionary.infrastructure.persistence.mapper.SysDictItemMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 系统实体服务
 * 用于查询系统内置实体（用户、部门、角色、用户组）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemEntityService {

    /**
     * 表单/审批运行态引用类型。选择器只返回公开展示字段，用户列表包含所属组织和部门名称。
     * 已登录即可读取，不能再要求组织/用户/角色后台管理权限。
     */
    private static final Set<String> RUNTIME_SELECTOR_TYPES =
            Set.of("USER", "DEPT", "ROLE", "GROUP");

    private final SysUserMapper userMapper;
    private final SysOrganizationMapper organizationMapper;
    private final SysRoleMapper roleMapper;
    private final SysGroupMapper groupMapper;
    private final SysMenuMapper menuMapper;
    private final SysDictMapper dictMapper;
    private final SysDictItemMapper dictItemMapper;

    /**
     * 查询系统实体列表
     *
     * @param entityType 实体类型（USER/DEPT/ROLE/GROUP）
     * @param keyword    搜索关键词
     * @param pageNum    页码
     * @param pageSize   每页数量
     * @return 分页结果
     */
    public Map<String, Object> selectList(String entityType, String keyword, int pageNum, int pageSize) {
        return selectList(entityType, keyword, pageNum, pageSize, false);
    }

    /**
     * 分页查询系统实体。流程设计可限制角色和用户组的新增选择；
     * 批量回显独立于此筛选，已有停用记录仍可辨认和移除。
     *
     * @param entityType 系统实体类型
     * @param keyword 名称或编码搜索词
     * @param pageNum 从 1 开始的页码
     * @param pageSize 所需页大小
     * @param enabledOnly 是否仅查询启用的角色和用户组
     * @return 当前页记录与总数
     */
    public Map<String, Object> selectList(
            String entityType, String keyword, int pageNum, int pageSize, boolean enabledOnly) {
        requirePermission(entityType);
        PageRequest page = PageRequest.normalize(pageNum, pageSize, 10, 100);
        Selection selection = switch (entityType.toUpperCase(Locale.ROOT)) {
            case "USER" -> selectUserList(keyword, page);
            case "DEPT" -> selectDeptList(keyword, page);
            case "ROLE" -> selectRoleList(keyword, page, enabledOnly);
            case "GROUP" -> selectGroupList(keyword, page, enabledOnly);
            case "MENU" -> selectMenuList(keyword, page);
            case "DICT" -> selectDictList(keyword, page);
            case "DICT_ITEM" -> selectDictItemList(keyword, page);
            default -> throw new IllegalArgumentException("未知的系统实体类型: " + entityType);
        };

        Map<String, Object> result = new HashMap<>();
        result.put("records", selection.records());
        result.put("total", selection.total());
        result.put("pageNum", page.pageNumber());
        result.put("pageSize", page.pageSize());
        return result;
    }

    /**
     * 根据ID查询系统实体
     *
     * @param entityType 实体类型标识，决定后续ID采用的处理分支
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return ID键值结果，供调用方继续处理
     */
    public Map<String, Object> selectById(String entityType, String id) {
        requirePermission(entityType);
        if (id == null || id.isEmpty()) {
            return null;
        }

        switch (entityType.toUpperCase()) {
            case "USER":
                SysUser user = userMapper.selectById(id);
                return user != null ? convertUser(user) : null;
            case "DEPT":
                SysOrganization dept = organizationMapper.selectById(id);
                return dept != null ? convertDept(dept) : null;
            case "ROLE":
                SysRole role = roleMapper.selectById(id);
                return role != null ? convertRole(role) : null;
            case "GROUP":
                SysGroup group = groupMapper.selectById(id);
                return group != null ? convertGroup(group) : null;
            case "MENU":
                SysMenu menu = menuMapper.selectById(id);
                return menu != null ? convertMenu(menu) : null;
            case "DICT":
                SysDict dict = dictMapper.selectById(id);
                return dict != null ? convertDict(dict) : null;
            case "DICT_ITEM":
                SysDictItem dictItem =
                        dictItemMapper.selectById(id);
                return dictItem != null
                        ? convertDictItem(dictItem) : null;
            default:
                return null;
        }
    }

    /**
     * 批量查询系统实体
     *
     * @param entityType 实体类型标识，决定后续系统实体批次采用的处理分支
     * @param ids ID 集合，供本方法查询系统实体批次时使用
     * @return 系统实体集合，供调用方遍历或展示
     */
    public List<Map<String, Object>> selectBatch(String entityType, List<String> ids) {
        return selectBatch(entityType, ids, "id");
    }

    /**
     * 按 ID 或业务编码批量查询系统实体，并保持调用方的值顺序。
     *
     * @param entityType 实体类型标识，决定后续系统实体批次采用的处理分支
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param valueKey 值键，后续用于授权校验、关联或幂等去重
     * @return 系统实体集合，供调用方遍历或展示
     */
    public List<Map<String, Object>> selectBatch(
            String entityType,
            List<String> values,
            String valueKey) {
        requirePermission(entityType);
        List<String> normalizedValues = normalizeSelectionValues(values);
        if (normalizedValues.isEmpty()) {
            return List.of();
        }

        String normalizedValueKey = normalizeValueKey(valueKey);
        List<Map<String, Object>> records = switch (
                entityType.toUpperCase(Locale.ROOT)) {
            case "USER" -> selectUsersByValues(
                    normalizedValues,
                    normalizedValueKey);
            case "DEPT" -> selectDepartmentsByValues(
                    normalizedValues,
                    normalizedValueKey);
            case "ROLE" -> selectRolesByValues(
                    normalizedValues,
                    normalizedValueKey);
            case "GROUP" -> selectGroupsByValues(
                    normalizedValues,
                    normalizedValueKey);
            case "MENU" -> selectMenusByValues(
                    normalizedValues,
                    normalizedValueKey);
            case "DICT" -> selectDictionariesByValues(
                    normalizedValues,
                    normalizedValueKey);
            case "DICT_ITEM" -> selectDictionaryItemsByValues(
                    normalizedValues,
                    normalizedValueKey);
            default -> throw new IllegalArgumentException(
                    "未知的系统实体类型: " + entityType);
        };

        Map<String, Map<String, Object>> recordsByValue = records.stream()
                .filter(record -> record.get(normalizedValueKey) != null)
                .collect(Collectors.toMap(
                        record -> String.valueOf(
                                record.get(normalizedValueKey)),
                        record -> record,
                        (first, ignored) -> first));

        return normalizedValues.stream()
                .map(recordsByValue::get)
                .filter(Objects::nonNull)
                .toList();
    }

    // ========== 私有方法 ==========

    /**
     * 规范化选择值集合；输出作为后续校验或处理的输入。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @return 系统实体集合，供调用方遍历或展示
     */
    private List<String> normalizeSelectionValues(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
    }

    /**
     * 规范化值键；输出作为后续校验或处理的输入。
     *
     * @param valueKey 值键，后续用于授权校验、关联或幂等去重
     * @return 规范化后的值键文本，供调用方比较或展示
     * @throws IllegalArgumentException 输入参数或目标数据不满足方法前置条件时抛出
     */
    private String normalizeValueKey(String valueKey) {
        String normalized = StringUtils.hasText(valueKey)
                ? valueKey.trim().toLowerCase(Locale.ROOT)
                : "id";
        if (!Set.of("id", "code").contains(normalized)) {
            throw new IllegalArgumentException(
                    "系统实体选择器不支持的取值字段: " + valueKey);
        }
        return normalized;
    }

    /**
     * 查询用户集合值集合；查询结果供调用方展示或继续处理。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param valueKey 值键，后续用于授权校验、关联或幂等去重
     * @return 系统实体集合，供调用方遍历或展示
     */
    private List<Map<String, Object>> selectUsersByValues(
            List<String> values,
            String valueKey) {
        LambdaQueryWrapper<SysUser> query = new LambdaQueryWrapper<>();
        if ("code".equals(valueKey)) {
            query.in(SysUser::getUsername, values);
        } else {
            query.in(SysUser::getId, values);
        }
        return userMapper.selectList(query).stream()
                .map(this::convertUser)
                .toList();
    }

    /**
     * 查询{@code departments}值集合；查询结果供调用方展示或继续处理。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param valueKey 值键，后续用于授权校验、关联或幂等去重
     * @return 系统实体集合，供调用方遍历或展示
     */
    private List<Map<String, Object>> selectDepartmentsByValues(
            List<String> values,
            String valueKey) {
        LambdaQueryWrapper<SysOrganization> query =
                new LambdaQueryWrapper<>();
        if ("code".equals(valueKey)) {
            query.in(SysOrganization::getOrgCode, values);
        } else {
            query.in(SysOrganization::getId, values);
        }
        return organizationMapper.selectList(query).stream()
                .map(this::convertDept)
                .toList();
    }

    /**
     * 查询角色集合值集合；查询结果供调用方展示或继续处理。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param valueKey 值键，后续用于授权校验、关联或幂等去重
     * @return 系统实体集合，供调用方遍历或展示
     */
    private List<Map<String, Object>> selectRolesByValues(
            List<String> values,
            String valueKey) {
        LambdaQueryWrapper<SysRole> query = new LambdaQueryWrapper<>();
        if ("code".equals(valueKey)) {
            query.in(SysRole::getRoleCode, values);
        } else {
            query.in(SysRole::getId, values);
        }
        return roleMapper.selectList(query).stream()
                .map(this::convertRole)
                .toList();
    }

    /**
     * 查询分组集合值集合；查询结果供调用方展示或继续处理。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param valueKey 值键，后续用于授权校验、关联或幂等去重
     * @return 系统实体集合，供调用方遍历或展示
     */
    private List<Map<String, Object>> selectGroupsByValues(
            List<String> values,
            String valueKey) {
        LambdaQueryWrapper<SysGroup> query = new LambdaQueryWrapper<>();
        if ("code".equals(valueKey)) {
            query.in(SysGroup::getGroupCode, values);
        } else {
            query.in(SysGroup::getId, values);
        }
        return groupMapper.selectList(query).stream()
                .map(this::convertGroup)
                .toList();
    }

    /**
     * 查询菜单集合值集合；查询结果供调用方展示或继续处理。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param valueKey 值键，后续用于授权校验、关联或幂等去重
     * @return 系统实体集合，供调用方遍历或展示
     */
    private List<Map<String, Object>> selectMenusByValues(
            List<String> values,
            String valueKey) {
        LambdaQueryWrapper<SysMenu> query =
                new LambdaQueryWrapper<>();
        if ("code".equals(valueKey)) {
            query.in(SysMenu::getPath, values);
        } else {
            query.in(SysMenu::getId, values);
        }
        return menuMapper.selectList(query).stream()
                .map(this::convertMenu)
                .toList();
    }

    /**
     * 查询{@code dictionaries}值集合；查询结果供调用方展示或继续处理。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param valueKey 值键，后续用于授权校验、关联或幂等去重
     * @return 系统实体集合，供调用方遍历或展示
     */
    private List<Map<String, Object>> selectDictionariesByValues(
            List<String> values,
            String valueKey) {
        LambdaQueryWrapper<SysDict> query =
                new LambdaQueryWrapper<>();
        if ("code".equals(valueKey)) {
            query.in(SysDict::getDictCode, values);
        } else {
            query.in(SysDict::getId, values);
        }
        return dictMapper.selectList(query).stream()
                .map(this::convertDict)
                .toList();
    }

    /**
     * 查询{@code dictionary}条目值集合；查询结果供调用方展示或继续处理。
     *
     * @param values 待写入的列值映射，后续作为绑定参数生成插入语句
     * @param valueKey 值键，后续用于授权校验、关联或幂等去重
     * @return 系统实体集合，供调用方遍历或展示
     */
    private List<Map<String, Object>> selectDictionaryItemsByValues(
            List<String> values,
            String valueKey) {
        LambdaQueryWrapper<SysDictItem> query =
                new LambdaQueryWrapper<>();
        if ("code".equals(valueKey)) {
            query.in(SysDictItem::getItemCode, values);
        } else {
            query.in(SysDictItem::getId, values);
        }
        return dictItemMapper.selectList(query).stream()
                .map(this::convertDictItem)
                .toList();
    }

    /**
     * 分页查询可选用户，并补齐默认选择弹窗展示的所属组织和部门名称。
     *
     * @param keyword 匹配用户名或昵称的搜索词
     * @param page 分页参数
     * @return 用户分页记录与总数，未设置或不存在的组织部门名称为空
     */
    private Selection selectUserList(String keyword, PageRequest page) {
        LambdaQueryWrapper<SysUser> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            query.and(wrapper -> wrapper.like(SysUser::getUsername, keyword)
                    .or()
                    .like(SysUser::getNickname, keyword));
        }
        Page<SysUser> result = userMapper.selectPage(new Page<>(page.pageNumber(), page.pageSize()), query);
        List<SysUser> users = result.getRecords();
        Map<String, String> unitNames = loadUserMembershipNames(users);
        List<Map<String, Object>> records = users.stream().map(user -> {
            Map<String, Object> record = convertUser(user);
            record.put("orgName", unitNames.get(user.getOrgId()));
            record.put("deptName", unitNames.get(user.getDeptId()));
            return record;
        }).toList();
        return new Selection(records, result.getTotal());
    }

    /**
     * 批量解析当前页的组织部门名称，避免为每个用户单独查询归属信息。
     *
     * @param users 当前页的可选用户
     * @return 组织部门 ID 到展示名称的映射
     */
    private Map<String, String> loadUserMembershipNames(List<SysUser> users) {
        // 组织与部门共用组织表，合并两类 ID 后只查询当前页涉及的单位。
        Set<String> unitIds = new HashSet<>();
        for (SysUser user : users) {
            if (StringUtils.hasText(user.getOrgId())) {
                unitIds.add(user.getOrgId());
            }
            if (StringUtils.hasText(user.getDeptId())) {
                unitIds.add(user.getDeptId());
            }
        }
        Map<String, String> unitNames = new HashMap<>();
        if (!unitIds.isEmpty()) {
            organizationMapper.selectByIds(unitIds)
                    .forEach(unit -> unitNames.put(unit.getId(), unit.getOrgName()));
        }
        return unitNames;
    }

    /**
     * 查询部门列表；查询结果供调用方展示或继续处理。
     *
     * @param keyword 关键字，作为 {@code query.and} 的输入影响后续处理
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @return 查询后的部门列表结果，供调用方继续处理
     */
    private Selection selectDeptList(String keyword, PageRequest page) {
        LambdaQueryWrapper<SysOrganization> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            query.and(wrapper -> wrapper.like(SysOrganization::getOrgName, keyword)
                    .or()
                    .like(SysOrganization::getOrgCode, keyword));
        }
        Page<SysOrganization> result = organizationMapper.selectPage(new Page<>(page.pageNumber(), page.pageSize()), query);
        return new Selection(result.getRecords().stream().map(this::convertDept).toList(), result.getTotal());
    }

    /**
     * 查询角色列表；查询结果供调用方展示或继续处理。
     *
     * @param keyword 关键字，作为 {@code query.and} 的输入影响后续处理
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param enabledOnly 仅允许选择启用角色时用于过滤查询
     * @return 查询后的角色列表结果，供调用方继续处理
     */
    private Selection selectRoleList(String keyword, PageRequest page, boolean enabledOnly) {
        LambdaQueryWrapper<SysRole> query = new LambdaQueryWrapper<SysRole>()
                .eq(enabledOnly, SysRole::getStatus, SysRole.Status.ENABLED.getValue())
                .orderByAsc(SysRole::getRoleCode, SysRole::getId);
        if (StringUtils.hasText(keyword)) {
            query.and(wrapper -> wrapper.like(SysRole::getRoleName, keyword)
                    .or()
                    .like(SysRole::getRoleCode, keyword));
        }
        Page<SysRole> result = roleMapper.selectPage(new Page<>(page.pageNumber(), page.pageSize()), query);
        return new Selection(result.getRecords().stream().map(this::convertRole).toList(), result.getTotal());
    }

    /**
     * 查询分组列表；查询结果供调用方展示或继续处理。
     *
     * @param keyword 关键字，作为 {@code query.and} 的输入影响后续处理
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @param enabledOnly 仅允许选择启用用户组时用于过滤查询
     * @return 查询后的分组列表结果，供调用方继续处理
     */
    private Selection selectGroupList(String keyword, PageRequest page, boolean enabledOnly) {
        LambdaQueryWrapper<SysGroup> query = new LambdaQueryWrapper<SysGroup>()
                .eq(enabledOnly, SysGroup::getStatus, SysGroup.Status.ENABLED.getValue())
                .orderByAsc(SysGroup::getGroupCode, SysGroup::getId);
        if (StringUtils.hasText(keyword)) {
            query.and(wrapper -> wrapper.like(SysGroup::getGroupName, keyword)
                    .or()
                    .like(SysGroup::getGroupCode, keyword));
        }
        Page<SysGroup> result = groupMapper.selectPage(new Page<>(page.pageNumber(), page.pageSize()), query);
        return new Selection(result.getRecords().stream().map(this::convertGroup).toList(), result.getTotal());
    }

    /**
     * 查询菜单列表；查询结果供调用方展示或继续处理。
     *
     * @param keyword 关键字，作为 {@code query.and} 的输入影响后续处理
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @return 查询后的菜单列表结果，供调用方继续处理
     */
    private Selection selectMenuList(
            String keyword,
            PageRequest page) {
        LambdaQueryWrapper<SysMenu> query =
                new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            query.and(wrapper ->
                    wrapper.like(SysMenu::getMenuName, keyword)
                            .or()
                            .like(SysMenu::getPath, keyword)
                            .or()
                            .like(SysMenu::getPerm, keyword));
        }
        Page<SysMenu> result = menuMapper.selectPage(
                new Page<>(page.pageNumber(), page.pageSize()),
                query);
        return new Selection(
                result.getRecords().stream()
                        .map(this::convertMenu).toList(),
                result.getTotal());
    }

    /**
     * 查询字典列表；查询结果供调用方展示或继续处理。
     *
     * @param keyword 关键字，作为 {@code query.and} 的输入影响后续处理
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @return 查询后的字典列表结果，供调用方继续处理
     */
    private Selection selectDictList(
            String keyword,
            PageRequest page) {
        LambdaQueryWrapper<SysDict> query =
                new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            query.and(wrapper ->
                    wrapper.like(SysDict::getDictName, keyword)
                            .or()
                            .like(SysDict::getDictCode, keyword));
        }
        Page<SysDict> result = dictMapper.selectPage(
                new Page<>(page.pageNumber(), page.pageSize()),
                query);
        return new Selection(
                result.getRecords().stream()
                        .map(this::convertDict).toList(),
                result.getTotal());
    }

    /**
     * 查询字典条目列表；查询结果供调用方展示或继续处理。
     *
     * @param keyword 关键字，作为 {@code query.and} 的输入影响后续处理
     * @param page 分页参数，用于限制后续查询范围和返回数量
     * @return 查询后的字典条目列表结果，供调用方继续处理
     */
    private Selection selectDictItemList(
            String keyword,
            PageRequest page) {
        LambdaQueryWrapper<SysDictItem> query =
                new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            query.and(wrapper ->
                    wrapper.like(
                                    SysDictItem::getItemLabel,
                                    keyword)
                            .or()
                            .like(
                                    SysDictItem::getItemCode,
                                    keyword)
                            .or()
                            .like(
                                    SysDictItem::getItemValue,
                                    keyword));
        }
        Page<SysDictItem> result = dictItemMapper.selectPage(
                new Page<>(page.pageNumber(), page.pageSize()),
                query);
        return new Selection(
                result.getRecords().stream()
                        .map(this::convertDictItem).toList(),
                result.getTotal());
    }

    /**
     * 封装选择的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param records 记录集合，保存在对象中供后续校验、查询或展示
     * @param total 总数，保存在对象中供后续校验、查询或展示
     */
    private record Selection(List<Map<String, Object>> records, long total) {
    }

    // ========== 转换方法 ==========

    /**
     * 转换用户；输出作为后续校验或处理的输入。
     *
     * @param user 目标用户信息，后续用于权限计算或业务规则判断
     * @return 用户键值结果，供调用方继续处理
     */
    private Map<String, Object> convertUser(SysUser user) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", user.getId());
        map.put("name", user.getNickname() != null ? user.getNickname() : user.getUsername());
        map.put("code", user.getUsername());
        map.put("status", user.getStatus());
        map.put("entityType", "USER");
        return map;
    }

    /**
     * 转换部门；输出作为后续校验或处理的输入。
     *
     * @param dept 部门，作为 {@code map.put} 的输入影响后续处理
     * @return 部门键值结果，供调用方继续处理
     */
    private Map<String, Object> convertDept(SysOrganization dept) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", dept.getId());
        map.put("name", dept.getOrgName());
        map.put("code", dept.getOrgCode());
        map.put("status", dept.getStatus());
        map.put("entityType", "DEPT");
        return map;
    }

    /**
     * 转换角色；输出作为后续校验或处理的输入。
     *
     * @param role 角色，作为 {@code map.put} 的输入影响后续处理
     * @return 角色键值结果，供调用方继续处理
     */
    private Map<String, Object> convertRole(SysRole role) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", role.getId());
        map.put("name", role.getRoleName());
        map.put("code", role.getRoleCode());
        map.put("status", role.getStatus());
        map.put("entityType", "ROLE");
        return map;
    }

    /**
     * 转换分组；输出作为后续校验或处理的输入。
     *
     * @param group 分组，作为 {@code map.put} 的输入影响后续处理
     * @return 分组键值结果，供调用方继续处理
     */
    private Map<String, Object> convertGroup(SysGroup group) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", group.getId());
        map.put("name", group.getGroupName());
        map.put("code", group.getGroupCode());
        map.put("status", group.getStatus());
        map.put("entityType", "GROUP");
        return map;
    }

    /**
     * 转换菜单；输出作为后续校验或处理的输入。
     *
     * @param menu 菜单，作为 {@code map.put} 的输入影响后续处理
     * @return 菜单键值结果，供调用方继续处理
     */
    private Map<String, Object> convertMenu(SysMenu menu) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", menu.getId());
        map.put("name", menu.getMenuName());
        map.put("code", StringUtils.hasText(menu.getPath())
                ? menu.getPath() : menu.getPerm());
        map.put("status", menu.getStatus());
        map.put("entityType", "MENU");
        return map;
    }

    /**
     * 转换字典；输出作为后续校验或处理的输入。
     *
     * @param dict 字典，作为 {@code map.put} 的输入影响后续处理
     * @return 字典键值结果，供调用方继续处理
     */
    private Map<String, Object> convertDict(SysDict dict) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", dict.getId());
        map.put("name", dict.getDictName());
        map.put("code", dict.getDictCode());
        map.put("status", dict.getStatus());
        map.put("entityType", "DICT");
        return map;
    }

    /**
     * 转换字典条目；输出作为后续校验或处理的输入。
     *
     * @param item 条目，作为 {@code map.put} 的输入影响后续处理
     * @return 字典条目键值结果，供调用方继续处理
     */
    private Map<String, Object> convertDictItem(
            SysDictItem item) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", item.getId());
        map.put("name", item.getItemLabel());
        map.put("code", item.getItemCode());
        map.put("status", item.getStatus());
        map.put("entityType", "DICT_ITEM");
        return map;
    }

    /**
     * 校验系统实体读取权限。
     * USER/DEPT/ROLE/GROUP 供运行态选择器回显和选人，已登录即可；
     * MENU/DICT 仍属于后台配置数据，继续要求对应管理权限。
     *
     * @param entityType 实体类型标识，决定后续权限采用的处理分支
     */
    private void requirePermission(String entityType) {
        String normalized = entityType.toUpperCase(Locale.ROOT);
        if (RUNTIME_SELECTOR_TYPES.contains(normalized)) {
            return;
        }
        String permission = switch (normalized) {
            case "MENU" -> "system:menu:view";
            case "DICT", "DICT_ITEM" ->
                    "system:dictionary:view";
            default -> throw new IllegalArgumentException(
                    "未知的系统实体类型: " + entityType);
        };
        Set<String> permissions =
                PermissionUtil.getCurrentUserPermissions();
        if (!permissions.contains("*")
                && !permissions.contains(permission)) {
            throw new ForbiddenException(
                    "没有权限查看系统引用数据: "
                            + permission);
        }
    }
}
