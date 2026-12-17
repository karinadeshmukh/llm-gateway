package com.llmgateway.common.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApiKeyHasherTest {

    @Test
    void generateRawKeyHasExpectedPrefixAndUniqueness() {
        String k1 = ApiKeyHasher.generateRawKey();
        String k2 = ApiKeyHasher.generateRawKey();

        assertThat(k1).startsWith(ApiKeyHasher.KEY_PREFIX);
        assertThat(k1).hasSizeGreaterThan(30);
        assertThat(k1).isNotEqualTo(k2);
    }

    @Test
    void sha256HexIsDeterministicAndMatchesConstantTime() {
        String raw = ApiKeyHasher.generateRawKey();
        String hash1 = ApiKeyHasher.sha256Hex(raw);
        String hash2 = ApiKeyHasher.sha256Hex(raw);

        assertThat(hash1).hasSize(64).isEqualTo(hash2);
        assertThat(ApiKeyHasher.matches(raw, hash1)).isTrue();
        assertThat(ApiKeyHasher.matches(raw + "x", hash1)).isFalse();
        assertThat(ApiKeyHasher.matches(null, hash1)).isFalse();
    }

    @Test
    void extractPrefixTruncatesSafely() {
        String raw = "sk-gw-1234567890abcdef";
        assertThat(ApiKeyHasher.extractPrefix(raw)).isEqualTo("sk-gw-123456");
    }

    @Test
    void blankKeyThrows() {
        assertThatThrownBy(() -> ApiKeyHasher.sha256Hex("  "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
