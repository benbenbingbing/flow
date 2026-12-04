package com.workflow.entity.permission.api.web;

import com.workflow.core.result.Result;
import com.workflow.core.security.RequiresPermission;
import com.workflow.entity.permission.application.EntityListEntryScopeService;
import com.workflow.entity.permission.application.EntityListEntryScopeService.Entry;
import com.workflow.entity.permission.application.EntityListEntryScopeService.Selection;
import com.workflow.entity.permission.application.EntityListEntryScopeService.Type;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 入口规则与列表规则使用同一管理员授权边界。 */
@RestController
@RequestMapping("/api/entity-list-entry-scopes")
@RequiresPermission("entity:definition:manage")
@RequiredArgsConstructor
public class EntityListEntryScopeController {
    private final EntityListEntryScopeService service;

    @GetMapping
    public Result<EntityListEntryScopeService.Configuration> get(@RequestParam Type ownerType, @RequestParam String ownerId,
                                 @RequestParam String entryKey, @RequestParam String entityCode, @RequestParam String listKey) {
        return Result.success(service.get(new Entry(ownerType, ownerId, entryKey), entityCode, listKey));
    }

    @PostMapping("/save")
    public Result<Selection> save(@RequestBody SaveRequest request) {
        return Result.success(service.save(request.entry(), request.selection()));
    }

    public record SaveRequest(Entry entry, Selection selection) { }
}
