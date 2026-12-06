package com.workflow.embed.application.launch;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.embed.application.port.EmbedContextProtectionPort;
import com.workflow.embed.domain.EmbedErrorCode;
import com.workflow.embed.domain.EmbedException;
import com.workflow.embed.management.application.EmbedAccessService;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper.Setting;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 验证仅由授权接入系统后端生成的短时身份密文，浏览器不参与用户身份取值。 */
@Component
@ConditionalOnProperty(prefix = "workflow.embed", name = "enabled", havingValue = "true")
public class EmbedIdentityEnvelope {
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final long LIFETIME_SECONDS = 60;
    private static final Pattern BASE64_URL = Pattern.compile("[A-Za-z0-9_-]{1,4096}");
    private static final Pattern JTI = Pattern.compile("[A-Za-z0-9_-]{16,128}");
    private final ObjectMapper json;
    private final EmbedContextProtectionPort protection;

    public EmbedIdentityEnvelope(ObjectMapper json, EmbedContextProtectionPort protection) {
        this.json = json;
        this.protection = protection;
    }

    /**
     * 密文格式为 Base64URL(12 字节随机 IV || AES-256-GCM 密文及标签)。
     * AAD 绑定已认证的应用，受保护的资源和来源必须精确匹配请求。
     */
    public Identity open(Setting setting, String envelope, String requestBinding, String origin, Instant now) {
        if (envelope == null || !BASE64_URL.matcher(envelope).matches() || setting == null) throw invalid();
        try {
            var storedKey = protection.unprotectSession(setting.applicationId(), EmbedAccessService.KEY_CONTEXT,
                    setting.keyCiphertext(), setting.keyCipherVersion());
            if (!(storedKey.get("key") instanceof String encodedKey)) throw invalid();
            byte[] key = Base64.getDecoder().decode(encodedKey);
            if (key.length != 32) throw invalid();
            byte[] contents = Base64.getUrlDecoder().decode(envelope);
            if (contents.length <= IV_LENGTH + TAG_BITS / 8) throw invalid();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(TAG_BITS, contents, 0, IV_LENGTH));
            cipher.updateAAD(("flow-embed-identity/2\n" + setting.applicationId()).getBytes(StandardCharsets.UTF_8));
            Arrays.fill(key, (byte) 0);
            byte[] clear = cipher.doFinal(contents, IV_LENGTH, contents.length - IV_LENGTH);
            try (var parser = json.getFactory().createParser(clear).enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)) {
                JsonNode payload = json.readTree(parser);
                if (payload == null || !payload.isObject() || payload.size() != 5 || parser.nextToken() != null) throw invalid();
                String externalId = payload.path("externalUserId").textValue();
                String jti = payload.path("jti").textValue();
                var expiry = payload.path("expiresAt");
                if (externalId == null || externalId.isBlank() || externalId.length() > 255
                        || jti == null || !JTI.matcher(jti).matches() || !expiry.isIntegralNumber()
                        || !expiry.canConvertToLong()
                        || !Objects.equals(requestBinding, payload.path("requestBinding").textValue())
                        || !Objects.equals(origin, payload.path("parentOrigin").textValue())) {
                    throw invalid();
                }
                long expiresAt = expiry.longValue();
                if (expiresAt <= now.getEpochSecond() || expiresAt > now.getEpochSecond() + LIFETIME_SECONDS) {
                    throw invalid();
                }
                return new Identity(externalId, jti, Instant.ofEpochSecond(expiresAt));
            } finally {
                Arrays.fill(clear, (byte) 0);
            }
        } catch (GeneralSecurityException | IOException | IllegalArgumentException error) {
            throw invalid();
        }
    }

    private static EmbedException invalid() {
        return new EmbedException(403, EmbedErrorCode.EMBED_IDENTITY_ASSERTION_INVALID, "Identity envelope is invalid");
    }

    record Identity(String externalUserId, String jti, Instant expiresAt) {
        @Override
        public String toString() {
            return "Identity[expiresAt=" + expiresAt + "]";
        }
    }
}
