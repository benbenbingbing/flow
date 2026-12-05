package com.workflow.process.archive;

import com.workflow.core.result.ApiResponse;
import com.workflow.core.security.AuthenticatedApi;
import com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext;
import com.workflow.port.embed.context.runtime.EmbedDelegatedRequestContext.AuthorizedTarget;
import com.workflow.port.embed.runtime.annotation.EmbedDelegatedRuntimeApi;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 归档只提供读取接口；对象权限在应用服务按关联实体范围再次验证。 */
@RestController
@RequestMapping("/api/process-archives")
@AuthenticatedApi(objectAuthorization = true)
@RequiredArgsConstructor
public class ProcessArchiveController {
    private final ProcessArchiveService archives;

    @GetMapping
    @EmbedDelegatedRuntimeApi(value = EmbedDelegatedRuntimeApi.Scope.RECORD_DETAIL,
            targetBinding = EmbedDelegatedRuntimeApi.TargetBinding.FORM_RECORD_QUERY)
    public ApiResponse<?> list(@RequestParam String entityCode, @RequestParam String recordId,
            @ModelAttribute ProcessArchiveService.ListSource source, HttpServletRequest request) {
        return ApiResponse.success(archives.listForUser(entityCode, recordId, authorizedTarget(request), source));
    }

    @GetMapping("/{id}")
    @EmbedDelegatedRuntimeApi(value = EmbedDelegatedRuntimeApi.Scope.RECORD_DETAIL,
            targetBinding = EmbedDelegatedRuntimeApi.TargetBinding.FORM_RECORD_QUERY)
    public ApiResponse<?> detail(@PathVariable String id, @ModelAttribute ProcessArchiveService.ListSource source,
            HttpServletRequest request) {
        return ApiResponse.success(archives.detailForUser(id, authorizedTarget(request), source));
    }

    private static AuthorizedTarget authorizedTarget(HttpServletRequest request) {
        return (AuthorizedTarget) request.getAttribute(EmbedDelegatedRequestContext.TARGET_ATTRIBUTE);
    }
}
