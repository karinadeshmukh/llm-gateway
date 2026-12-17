package com.llmgateway.common.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PiiRedactorTest {

    @Test
    void redactsEmailsAndPhoneNumbers() {
        String raw = "Contact alice.smith@example.com or +1-415-555-0199 for details.";
        String redacted = PiiRedactor.redact(raw);

        assertThat(redacted).doesNotContain("alice.smith@example.com");
        assertThat(redacted).doesNotContain("415-555-0199");
        assertThat(redacted).contains("[REDACTED_EMAIL]");
        assertThat(redacted).contains("[REDACTED_PHONE]");
    }

    @Test
    void handlesNullAndPlainText() {
        assertThat(PiiRedactor.redact(null)).isNull();
        assertThat(PiiRedactor.redact("Explain Java records")).isEqualTo("Explain Java records");
    }
}
