package com.workflow.openapi.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.openapi.api.web.EmbedAccountLaunchController;
import com.workflow.openapi.application.IntegrationSecretHasher;
import com.workflow.openapi.application.security.IntegrationCredentialUsageService;
import com.workflow.openapi.infrastructure.persistence.mapper.IntegrationApplicationMapper;
import com.workflow.openapi.infrastructure.security.EmbedAccountAuthenticationManager;
import com.workflow.openapi.infrastructure.security.IntegrationRegisteredClientRepository;
import com.workflow.openapi.infrastructure.security.OpenApiApplicationPolicyFilter;
import com.workflow.openapi.infrastructure.security.OpenApiSecurityResponseWriter;
import com.workflow.openapi.infrastructure.security.OpenIntegrationClientAddressResolver;
import com.workflow.openapi.infrastructure.web.OpenApiRequestGuardFilter;
import com.workflow.openapi.security.IntegrationClientNetworkPolicy;
import com.workflow.port.platform.SystemOperationLogPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/** Basic 凭据保护直连签发、资源目录与记录入口查询，其余 Open API 沿用 OAuth 安全链。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = {"workflow.open-api.enabled", "workflow.embed.enabled"}, havingValue = "true")
public class OpenEmbedAccountSecurityConfiguration {

    /** 保护宿主服务端的签发和查询入口，沿用 Open API 请求大小、网络及审计策略。 */
    @Bean
    @Order(0)
    SecurityFilterChain embedAccountSecurity(HttpSecurity http, ObjectMapper mapper,
            IntegrationRegisteredClientRepository clients, IntegrationSecretHasher secrets,
            IntegrationClientNetworkPolicy networks, IntegrationCredentialUsageService credentialUsage,
            OpenIntegrationClientAddressResolver addresses, IntegrationApplicationMapper applications,
            SystemOperationLogPort audit) throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        var endpoint = new OrRequestMatcher(paths.matcher(HttpMethod.POST, EmbedAccountLaunchController.PATH),
                paths.matcher(HttpMethod.POST, EmbedAccountLaunchController.RECORD_OPTIONS_PATH),
                paths.matcher(HttpMethod.GET, EmbedAccountLaunchController.RESOURCES_PATH));
        var writer = new OpenApiSecurityResponseWriter(mapper);
        AuthenticationEntryPoint entryPoint = (request, response, error) -> {
            if (error instanceof InternalAuthenticationServiceException) {
                writer.write(request, response, 503, "INTEGRATION_TEMPORARILY_UNAVAILABLE",
                        "Integration credential verification unavailable");
            } else {
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"embed-account\"");
                writer.write(request, response, 401, "INVALID_CLIENT",
                        "Integration client credentials are invalid");
            }
        };
        http.securityMatcher(endpoint)
                .csrf(csrf -> csrf.ignoringRequestMatchers(endpoint))
                .requestCache(cache -> cache.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authenticationManager(new EmbedAccountAuthenticationManager(
                        clients, secrets, networks, credentialUsage))
                .httpBasic(basic -> basic.authenticationEntryPoint(entryPoint)
                        .authenticationDetailsSource(addresses::resolve))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .addFilterBefore(new OpenApiRequestGuardFilter(mapper), BasicAuthenticationFilter.class)
                .addFilterAfter(new OpenApiApplicationPolicyFilter(
                        applications, networks, addresses, writer, audit),
                        AuthorizationFilter.class);
        return http.build();
    }
}
