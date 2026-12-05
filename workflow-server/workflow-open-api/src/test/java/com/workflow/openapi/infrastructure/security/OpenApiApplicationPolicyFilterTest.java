package com.workflow.openapi.infrastructure.security;

import com.workflow.openapi.security.IntegrationClientNetworkPolicy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.port.platform.SystemOperationLogPort;
import com.workflow.openapi.infrastructure.persistence.mapper.IntegrationApplicationMapper;
import com.workflow.openapi.infrastructure.persistence.record.IntegrationApplicationRecord;
import com.workflow.openapi.infrastructure.web.OpenRequestTrace;
import jakarta.servlet.FilterChain;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class OpenApiApplicationPolicyFilterTest {

    private IntegrationApplicationMapper applicationMapper;
    private IntegrationClientNetworkPolicy networkPolicy;
    private OpenIntegrationClientAddressResolver addressResolver;
    private SystemOperationLogPort auditPort;
    private ObjectMapper objectMapper;
    private OpenApiApplicationPolicyFilter filter;

    @BeforeEach
    void setUp() {
        applicationMapper =
                mock(IntegrationApplicationMapper.class);
        networkPolicy =
                mock(IntegrationClientNetworkPolicy.class);
        addressResolver =
                mock(OpenIntegrationClientAddressResolver.class);
        auditPort = mock(SystemOperationLogPort.class);
        objectMapper = new ObjectMapper();
        filter = new OpenApiApplicationPolicyFilter(
                applicationMapper,
                networkPolicy,
                addressResolver,


                new OpenApiSecurityResponseWriter(objectMapper),
                auditPort);
        when(addressResolver.resolve(any()))
                .thenReturn("203.0.113.9");
        Jwt jwt = Jwt.withTokenValue("machine-token")
                .header("alg", "RS256")
                .subject("flow_client")
                .claim("application_id", "application-01")
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(jwt));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void policyStorageFailureReturnsStableUnavailableResponse()
            throws Exception {
        when(applicationMapper.selectById("application-01"))
                .thenThrow(
                        new IllegalStateException(
                                "database unavailable"));
        MockHttpServletRequest request = request();
        MockHttpServletResponse response =
                new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertEquals(503, response.getStatus());
        assertEquals(
                "INTEGRATION_TEMPORARILY_UNAVAILABLE",
                objectMapper.readTree(
                                response.getContentAsByteArray())
                        .path("errorCode")
                        .asText());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void disabledApplicationInvalidatesPreviouslyIssuedToken()
            throws Exception {
        IntegrationApplicationRecord application = application("DISABLED");
        when(applicationMapper.selectById("application-01"))
                .thenReturn(application);
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(), response, chain);

        assertEquals(401, response.getStatus());
        assertEquals(
                "INVALID_ACCESS_TOKEN",
                objectMapper.readTree(response.getContentAsByteArray())
                        .path("errorCode")
                        .asText());
        verify(chain, never()).doFilter(any(), any());
        verify(networkPolicy, never()).evaluate(any(), any());
    }

    @Test
    void expiredApplicationInvalidatesPreviouslyIssuedToken()
            throws Exception {
        IntegrationApplicationRecord application = application("ACTIVE");
        application.setExpiresAt(
                LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        when(applicationMapper.selectById("application-01"))
                .thenReturn(application);
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(), response, chain);

        assertEquals(401, response.getStatus());
        assertEquals(
                "INVALID_ACCESS_TOKEN",
                objectMapper.readTree(response.getContentAsByteArray())
                        .path("errorCode")
                        .asText());
        verify(chain, never()).doFilter(any(), any());
        verify(networkPolicy, never()).evaluate(any(), any());
    }

    private IntegrationApplicationRecord application(String status) {
        IntegrationApplicationRecord application =
                new IntegrationApplicationRecord();
        application.setId("application-01");
        application.setClientId("flow_client");
        application.setStatus(status);
        return application;
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request =
                new MockHttpServletRequest(
                        "GET",
                        "/api/open/v1/embed-launches");
        request.setAttribute(
                OpenRequestTrace.ATTRIBUTE,
                "trace-policy-test");
        return request;
    }
}
