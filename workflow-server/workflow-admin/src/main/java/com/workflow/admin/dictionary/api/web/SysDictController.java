package com.workflow.admin.dictionary.api.web;

import com.workflow.core.security.AuthenticatedApi;
import com.workflow.core.security.RequiresPermission;
import com.workflow.port.embed.runtime.annotation.EmbedDelegatedRuntimeApi;

import com.workflow.core.result.PageResult;
import com.workflow.core.result.Result;
import com.workflow.admin.dictionary.infrastructure.persistence.record.SysDict;
import com.workflow.admin.dictionary.infrastructure.persistence.record.SysDictItem;
import com.workflow.admin.dictionary.application.SysDictItemService;
import com.workflow.admin.dictionary.application.SysDictService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 字典管理控制器
 * <p>
 * 提供字典类型的分页/增删改/状态切换，以及字典项的树形查询、增删改、状态切换接口。
 * </p>
 */
@RequiresPermission("system:dictionary:view")
@RestController
@RequestMapping("/api/system/dict")
@RequiredArgsConstructor
public class SysDictController {

    /** 字典类型服务 */
    private final SysDictService dictService;
    /** 字典项服务 */
    private final SysDictItemService dictItemService;

    /**
     * 分页查询字典类型
     *
     * @param pageNum  页码，默认 1
     * @param pageSize 每页条数，默认 10
     * @param dictName 字典名称（模糊匹配，可空）
     * @param dictCode 字典编码（模糊匹配，可空）
     * @return 分页结果
     */
    @GetMapping("/page")
    public Result<PageResult<SysDict>> page(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String dictName,
            @RequestParam(required = false) String dictCode) {
        return Result.success(dictService.getDictPage(pageNum, pageSize, dictName, dictCode));
    }

    /**
     * 查询所有启用的字典
     *
     * @return 启用状态的字典列表
     */
    @GetMapping("/list")
    public Result<List<SysDict>> list() {
        return Result.success(dictService.getEnabledDictList());
    }

    /**
     * 根据ID查询字典
     *
     * @param id 字典ID
     * @return 字典对象
     */
    @GetMapping("/{id}")
    public Result<SysDict> getById(@PathVariable String id) {
        return Result.success(dictService.getById(id));
    }

    /**
     * 按字段保存的数据字典编码读取定义，包含停用的数据字典，便于在绑定锁定后查看和维护。
     *
     * @param dictCode 字段绑定的数据字典编码
     * @return 数据字典定义；不存在时返回 null，由调用方提示绑定异常
     */
    @GetMapping("/code/{dictCode}")
    public Result<SysDict> getByCode(@PathVariable String dictCode) {
        return Result.success(dictService.getByCode(dictCode));
    }

    /**
     * 新增字典类型
     *
     * @param dict 字典对象
     * @return 保存后的字典对象
     */
    @PostMapping
    @RequiresPermission("system:dictionary:manage")
    public Result<SysDict> save(@RequestBody SysDict dict) {
        return Result.success(dictService.saveDict(dict));
    }

    /**
     * 创建字典类型并批量写入字典项
     *
     * @param request 包含字典类型和字典项列表的请求体
     * @return 保存后的字典类型对象
     */
    @PostMapping("/with-items")
    @RequiresPermission("system:dictionary:manage")
    public Result<SysDict> createWithItems(@RequestBody DictWithItemsRequest request) {
        return Result.success(dictService.createWithItems(request.dict(), request.items()));
    }

    /**
     * 更新字典类型
     *
     * @param id   字典ID
     * @param dict 字典对象
     * @return 更新后的字典对象
     */
    @PostMapping("/{id}/update")
    @RequiresPermission("system:dictionary:manage")
    public Result<SysDict> update(@PathVariable String id, @RequestBody SysDict dict) {
        dict.setId(id);
        return Result.success(dictService.saveDict(dict));
    }

    /**
     * 删除字典类型
     *
     * @param id 字典ID
     * @return 操作结果
     */
    @PostMapping("/{id}/delete")
    @RequiresPermission("system:dictionary:manage")
    public Result<Void> delete(@PathVariable String id) {
        dictService.deleteDict(id);
        return Result.success();
    }

    /**
     * 更新字典类型状态
     *
     * @param id     字典ID
     * @param status 状态值（可空，优先取 query 参数）
     * @param body   请求体（status 字段作为兜底）
     * @return 操作结果
     */
    @PostMapping("/{id}/status")
    @RequiresPermission("system:dictionary:manage")
    public Result<Void> updateStatus(@PathVariable String id, 
                                     @RequestParam(required = false) String status,
                                     @RequestBody(required = false) java.util.Map<String, String> body) {
        String finalStatus = status != null ? status : (body != null ? body.get("status") : null);
        if (finalStatus == null) {
            throw new RuntimeException("status参数不能为空");
        }
        dictService.updateStatus(id, finalStatus);
        return Result.success();
    }

    // ==================== 字典项接口 ====================

    /**
     * 根据字典ID查询字典项树
     *
     * @param dictId 字典ID
     * @return 树形结构的字典项列表
     */
    @GetMapping("/item/tree/{dictId}")
    public Result<List<SysDictItem>> getItemTreeByDictId(@PathVariable String dictId) {
        return Result.success(dictItemService.getItemTreeByDictId(dictId));
    }

    /**
     * 根据字典编码查询字典项树。
     * 表单/列表下拉选项会按编码读取，不能要求字典管理权限；登录即可。
     *
     * @param dictCode 字典编码
     * @return 树形结构的字典项列表
     */
    @GetMapping(value = "/item/tree/code/{dictCode}", params = "view!=picker")
    @AuthenticatedApi
    @EmbedDelegatedRuntimeApi(
            value = EmbedDelegatedRuntimeApi.Scope.REFERENCE_READ,
            targetBinding = EmbedDelegatedRuntimeApi.TargetBinding.NONE)
    public Result<List<SysDictItem>> getItemTreeByDictCode(@PathVariable String dictCode) {
        return Result.success(dictItemService.getItemTreeByDictCode(dictCode));
    }

    /**
     * 读取选择器使用的表状态和完整项树。停用表仍返回项，以便已保存的编码能回显名称。
     *
     * @param dictCode 已配置的数据字典编码
     * @return 表是否存在、是否启用和用于候选及回显的字典项
     */
    @GetMapping(value = "/item/tree/code/{dictCode}", params = "view=picker")
    @AuthenticatedApi
    @EmbedDelegatedRuntimeApi(
            value = EmbedDelegatedRuntimeApi.Scope.REFERENCE_READ,
            targetBinding = EmbedDelegatedRuntimeApi.TargetBinding.NONE)
    public Result<PickerDictionary> getPickerDictionary(@PathVariable String dictCode) {
        SysDict dictionary = dictService.getByCode(dictCode);
        if (dictionary == null) return Result.success(new PickerDictionary(false, false, List.of()));
        boolean enabled = SysDict.Status.ENABLED.getValue().equals(dictionary.getStatus());
        return Result.success(new PickerDictionary(true, enabled, dictItemService.getItemTreeByDictId(dictionary.getId())));
    }

    public record PickerDictionary(boolean exists, boolean enabled, List<SysDictItem> items) { }

    /**
     * 新增字典项
     *
     * @param item 字典项对象
     * @return 保存后的字典项对象
     */
    @PostMapping("/item")
    @RequiresPermission("system:dictionary:manage")
    public Result<SysDictItem> saveItem(@RequestBody SysDictItem item) {
        return Result.success(dictItemService.saveItem(item));
    }

    /**
     * 更新字典项
     *
     * @param id   字典项ID
     * @param item 字典项对象
     * @return 更新后的字典项对象
     */
    @PostMapping("/item/{id}/update")
    @RequiresPermission("system:dictionary:manage")
    public Result<SysDictItem> updateItem(@PathVariable String id, @RequestBody SysDictItem item) {
        item.setId(id);
        return Result.success(dictItemService.saveItem(item));
    }

    /**
     * 删除字典项
     *
     * @param id 字典项ID
     * @return 操作结果
     */
    @PostMapping("/item/{id}/delete")
    @RequiresPermission("system:dictionary:manage")
    public Result<Void> deleteItem(@PathVariable String id) {
        dictItemService.deleteItem(id);
        return Result.success();
    }

    /**
     * 更新字典项状态
     *
     * @param id     字典项ID
     * @param status 状态值（可空，优先取 query 参数）
     * @param body   请求体（status 字段作为兜底）
     * @return 操作结果
     */
    @PostMapping("/item/{id}/status")
    @RequiresPermission("system:dictionary:manage")
    public Result<Void> updateItemStatus(@PathVariable String id, 
                                         @RequestParam(required = false) String status,
                                         @RequestBody(required = false) java.util.Map<String, String> body) {
        String finalStatus = status != null ? status : (body != null ? body.get("status") : null);
        if (finalStatus == null) {
            throw new RuntimeException("status参数不能为空");
        }
        dictItemService.updateStatus(id, finalStatus);
        return Result.success();
    }

    /**
     * 创建字典类型+字典项的请求体
     *
     * @param dict  字典类型
     * @param items 字典项列表
     */
    public record DictWithItemsRequest(SysDict dict, List<SysDictItem> items) {
    }
}
