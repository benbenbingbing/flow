package com.workflow.embed.infrastructure.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.embed.domain.EmbedException;
import com.workflow.embed.domain.ProtectedContext;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EmbedCryptographyTest {

    private static final byte[] AES_KEY = bytes(32, (byte) 7);
    private static final byte[] HMAC_KEY = bytes(32, (byte) 9);

    @Test
    void secretContainsAtLeastRequestedEntropyAndIsUrlSafe() {
        SecureEmbedSecretGenerator generator = new SecureEmbedSecretGenerator(new SecureRandom());

        String secret = generator.generate(32);

        assertEquals(32, Base64.getUrlDecoder().decode(secret).length);
        assertTrue(secret.matches("[A-Za-z0-9_-]+"));
        assertFalse(secret.contains("="));
    }

    @Test
    void contextUsesAadAndRoundTripsWithoutPlaintextEnvelope() {
        AesGcmEmbedContextProtection protection = protection();
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("supplierId", "S-10086");
        context.put("enabled", true);

        ProtectedContext launch = protection.protectLaunch("app-1", "launch-1", context);

        assertFalse(launch.ciphertext().contains("S-10086"));
        assertEquals(context, protection.unprotectLaunch("app-1", "launch-1", launch));
        assertThrows(EmbedException.class,
                () -> protection.unprotectLaunch("app-2", "launch-1", launch));
    }

    @Test
    void sessionReencryptionProducesDifferentEnvelopeAndRejectsWrongSessionAad() {
        AesGcmEmbedContextProtection protection = protection();
        Map<String, Object> context = Map.of("supplierId", "S-1");
        ProtectedContext first = protection.protectSession("app-1", "session-1", context);
        ProtectedContext second = protection.protectSession("app-1", "session-1", context);

        assertNotEquals(first.ciphertext(), second.ciphertext());
        assertEquals(first.digest(), second.digest());
        assertThrows(EmbedException.class, () -> protection.unprotectSession(
                "app-1", "session-2", first.ciphertext(), first.cipherKeyVersion()));
    }

    @Test
    void rotatedContextKeyDecryptsAcceptedOldEnvelopeAndWritesOnlyWithCurrentKey() {
        byte[] nextKey = bytes(32, (byte) 13);
        AesGcmEmbedContextProtection old = new AesGcmEmbedContextProtection(
                AES_KEY, "context-v1", HMAC_KEY, "hmac-v1",
                new ObjectMapper(), new SecureRandom());
        ProtectedContext oldEnvelope = old.protectLaunch(
                "app-1", "launch-1", Map.of("supplierId", "S-1"));
        LinkedHashMap<String, byte[]> rotationRing = new LinkedHashMap<>();
        rotationRing.put("context-v2", nextKey);
        rotationRing.put("context-v1", AES_KEY);
        AesGcmEmbedContextProtection rotated = new AesGcmEmbedContextProtection(
                rotationRing, "context-v2", HMAC_KEY, "hmac-v1",
                new ObjectMapper(), new SecureRandom());

        assertEquals(Map.of("supplierId", "S-1"),
                rotated.unprotectLaunch("app-1", "launch-1", oldEnvelope));
        assertEquals("context-v2", rotated.protectLaunch(
                "app-1", "launch-2", Map.of()).cipherKeyVersion());
    }

    private static AesGcmEmbedContextProtection protection() {
        return new AesGcmEmbedContextProtection(
                AES_KEY, "context-v1", HMAC_KEY, "hmac-v1",
                new ObjectMapper(), new SecureRandom());
    }

    private static byte[] bytes(int length, byte value) {
        byte[] bytes = new byte[length];
        java.util.Arrays.fill(bytes, value);
        return bytes;
    }
}
