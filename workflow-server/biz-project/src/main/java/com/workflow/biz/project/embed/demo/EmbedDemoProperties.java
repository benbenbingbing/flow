package com.workflow.biz.project.embed.demo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.Base64;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

/** 所有授权坐标由宿主后端固定配置；浏览器不能覆盖目标、身份、Origin 或 Context。 */
@Validated
@ConfigurationProperties("partner.embed-demo")
@Profile("partner-embed-demo")
public record EmbedDemoProperties(@NotNull @Valid Flow flow, @NotNull @Valid Host host) {
    /** 机器凭据用于 HTTP Basic。系统 ID 和身份加密密钥与 Flow 中的应用设置一致。 */
    public record Flow(
            @NotNull URI apiBaseUrl,
            @NotBlank String clientId,
            @NotBlank String clientSecret,
            @NotNull URI embedOrigin,
            @NotNull URI parentOrigin,
            @NotBlank String applicationId,
            @NotBlank String identityKey,
            @NotBlank @Pattern(regexp = "list:[A-Za-z0-9_.-]{1,100}:[A-Za-z0-9_.-]{1,100}|form:[A-Za-z0-9_.-]{1,64}")
            String target,
            @NotEmpty Set<@Pattern(regexp = "LIST|CREATE|VIEW") String> allowedEntryModes) {

        public Flow {
            requireOrigin(apiBaseUrl, true);
            requireOrigin(embedOrigin, false);
            requireOrigin(parentOrigin, false);
            if (identityKey == null || Base64.getDecoder().decode(identityKey).length != 32) {
                throw new IllegalArgumentException("Identity key must be a 32-byte Base64 key");
            }
            if (target != null && allowedEntryModes != null
                    && (target.startsWith("list:") ? !Set.of("LIST").equals(allowedEntryModes)
                            : !Set.of("CREATE", "VIEW").containsAll(allowedEntryModes))) {
                throw new IllegalArgumentException("Entry modes must match the target resource type");
            }
            if (embedOrigin.equals(parentOrigin)) {
                throw new IllegalArgumentException("Embed Origin must differ from parent Origin");
            }
        }

        @Override
        public String toString() {
            return "Flow[target=" + target + ", credentials=<redacted>]";
        }
    }

    /** 示例账号的稳定外部 ID，用于 Flow 从应用配置的用户来源解析对应账号。 */
    public record Host(
            @NotBlank String username,
            @NotBlank String password,
            @NotBlank @Size(max = 255) String externalUserId,
            Set<@NotBlank @Size(max = 64) String> allowedRecordIds) {
        public Host {
            allowedRecordIds = allowedRecordIds == null ? Set.of() : Set.copyOf(allowedRecordIds);
        }

        @Override
        public String toString() {
            return "Host[identity=<redacted>]";
        }
    }

    /** 固定 API 根地址及两个 Origin，禁止路径、用户信息和重定向引入另一套信任边界。 */
    private static void requireOrigin(URI uri, boolean allowLoopbackHttp) {
        boolean loopback = uri != null && Set.of("localhost", "127.0.0.1", "[::1]")
                .contains(uri.getHost() == null ? "" : uri.getHost());
        if (uri == null || uri.getHost() == null || uri.getRawUserInfo() != null
                || !uri.getRawPath().isEmpty() || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !("https".equals(uri.getScheme())
                    || (allowLoopbackHttp && loopback && "http".equals(uri.getScheme())))) {
            throw new IllegalArgumentException("Use an exact HTTPS Origin without path; API permits loopback HTTP");
        }
    }
}
