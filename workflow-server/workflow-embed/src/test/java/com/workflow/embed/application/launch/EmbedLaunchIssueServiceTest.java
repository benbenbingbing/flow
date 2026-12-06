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
    void acceptsSpecifiedAndDefaultListWithinTheEntityGrant() throws Exception {
        grant("orders", true);
        var specified = prepare("orders", "LIST", "later");
        var defaultList = prepare("orders", "LIST", null);
        assertEquals("launch-code", service.issueDirect(ACTOR, 7, request(specified, JTI)).launch().launchCode());
        assertEquals("launch-code", service.issueDirect(ACTOR, 7, request(defaultList, "identity-request-0002")).launch().launchCode());
        var outside = EmbedDirectTarget.parse("invoices", null, "LIST", null, null);
        var disallowed = request(outside, JTI);
        assertEquals(EmbedErrorCode.EMBED_VIEW_NOT_GRANTED, assertThrows(EmbedException.class,
                () -> service.issueDirect(ACTOR, 7, disallowed)).getErrorCode());
        verify(launches, times(2)).insert(argThat(saved ->
                USER.id().equals(saved.flowUserId()) && SOURCE_KEY.equals(saved.identitySourceKey())));
    }

    @Test
    void acceptsEnvelopeOnceAndResolvesTheSynchronizedUser() throws Exception {
        grant("orders", true);
        var request = request(prepare("orders", "LIST", "main"), JTI);
        when(replay.claim(APP, "digest", NOW.plusSeconds(30), NOW)).thenReturn(true, false);
        service.issueDirect(ACTOR, 7, request);

        assertEquals(EmbedErrorCode.EMBED_IDENTITY_ASSERTION_INVALID,
                assertThrows(EmbedException.class, () -> service.issueDirect(ACTOR, 7, request)).getErrorCode());
        verify(access).findPerson(SOURCE_KEY);
        verify(launches).insert(any());
    }

    @Test
    void rejectsExpiredOrChangedCoordinatesBeforeResolvingAnyUser() throws Exception {
        grant("orders", true);
        var target = prepare("orders", "LIST", "main");
        String binding = target.requestBinding(false);
        String changed = EmbedDirectTarget.parse("orders", null, "LIST", "other", null).requestBinding(false);
        for (String envelope : List.of(
                seal(binding, APP, ORIGIN, JTI, 0), seal(binding, APP, ORIGIN, JTI, 61),
                seal(binding, "different-app", ORIGIN, JTI, 30), seal(binding, APP, "https://other.example.com", JTI, 30),
                seal(changed, APP, ORIGIN, JTI, 30))) {
            assertEquals(EmbedErrorCode.EMBED_IDENTITY_ASSERTION_INVALID, assertThrows(EmbedException.class,
                    () -> service.issueDirect(ACTOR, 7, new Request("orders", ORIGIN, envelope,
                            null, "LIST", "main", null, null))).getErrorCode());
        }
        verifyNoInteractions(replay, users, launches);
    }

    @Test
    void rejectsWhenApplicationVersionChangesOrSynchronizedUserIsUnavailable() throws Exception {
        grant("orders", true);
        var request = request(prepare("orders", "LIST", null), JTI);
        assertEquals(EmbedErrorCode.EMBED_VIEW_NOT_GRANTED, assertThrows(EmbedException.class,
                () -> service.issueDirect(ACTOR, 6, request)).getErrorCode());
        when(access.findPerson(SOURCE_KEY)).thenReturn(null);
        assertEquals(EmbedErrorCode.EXTERNAL_IDENTITY_NOT_MAPPED, assertThrows(EmbedException.class,
                () -> service.issueDirect(ACTOR, 7, request)).getErrorCode());
        verifyNoInteractions(users, launches);
    }

    @Test
    void queryUsesMappedUsersTaskPermissionsWithoutCreatingALaunch() throws Exception {
        var target = EmbedDirectTarget.parse("orders", "order-27", "VIEW", null, null);
        grant("orders", false);
        when(targets.recordEntryOptions(target, USER, "embed-record-options")).thenReturn(List.of("APPROVE"));
        var request = new RecordRequest("orders", ORIGIN, seal(target.requestBinding(true), APP, ORIGIN, JTI, 30), "order-27");
        assertEquals(List.of("APPROVE"), service.recordEntryOptions(ACTOR, 7, request));
        verifyNoInteractions(ids, launches, secrets);
    }

    private void grant(String entity, boolean list) {
        String key = EmbedDirectTarget.viewKey(APP, entity, list);
        var config = new EmbedLaunchConfiguration(new EmbedApplicationSnapshot(APP, "ACTIVE", null, 7),
                new EmbedViewSnapshot(key, key, list ? "LIST" : "FORM", "ACTIVE", 1),
                new EmbedGrantSnapshot(key, "ACTIVE", 600, null, 1));
        when(configurations.lockForUpdate(APP, entity, key, NOW)).thenReturn(Optional.of(config));
    }

    private EmbedDirectTarget prepare(String entity, String mode, String listKey) {
        var target = EmbedDirectTarget.parse(entity, null, mode, listKey, null);
        when(targets.materialize(org.mockito.ArgumentMatchers.eq(target), any(),
                org.mockito.ArgumentMatchers.eq(USER), any(), any(), any()))
                .thenReturn(new EmbedDirectTargetService.PreparedTarget(entity,
                        new EmbedReleaseSnapshot("release", 1, "LIST", "[]", "[]", "{}", "{}"), Map.of()));
        return target;
    }

    private Request request(EmbedDirectTarget target, String jti) throws Exception {
        return new Request(target.entityCode(), ORIGIN, seal(target.requestBinding(false), APP, ORIGIN, jti, 30),
                target.recordId(), target.formMode(), target.listKey(), target.taskId(), null);
    }

    private String seal(String target, String application, String origin, String jti, long lifetime) throws Exception {
        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY, "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD(("flow-embed-identity/2\n" + application).getBytes(StandardCharsets.UTF_8));
        byte[] encrypted = cipher.doFinal(json.writeValueAsBytes(Map.of("externalUserId", EXTERNAL_ID, "requestBinding", target,
                "parentOrigin", origin, "jti", jti, "expiresAt", NOW.plusSeconds(lifetime).getEpochSecond())));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array());
    }
}
