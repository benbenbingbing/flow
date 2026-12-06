package com.workflow.openapi.api.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.workflow.core.security.AuthenticatedApi;
import com.workflow.core.web.CorrelationContext;
import com.workflow.openapi.api.annotation.OpenIntegrationEndpoint;
import com.workflow.openapi.api.error.OpenApiException;
import com.workflow.openapi.api.response.OpenApiResponse;
import com.workflow.openapi.infrastructure.security.EmbedAccountAuthenticationManager.Client;
import com.workflow.openapi.infrastructure.web.OpenRequestTrace;
import com.workflow.port.embed.EmbedDirectLaunchPort;
import com.workflow.port.embed.EmbedResourceCatalogPort;
import com.workflow.port.embed.model.launch.EmbedApplicationActor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 宿主后端以机器凭据认证，提交实体、操作和加密的用户身份，由 Flow 解析发布入口。 */
@RestController
@OpenIntegrationEndpoint
@AuthenticatedApi(objectAuthorization = true)
@ConditionalOnProperty(name = {"workflow.open-api.enabled", "workflow.embed.enabled"}, havingValue = "true")
@RequiredArgsConstructor
public class EmbedAccountLaunchController {
    public static final String PATH = "/api/open/v1/embed-account-launches";
    public static final String RECORD_OPTIONS_PATH = "/api/open/v1/embed-account-record-entry-options";
    public static final String RESOURCES_PATH = "/api/open/v1/embed-account-resources";
    private final EmbedDirectLaunchPort launches;
    private final EmbedResourceCatalogPort resources;

    /**
     * 返回机器凭据所属系统的实体目录，以及供 LIST 指定的已发布列表。
     * @param entityCode 完整实体编码，省略时查询全部授权实体
     * @return 已授权实体及其列表，无匹配时返回空目录
     */
    @GetMapping(path = RESOURCES_PATH)
    public ResponseEntity<OpenApiResponse<ResourceCatalog>> listResources(
            @AuthenticationPrincipal Client client,
            @RequestParam(name = "entityCode", required = false) String entityCode, HttpServletRequest request) {
        if (entityCode != null && (entityCode.isBlank() || entityCode.codePointCount(0, entityCode.length()) > 100)) {
            throw new OpenApiException(400, "INVALID_REQUEST", "entityCode must contain 1 to 100 characters");
        }
        var entities = resources.listResources(client.applicationId(), client.applicationVersion(), entityCode);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(OpenApiResponse.success(200, "ok", new ResourceCatalog(entities), OpenRequestTrace.get(request)));
    }

    public record ResourceCatalog(List<EmbedResourceCatalogPort.Entity> entities) {}

    /**
     * 为已认证应用创建 Launch，保持现有 SDK 的输入和不可缓存响应。
     *
     * @param body 实体、操作、按需提供的目标参数、父 Origin 和外部人员加密凭证
     * @param client 专用 Basic 安全链建立的应用主身份
     * @param request 当前请求，用于关联签发审计
     * @return 一次性 Launch 和服务端生成的 channelId
     */
    @PostMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<OpenApiResponse<DirectLaunch>> issue(@Valid @RequestBody LaunchRequest body,
            @AuthenticationPrincipal Client client, HttpServletRequest request) {
        String traceId = OpenRequestTrace.get(request);
        var result = launches.issueDirect(
                new EmbedApplicationActor(client.applicationId(), client.clientId(), traceId,
                        CorrelationContext.requestId(request)),
                client.applicationVersion(),
                new EmbedDirectLaunchPort.Request(
                        body.entityCode(), body.parentOrigin(), body.identityEnvelope(), body.recordId(),
                        body.mode(), body.listKey(), body.taskId(), body.parameters()));
        var launch = result.launch();
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(OpenApiResponse.success(201, "created",
                        new DirectLaunch(launch.embedUrl(), launch.launchId(), launch.launchCode(),
                                result.channelId(), launch.expiresAt(), launch.protocolVersion()), traceId));
    }

    /** 查询指定记录的当前可用方式。请求密文只用于本次查询，启动时仍须重新授权。 */
    @PostMapping(path = RECORD_OPTIONS_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<OpenApiResponse<RecordEntryOptions>> recordOptions(@Valid @RequestBody RecordOptionsRequest body,
            @AuthenticationPrincipal Client client, HttpServletRequest request) {
        String traceId = OpenRequestTrace.get(request);
        var actor = new EmbedApplicationActor(client.applicationId(), client.clientId(), traceId,
                CorrelationContext.requestId(request));
        var modes = launches.recordEntryOptions(actor, client.applicationVersion(), new EmbedDirectLaunchPort.RecordRequest(
                body.entityCode(), body.parentOrigin(), body.identityEnvelope(), body.recordId()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(OpenApiResponse.success(200, "ok", new RecordEntryOptions(modes), traceId));
    }

    public record RecordOptionsRequest(
            @NotBlank @Size(max = 100) String entityCode,
            @NotBlank @Size(max = 255) String parentOrigin,
            @NotBlank @Size(max = 4096) String identityEnvelope,
            @NotBlank @Size(max = 64) String recordId) {
        @Override
        public String toString() {
            return "RecordOptionsRequest[entityCode=" + entityCode + "]";
        }

        @JsonAnySetter
        public void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Record entry options request contains unsupported fields");
        }
    }

    public record RecordEntryOptions(List<String> modes) {}

    public record LaunchRequest(
            @NotBlank @Size(max = 100) String entityCode,
            @NotBlank @Size(max = 255) String parentOrigin,
            @NotBlank @Size(max = 4096) String identityEnvelope,
            @Size(max = 64) String recordId,
            @NotBlank @Size(max = 16) String mode,
            @Size(max = 100) String listKey,
            @Size(max = 128) String taskId,
            @Size(max = 32) java.util.Map<String, Object> parameters) {

        @Override
        public String toString() {
            return "LaunchRequest[entityCode=" + entityCode + ", mode=" + mode + "]";
        }

        /** 拒绝客户端提供 Flow 用户 ID、权限、发布版本及其他未声明字段。 */
        @JsonAnySetter
        public void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Launch request contains unsupported fields");
        }
    }

    public record DirectLaunch(String embedUrl, String launchId, String launchCode,
            String channelId, Instant expiresAt, String protocolVersion) {
        @Override
        public String toString() {
            return "DirectLaunch[launchId=" + launchId + ", expiresAt=" + expiresAt + "]";
        }
    }
}
