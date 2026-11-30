package br.com.fasttique.common.util;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Opaque token generator: 32 random bytes (256 bits) encoded as base64url
 * without padding, used for QR tokens and Magic Links (data-model.md §1).
 */
public final class TokenGenerator {

    private static final int TOKEN_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private TokenGenerator() {
    }

    public static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * UUIDv4 opaque token. Accepted by Constitution Principle IV for QR/entry
     * tokens and used for ticket QR codes in the MVP.
     */
    public static String newUuid() {
        return java.util.UUID.randomUUID().toString();
    }
}
