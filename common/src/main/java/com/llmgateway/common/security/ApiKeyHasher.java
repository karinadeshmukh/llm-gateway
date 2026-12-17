package com.llmgateway.common.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Generates and hashes tenant API keys using SHA-256 with constant-time comparison.
 * High-entropy random keys (192 bits) do not require slow password hashing (bcrypt/argon2),
 * which would add ~100ms to every gateway request.
 */
public final class ApiKeyHasher {

    public static final String KEY_PREFIX = "sk-gw-";
    private static final int RANDOM_BYTES = 24; // 192 bits of entropy
    private static final int DISPLAY_PREFIX_LENGTH = 12;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private ApiKeyHasher() {}

    public static String generateRawKey() {
        byte[] bytes = new byte[RANDOM_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return KEY_PREFIX + BASE64_URL.encodeToString(bytes);
    }

    public static String extractPrefix(String rawKey) {
        if (rawKey == null || rawKey.length() <= DISPLAY_PREFIX_LENGTH) {
            return rawKey;
        }
        return rawKey.substring(0, DISPLAY_PREFIX_LENGTH);
    }

    public static String sha256Hex(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new IllegalArgumentException("API key must not be blank");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawKey.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    /**
     * Constant-time comparison of a raw key against a stored SHA-256 hex digest.
     */
    public static boolean matches(String rawKey, String expectedSha256Hex) {
        if (rawKey == null || expectedSha256Hex == null) {
            return false;
        }
        byte[] actual = sha256Hex(rawKey).getBytes(StandardCharsets.US_ASCII);
        byte[] expected = expectedSha256Hex.getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(actual, expected);
    }
}
