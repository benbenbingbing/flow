package com.workflow.openapi.infrastructure.security;

import com.workflow.openapi.application.IntegrationSecretHasher;
import com.workflow.openapi.application.security.IntegrationCredentialUsageService;
import com.workflow.openapi.security.IntegrationClientNetworkPolicy;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;

/** 仅供 Embed 直连安全链使用，认证已有集成应用凭据并保留应用版本。 */
@RequiredArgsConstructor
public class EmbedAccountAuthenticationManager implements AuthenticationManager {
    private static final Pattern CLIENT_ID = Pattern.compile("[A-Za-z0-9._-]{1,128}");

    private final IntegrationRegisteredClientRepository clients;
    private final IntegrationSecretHasher secrets;
    private final IntegrationClientNetworkPolicy networks;
    private final IntegrationCredentialUsageService credentialUsage;

    /**
     * 先校验来源网段，再匹配凭据哈希。
     *
     * @param request Basic 安全过滤器解析出的账号密码，其 details 含可信代理策略解析出的来源
     * @return 仅携带应用身份和版本的认证结果
     */
    @Override
    public Authentication authenticate(Authentication request) {
        String clientId = request.getName();
        String address = (String) request.getDetails();
        try {
            if (!CLIENT_ID.matcher(clientId).matches() || !(request.getCredentials() instanceof String secret)
                    || secret.isEmpty() || secret.length() > 512) {
                throw invalid();
            }
            var network = networks.evaluate(clientId, address);
            if (!network.allowed() || network.applicationId() == null) {
                throw invalid();
            }
            var versioned = clients.findForDirectLaunch(clientId);
            if (versioned == null || !network.applicationId().equals(versioned.client().getId())
                    || !secrets.matches(secret, versioned.client().getClientSecret())) {
                throw invalid();
            }
            credentialUsage.recordSuccessfulUse(clientId);
            var principal = new Client(network.applicationId(), clientId, versioned.applicationVersion());
            return UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
        } catch (AuthenticationException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new InternalAuthenticationServiceException("Integration credential verification unavailable", error);
        }
    }

    private static BadCredentialsException invalid() {
        return new BadCredentialsException("Integration client credentials are invalid");
    }

    /** 请求后续阶段复用的机器应用身份，凭据不进入 SecurityContext。 */
    public record Client(String applicationId, String clientId, long applicationVersion) {}
}
