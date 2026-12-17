package com.llmgateway.common.security;

import java.util.regex.Pattern;

/**
 * Redacts common PII (emails, phone numbers) before persisting opt-in prompt audit logs.
 */
public final class PiiRedactor {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");

    private static final Pattern PHONE_PATTERN =
            Pattern.compile("(?:\\+?\\d{1,3}[\\s.-]?)?(?:\\(\\d{2,4}\\)|\\d{2,4})[\\s.-]?\\d{3,4}[\\s.-]?\\d{3,4}");

    private PiiRedactor() {}

    public static String redact(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String noEmails = EMAIL_PATTERN.matcher(input).replaceAll("[REDACTED_EMAIL]");
        return PHONE_PATTERN.matcher(noEmails).replaceAll("[REDACTED_PHONE]");
    }
}
