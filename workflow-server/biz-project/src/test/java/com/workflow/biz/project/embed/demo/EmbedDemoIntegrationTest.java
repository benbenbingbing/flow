package com.workflow.biz.project.embed.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 验证真实宿主认证、服务端用户身份加密、记录权限与一次性响应。 */
@SpringBootTest(classes = EmbedDemoIntegrationTest.TestApplication.class, properties = {
        "partner.embed-demo.flow.api-base-url=http://127.0.0.1:8080",
        "partner.embed-demo.flow.embed-origin=https://embed.flow.example.com",
        "partner.embed-demo.flow.parent-origin=https://portal.partner.example",
        "partner.embed-demo.flow.application-id=app-demo",
        "partner.embed-demo.flow.client-id=client-demo",
        "partner.embed-demo.flow.client-secret=client-secret",
        "partner.embed-demo.flow.identity-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "partner.embed-demo.flow.target=form:requirements",
        "partner.embed-demo.flow.allowed-entry-modes=CREATE,VIEW",
        "partner.embed-demo.host.username=demo",
        "partner.embed-demo.host.password=test-password",
        "partner.embed-demo.host.external-user-id=employee-000123",
        "partner.embed-demo.host.allowed-record-ids=record-1"
})
@ActiveProfiles("partner-embed-demo")
@AutoConfigureMockMvc
class EmbedDemoIntegrationTest {
    @org.springframework.boot.SpringBootConfiguration
    @org.springframework.boot.autoconfigure.EnableAutoConfiguration(exclude = org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration.class)
    @org.springframework.context.annotation.ComponentScan(basePackageClasses = EmbedDemoConfiguration.class)
    static class TestApplication {}

    private static final String PATH = "/partner-api/flow-embed-launch";
    private static final String CREATE = "{\"entry\":{\"mode\":\"CREATE\"}}";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockBean FlowHttpClient flow;

    @Test
    void requiresLoginAndCsrfBeforeCallingFlow() throws Exception {
        mvc.perform(post(PATH).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(CREATE))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).with(user("demo")).contentType(MediaType.APPLICATION_JSON).content(CREATE))
                .andExpect(status().isForbidden());
        mvc.perform(get("/partner-api/csrf").with(httpBasic("demo", "test-password")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.token").isNotEmpty());
        verifyNoInteractions(flow);
    }

    @Test
    void encryptsAuthenticatedUserAndReturnsOnlyLaunchFields() throws Exception {
        var body = mapper.createObjectNode().put("code", 201);
        body.putObject("data").put("launchId", "lch_0123456789abcdef")
                .put("launchCode", "A".repeat(43)).put("channelId", "channel-generated-by-flow")
                .put("embedUrl", "https://embed.flow.example.com/embed/v1/launches/lch_0123456789abcdef")
                .put("protocolVersion", "flow-embed/1").put("expiresAt", Instant.now().plusSeconds(60).toString());
        when(flow.post(eq("/api/open/v1/embed-account-launches"), any(), any(), any(), any()))
                .thenReturn(new FlowHttpClient.Reply(201, body, null));
        mvc.perform(post(PATH).with(user("demo")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(CREATE))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.channelId").value("channel-generated-by-flow"))
                .andExpect(jsonPath("$.identityEnvelope").doesNotExist());
        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(flow).post(eq("/api/open/v1/embed-account-launches"),
                eq("Basic " + Base64.getEncoder().encodeToString("client-demo:client-secret".getBytes(StandardCharsets.UTF_8))),
                eq("application/json"), sent.capture(), any());
        var request = mapper.readTree(sent.getValue());
        assertThat(request.has("externalUserId")).isFalse();
        assertThat(request.path("target").asText()).isEqualTo("form:requirements");
        byte[] packed = Base64.getUrlDecoder().decode(request.path("identityEnvelope").asText());
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(new byte[32], "AES"),
                new GCMParameterSpec(128, Arrays.copyOfRange(packed, 0, 12)));
        cipher.updateAAD("flow-embed-identity/1\napp-demo".getBytes(StandardCharsets.UTF_8));
        var identity = mapper.readTree(cipher.doFinal(packed, 12, packed.length - 12));
        assertThat(identity.path("externalUserId").asText()).isEqualTo("employee-000123");
        assertThat(identity.path("target")).isEqualTo(request.path("target"));
        assertThat(identity.path("parentOrigin")).isEqualTo(request.path("parentOrigin"));
    }

    @Test
    void rejectsBrowserIdentityAndUnauthorizedRecord() throws Exception {
        mvc.perform(post(PATH).with(user("demo")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"entry\":{\"mode\":\"CREATE\"},\"externalUserId\":\"forged\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(PATH).with(user("demo")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"entry\":{\"mode\":\"VIEW\",\"recordId\":\"forged\"}}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("HOST_RECORD_NOT_ALLOWED"));
        verifyNoInteractions(flow);
    }
}
