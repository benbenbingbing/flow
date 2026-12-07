package com.workflow.biz.project.embed.demo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** 将宿主登录态和业务授权转换为 Flow 的一次性 Launch，不向浏览器暴露机器凭据。 */
@Service
@Profile("partner-embed-demo")
class FlowEmbedService {
    private final EmbedDemoProperties properties;
    private final FlowHttpClient http;
    private final SecureRandom random = new SecureRandom();
    private final ObjectMapper mapper;
    private final Clock clock;

    FlowEmbedService(EmbedDemoProperties properties, FlowHttpClient http, ObjectMapper mapper, @Qualifier("partnerEmbedDemoClock") Clock clock) {
        this.properties = properties;
        this.http = http;
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * 为当前登录用户创建 Launch。login 必须来自服务端认证上下文；参数/业务授权失败时不调用 Flow。
     */
    Launch createLaunch(String login, HostLaunchRequest request, String traceId) {
        var host = properties.host();
        if (!host.username().equals(login)) {
            throw new EmbedDemoException(403, "HOST_USER_NOT_ALLOWED", traceId, null);
        }
        ObjectNode body = authorizeEntry(request.entry(), traceId);
        var flow = properties.flow();
        body.put("entityCode", flow.entityCode());
        body.put("parentOrigin", flow.parentOrigin().toString());
        body.put("identityEnvelope", encryptIdentity(host.externalUserId(), body, traceId));
        String credentials = flow.clientId() + ":" + flow.clientSecret();
        String basic = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        var reply = http.post("/api/open/v1/embed-account-launches", "Basic " + basic,
                "application/json", body.toString(), traceId);
        if (reply.status() != 201) {
            throw reply.failure(traceId);
        }
        return validateLaunch(reply.body(), traceId);
    }

    /** 将宿主认证用户的稳定 ID 加密，密文同时绑定目标、父 Origin 和接入系统。 */
    private String encryptIdentity(String externalUserId, ObjectNode body, String traceId) {
        var flow = properties.flow();
        String requestBinding = String.join("\n", "OPEN", flow.entityCode(), body.path("mode").asText(),
                body.path("recordId").asText(""), body.path("listKey").asText(""), "");
        ObjectNode identity = mapper.createObjectNode()
                .put("externalUserId", externalUserId)
                .put("requestBinding", requestBinding)
                .put("parentOrigin", flow.parentOrigin().toString())
                .put("jti", UUID.randomUUID().toString())
                .put("expiresAt", clock.instant().getEpochSecond() + 45);
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(Base64.getDecoder().decode(flow.identityKey()), "AES"),
                    new GCMParameterSpec(128, iv));
            cipher.updateAAD(("flow-embed-identity/2\n" + flow.applicationId()).getBytes(StandardCharsets.UTF_8));
            byte[] ciphertext = cipher.doFinal(identity.toString().getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(ByteBuffer.allocate(iv.length + ciphertext.length).put(iv).put(ciphertext).array());
        } catch (GeneralSecurityException exception) {
            throw new EmbedDemoException(500, "HOST_IDENTITY_ENCRYPTION_FAILED", traceId, null);
        }
    }

    /** LIST/CREATE 不接受 recordId（含显式 null）；已有记录同时要求宿主业务授权和 Flow 后续权限校验。 */
    private ObjectNode authorizeEntry(JsonNode entry, String traceId) {
        if (entry == null || !entry.isObject() || !entry.path("mode").isTextual()) {
            throw EmbedDemoException.badRequest();
        }
        String mode = entry.path("mode").asText();
        if (!Set.of("LIST", "CREATE", "VIEW", "EDIT", "APPROVE").contains(mode)) {
            throw EmbedDemoException.badRequest();
        }
        boolean recordMode = Set.of("VIEW", "EDIT", "APPROVE").contains(mode);
        Set<String> allowedFields = recordMode ? Set.of("mode", "recordId")
                : "LIST".equals(mode) ? Set.of("mode", "listKey", "parameters") : Set.of("mode");
        if (entry.properties().stream().anyMatch(field -> !allowedFields.contains(field.getKey()))) {
            throw EmbedDemoException.badRequest();
        }
        ObjectNode authorized = mapper.createObjectNode().put("mode", mode);
        if (recordMode) {
            JsonNode recordId = entry.path("recordId");
            if (!recordId.isTextual() || recordId.asText().isBlank() || recordId.asText().length() > 64) {
                throw EmbedDemoException.badRequest();
            }
            // 示例白名单属于当前唯一宿主用户；真实系统应替换为按用户/租户查询的业务授权服务。
            if (!properties.host().allowedRecordIds().contains(recordId.asText())) {
                throw new EmbedDemoException(403, "HOST_RECORD_NOT_ALLOWED", traceId, null);
            }
            authorized.put("recordId", recordId.asText());
        }
        if (entry.has("listKey")) {
            JsonNode listKey = entry.path("listKey");
            if (!listKey.isTextual() || !listKey.asText().matches("[A-Za-z0-9_.-]{1,100}")) {
                throw EmbedDemoException.badRequest();
            }
            authorized.put("listKey", listKey.asText());
        }
        if (entry.has("parameters")) {
            JsonNode parameters = entry.path("parameters");
            if (!parameters.isObject() || parameters.size() > 32) {
                throw EmbedDemoException.badRequest();
            }
            // 参数属于列表业务输入，字段名和类型由 Flow 对照列表的发布声明校验。
            authorized.set("parameters", parameters);
        }
        return authorized;
    }

    /** 校验返回目标和专用 Embed Origin，防止错误环境/配置把一次性秘密交给其他站点。 */
    private Launch validateLaunch(JsonNode envelope, String traceId) {
        JsonNode data = envelope.path("data");
        try {
            Launch launch = mapper.treeToValue(data, Launch.class);
            String expectedUrl = properties.flow().embedOrigin() + "/embed/v1/launches/" + launch.launchId();
            if (envelope.path("code").asInt() != 201 || launch.launchId() == null
                    || !launch.launchId().matches("lch_[A-Za-z0-9_-]{16,60}")
                    || launch.launchCode() == null || !launch.launchCode().matches("[A-Za-z0-9_-]{43,128}")
                    || launch.channelId() == null || launch.channelId().isBlank()
                    || !expectedUrl.equals(launch.embedUrl())
                    || !"https".equals(URI.create(launch.embedUrl()).getScheme())
                    || !"flow-embed/1".equals(launch.protocolVersion())
                    || launch.expiresAt() == null || !launch.expiresAt().isAfter(clock.instant())) {
                throw new IllegalArgumentException("Invalid launch");
            }
            return launch;
        } catch (Exception exception) {
            throw new EmbedDemoException(502, "FLOW_LAUNCH_RESPONSE_INVALID", traceId, null);
        }
    }

    /** 一次性 Launch 只返回当前浏览器，不持久化；toString 脱敏防止意外日志泄露。 */
    public record Launch(String launchId, String embedUrl, String launchCode, Instant expiresAt,
            String channelId, String protocolVersion) {
        @Override
        public String toString() {
            return "Launch[launchId=" + launchId + ", launchCode=<redacted>]";
        }
    }
}
