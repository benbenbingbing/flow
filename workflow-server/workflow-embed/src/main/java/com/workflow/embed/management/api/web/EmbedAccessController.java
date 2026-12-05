package com.workflow.embed.management.api.web;

import com.workflow.core.result.ApiResponse;
import com.workflow.core.result.PageResult;
import com.workflow.core.security.RequiresPermission;
import com.workflow.embed.management.application.EmbedAccessService;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper.EntityOption;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 开放集成应用详情内的嵌入授权管理接口，复用现有的嵌入授权权限。 */
@RestController
@ConditionalOnProperty(prefix = "workflow.embed", name = "enabled", havingValue = "true")
@RequestMapping("/api/integration-applications/{applicationId}/embed-resources")
@RequiresPermission("system:embed:manage")
public class EmbedAccessController {
    private final EmbedAccessService service;

    public EmbedAccessController(EmbedAccessService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<EmbedAccessService.Configuration> configuration(@PathVariable String applicationId) {
        return ApiResponse.success(service.read(applicationId));
    }

    /** 复用嵌入管理权限检索已发布实体，无须额外授予实体设计权限。 */
    @GetMapping("/entities")
    public ApiResponse<PageResult<EntityOption>> entities(@PathVariable String applicationId,
            @RequestParam(required = false) @Size(max = 100) String entityCode,
            @RequestParam(required = false) @Size(max = 200) String keyword,
            @RequestParam(required = false) @Size(max = 20) String lifecycleMode,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.success(service.entities(applicationId, entityCode, keyword, lifecycleMode, pageNum, pageSize));
    }

    @GetMapping("/options")
    public ApiResponse<List<EmbedAccessService.Target>> options(
            @PathVariable String applicationId, @RequestParam String entityCode) {
        return ApiResponse.success(service.options(applicationId, entityCode));
    }

    /** 保存该应用的完整资源清单。目标数组为空时表示授权该实体。 */
    @PostMapping
    public ApiResponse<EmbedAccessService.Configuration> save(
            @PathVariable String applicationId, @Valid @RequestBody Save request) {
        return ApiResponse.success(service.save(applicationId, new EmbedAccessService.Change(
                request.expectedVersion(), request.sourceCode(), request.parentOrigin(), request.identityKey(),
                request.rules().stream().map(rule -> new EmbedAccessService.Rule(rule.entityCode(), rule.targets())).toList())));
    }

    public record Save(@PositiveOrZero long expectedVersion, @Size(max = 64) String sourceCode,
                       @Size(max = 255) String parentOrigin, @Size(max = 64) String identityKey,
                       @NotNull @Size(max = 200) List<@NotNull @Valid Rule> rules) {
        @Override
        public String toString() {
            return "Save[expectedVersion=" + expectedVersion + "]";
        }
    }
    public record Rule(@NotBlank @Size(max = 100) String entityCode,
                       @NotNull @Size(max = 200) List<@NotBlank @Size(max = 206) String> targets) {}
}
