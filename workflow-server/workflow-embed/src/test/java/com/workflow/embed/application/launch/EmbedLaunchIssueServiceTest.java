package com.workflow.embed.application.launch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.embed.application.audit.EmbedLifecycleAudit;
import com.workflow.embed.application.port.EmbedAssertionReplayPort;
import com.workflow.embed.application.port.EmbedContextProtectionPort;
import com.workflow.embed.application.port.EmbedDigestPort;
import com.workflow.embed.application.port.EmbedFlowUserPort;
import com.workflow.embed.application.port.EmbedIdGeneratorPort;
import com.workflow.embed.application.port.EmbedLaunchConfigurationPort;
import com.workflow.embed.application.port.EmbedLaunchStorePort;
import com.workflow.embed.application.port.EmbedSecretGeneratorPort;
import com.workflow.embed.domain.EmbedApplicationSnapshot;
import com.workflow.embed.domain.EmbedDirectTarget;
import com.workflow.embed.domain.EmbedErrorCode;
import com.workflow.embed.domain.EmbedException;
import com.workflow.embed.domain.EmbedFlowUser;
import com.workflow.embed.domain.EmbedGrantSnapshot;
import com.workflow.embed.domain.EmbedLaunchConfiguration;
import com.workflow.embed.domain.EmbedReleaseSnapshot;
import com.workflow.embed.domain.EmbedViewSnapshot;
import com.workflow.embed.infrastructure.config.EmbedProperties;
import com.workflow.embed.management.application.EmbedAccessService;
import com.workflow.embed.management.application.EmbedDirectTargetService;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper;
import com.workflow.port.embed.EmbedDirectLaunchPort.Request;
import com.workflow.port.embed.EmbedDirectLaunchPort.RecordRequest;
import com.workflow.port.embed.model.launch.EmbedApplicationActor;
import com.workflow.port.system.model.identity.ExternalIdentityKey;
import com.workflow.port.system.model.identity.IdentityObjectType;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EmbedLaunchIssueServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");
    private static final String APP = "partner-app";
    private static final String ORIGIN = "https://portal.example.com";
    private static final String SOURCE = "partners";
    private static final String EXTERNAL_ID = "partner-user-27";
    private static final String SOURCE_KEY = new ExternalIdentityKey(SOURCE, EXTERNAL_ID).sourceKey(IdentityObjectType.USER);
    private static final String JTI = "identity-request-0001";
    private static final byte[] KEY = Base64.getDecoder().decode("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final EmbedApplicationActor ACTOR = new EmbedApplicationActor(APP, "client", "trace");
    private static final EmbedFlowUser USER = new EmbedFlowUser("flow-person-id", "flow-login-name", true, false, false);

    private final ObjectMapper json = new ObjectMapper();
    private final EmbedLaunchConfigurationPort configurations = mock(EmbedLaunchConfigurationPort.class);
    private final EmbedAccessMapper access = mock(EmbedAccessMapper.class);
    private final EmbedContextProtectionPort protection = mock(EmbedContextProtectionPort.class);
    private final EmbedFlowUserPort users = mock(EmbedFlowUserPort.class);
    private final EmbedAssertionReplayPort replay = mock(EmbedAssertionReplayPort.class);
    private final EmbedLaunchStorePort launches = mock(EmbedLaunchStorePort.class);
    private final EmbedDirectTargetService targets = mock(EmbedDirectTargetService.class);
    private final EmbedSecretGeneratorPort secrets = mock(EmbedSecretGeneratorPort.class);
    private final EmbedIdGeneratorPort ids = mock(EmbedIdGeneratorPort.class);
    private final EmbedDigestPort digest = mock(EmbedDigestPort.class);
    private final EmbedLaunchIssueService service = new EmbedLaunchIssueService(configurations, access,
            new EmbedIdentityEnvelope(json, protection), users, replay, protection, secrets, digest, ids, launches,
            targets, new EmbedProperties(), Clock.fixed(NOW, ZoneOffset.UTC),
            mock(EmbedLifecycleAudit.class));

    @BeforeEach
    void configureSystem() {
        when(access.lockApplication(APP)).thenReturn(APP);
        when(access.lockSetting(APP)).thenReturn(new EmbedAccessMapper.Setting(APP, SOURCE, ORIGIN, "encrypted", "v1", 1));
        when(protection.unprotectSession(APP, EmbedAccessService.KEY_CONTEXT, "encrypted", "v1"))
                .thenReturn(Map.of("key", Base64.getEncoder().encodeToString(KEY)));
        when(access.findPerson(SOURCE_KEY)).thenReturn(new EmbedAccessMapper.Person(SOURCE_KEY, USER.id(), SOURCE, EXTERNAL_ID));
        when(users.findById(USER.id())).thenReturn(Optional.of(USER));
        when(replay.claim(APP, "digest", NOW.plusSeconds(30), NOW)).thenReturn(true);
        when(ids.nextLaunchId()).thenReturn("launch-id");
        when(secrets.generate(new EmbedProperties().getSecretBytes())).thenReturn("launch-code");
        when(digest.sha256(any())).thenReturn("digest");
    }

    @Test
    void entityGrantCoversLaterPublishedListsAndFormsButOnlyWithinTheEntity() throws Exception {
        grant("orders", "*", true);
        grant("orders", "*", false);
        publish("list:orders:main", "orders", "LIST");
        assertEquals("launch-code", launch("list:orders:main").launch().launchCode());

        publish("list:orders:later", "orders", "LIST");
        publish("form:order-form", "orders", "FORM");
        assertEquals("launch-code", launch("list:orders:later", "identity-request-0002").launch().launchCode());
        assertEquals("launch-code", launch("form:order-form", "identity-request-0003").launch().launchCode());

        publish("form:invoice-form", "invoices", "FORM");
        assertDenied("form:invoice-form");
        assertDenied("list:orders:unpublished");
        verify(launches, times(3)).insert(argThat(saved ->
                USER.id().equals(saved.flowUserId()) && SOURCE_KEY.equals(saved.identitySourceKey())));
    }

    @Test
    void explicitGrantRejectsOtherResourcesWithinTheEntity() throws Exception {
        grant("orders", "list:orders:main", true);
        publish("list:orders:main", "orders", "LIST");
        publish("list:orders:other", "orders", "LIST");
        assertEquals("launch-code", launch("list:orders:main").launch().launchCode());
        assertDenied("list:orders:other");
        verify(launches).insert(any());
    }

    @Test
    void acceptsEnvelopeOnceAndResolvesTheSynchronizedUser() throws Exception {
        String target = "list:orders:main";
        grant("orders", "*", true);
        publish(target, "orders", "LIST");
        when(replay.claim(APP, "digest", NOW.plusSeconds(30), NOW)).thenReturn(true, false);
        var request = new Request(target, ORIGIN, seal(target, APP, ORIGIN, JTI, 30), null);
        service.issueDirect(ACTOR, 7, request);

        assertEquals(EmbedErrorCode.EMBED_IDENTITY_ASSERTION_INVALID,
                assertThrows(EmbedException.class, () -> service.issueDirect(ACTOR, 7, request)).getErrorCode());
        verify(access).findPerson(SOURCE_KEY);
        verify(launches).insert(any());
    }

    @Test
    void rejectsExpiredOrMisaddressedEncryptedIdentityBeforeResolvingAnyUser() throws Exception {
        String target = "list:orders:main";
        grant("orders", "*", true);
        publish(target, "orders", "LIST");
        for (String envelope : new String[]{
                seal(target, APP, ORIGIN, JTI, 0),
                seal(target, APP, ORIGIN, JTI, 61),
                seal(target, "different-app", ORIGIN, JTI, 30),
                seal(target, APP, "https://other.example.com", JTI, 30),
                seal("list:orders:other", APP, ORIGIN, JTI, 30)}) {
            assertEquals(EmbedErrorCode.EMBED_IDENTITY_ASSERTION_INVALID, assertThrows(EmbedException.class,
                    () -> service.issueDirect(ACTOR, 7, new Request(target, ORIGIN, envelope, null))).getErrorCode());
        }
        verifyNoInteractions(replay, users, launches);
    }

    @Test
    void rejectsWhenApplicationVersionChangesOrSynchronizedUserIsUnavailable() throws Exception {
        String target = "list:orders:main";
        grant("orders", "*", true);
        publish(target, "orders", "LIST");
        var request = new Request(target, ORIGIN, seal(target, APP, ORIGIN, JTI, 30), null);
        assertEquals(EmbedErrorCode.EMBED_VIEW_NOT_GRANTED, assertThrows(EmbedException.class,
                () -> service.issueDirect(ACTOR, 6, request)).getErrorCode());

        when(access.findPerson(SOURCE_KEY)).thenReturn(null);
        assertEquals(EmbedErrorCode.EXTERNAL_IDENTITY_NOT_MAPPED, assertThrows(EmbedException.class,
                () -> service.issueDirect(ACTOR, 7, request)).getErrorCode());
        verifyNoInteractions(users, launches);
    }

    @Test
    void queryUsesTheMappedUserAndAuthorizedFormWithoutCreatingALaunch() throws Exception {
        String form = "form:order-form";
        var target = EmbedDirectTarget.parse(form, "order-27", "VIEW", null);
        grant("orders", "*", false);
        when(targets.publishedEntity(target)).thenReturn("orders");
        when(targets.recordEntryOptions(target, "orders", USER, "embed-form-options"))
                .thenReturn(List.of("VIEW", "EDIT"));
        when(replay.claim(APP, "digest", NOW.plusSeconds(30), NOW)).thenReturn(true, false);
        var request = new RecordRequest(form, ORIGIN, seal(form, APP, ORIGIN, JTI, 30), "order-27");

        assertEquals(List.of("VIEW", "EDIT"), service.recordEntryOptions(ACTOR, 7, request));
        assertEquals(EmbedErrorCode.EMBED_IDENTITY_ASSERTION_INVALID,
                assertThrows(EmbedException.class, () -> service.recordEntryOptions(ACTOR, 7, request)).getErrorCode());
        verifyNoInteractions(ids, launches, secrets);
    }

    private void assertDenied(String target) {
        assertEquals(EmbedErrorCode.EMBED_VIEW_NOT_GRANTED,
                assertThrows(EmbedException.class, () -> launch(target)).getErrorCode());
    }

    private void grant(String entity, String target, boolean list) {
        String key = EmbedDirectTarget.viewKey(APP, entity, target, list);
        var config = new EmbedLaunchConfiguration(new EmbedApplicationSnapshot(APP, "ACTIVE", null, 7),
                new EmbedViewSnapshot(key, key, list ? "LIST" : "FORM", "ACTIVE", 1),
                new EmbedGrantSnapshot(key, APP, key, "ACTIVE", "[]", 600, null, 1));
        when(configurations.find(APP, key, NOW)).thenReturn(Optional.of(config));
        when(configurations.lockForUpdate(APP, key, NOW)).thenReturn(Optional.of(config));
    }

    private void publish(String target, String entity, String surface) {
        var parsed = EmbedDirectTarget.parse(target, null);
        when(targets.publishedEntity(parsed)).thenReturn(entity);
        when(targets.materialize(org.mockito.ArgumentMatchers.eq(parsed), any(), org.mockito.ArgumentMatchers.eq(USER),
                any(), any(), any())).thenReturn(new EmbedDirectTargetService.PreparedTarget(entity,
                new EmbedReleaseSnapshot("release", 1, surface, "[]", "[]", "{}", "{}"), Map.of()));
    }

    private com.workflow.port.embed.EmbedDirectLaunchPort.Issued launch(String target) throws Exception {
        return launch(target, JTI);
    }

    private com.workflow.port.embed.EmbedDirectLaunchPort.Issued launch(String target, String jti) throws Exception {
        return service.issueDirect(ACTOR, 7, new Request(target, ORIGIN, seal(target, APP, ORIGIN, jti, 30), null));
    }

    private String seal(String target, String application, String origin, String jti, long lifetime) throws Exception {
        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY, "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD(("flow-embed-identity/1\n" + application).getBytes(StandardCharsets.UTF_8));
        byte[] encrypted = cipher.doFinal(json.writeValueAsBytes(Map.of("externalUserId", EXTERNAL_ID, "target", target,
                "parentOrigin", origin, "jti", jti, "expiresAt", NOW.plusSeconds(lifetime).getEpochSecond())));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array());
    }
}
