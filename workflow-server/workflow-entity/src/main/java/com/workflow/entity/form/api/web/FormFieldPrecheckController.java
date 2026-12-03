package com.workflow.entity.form.api.web;

import com.workflow.contracts.entity.form.spi.FormFieldPrecheckProvider;
import com.workflow.core.result.Result;
import com.workflow.core.security.AuthenticatedApi;
import com.workflow.entity.form.application.FormFieldPrecheckRegistry;
import com.workflow.entity.form.application.PublishedFormFieldPrecheckService;
import com.workflow.entity.ui.application.UiConfigurationAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 表单设计器的实现目录和填写阶段的单字段检查。 */
@AuthenticatedApi(objectAuthorization = true)
@RestController
@RequestMapping("/api/entity-form")
@RequiredArgsConstructor
public class FormFieldPrecheckController {
    private final UiConfigurationAccessService access;
    private final FormFieldPrecheckRegistry registry;
    private final PublishedFormFieldPrecheckService service;

    /** 设计者通过已注册实现的编码与版本绑定字段校验。 */
    @GetMapping("/field-precheck-providers")
    public Result<List<FormFieldPrecheckRegistry.Option>> providers() {
        access.requireGlobalConfigurationAccess();
        return Result.success(registry.options());
    }

    /** 在当前已发布表单的授权入口检查单个正在填写的字段。 */
    @PostMapping("/{formId}/field-precheck")
    public Result<FormFieldPrecheckProvider.Result> precheck(
            @PathVariable String formId, @RequestBody PublishedFormFieldPrecheckService.Request request) {
        return Result.success(service.precheck(formId, request));
    }
}
