package com.aulara.common.observability;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PII masking guard (Phase 27): proves the sanitizer never emits a whole address or a usable token —
 * the "no emails/tokens in logs" rule made a testable fact.
 */
class LogSanitizerTest {

    @Test
    void maskEmailKeepsDomainHidesLocalPart() {
        assertThat(LogSanitizer.maskEmail("jane@example.com")).isEqualTo("j***@example.com");
        assertThat(LogSanitizer.maskEmail("a@b.co")).isEqualTo("a***@b.co");
    }

    @Test
    void maskEmailRevealsNothingForNonAddresses() {
        assertThat(LogSanitizer.maskEmail(null)).isEqualTo("<none>");
        assertThat(LogSanitizer.maskEmail("   ")).isEqualTo("<none>");
        assertThat(LogSanitizer.maskEmail("not-an-email")).isEqualTo("***");
        assertThat(LogSanitizer.maskEmail("@nolocal.com")).isEqualTo("***"); // no local part to keep
    }

    @Test
    void maskEmailNeverContainsTheFullLocalPart() {
        String masked = LogSanitizer.maskEmail("sensitive.name@school.example");
        assertThat(masked).doesNotContain("sensitive.name").endsWith("@school.example");
    }

    @Test
    void maskTokenShowsOnlyAShortPrefix() {
        assertThat(LogSanitizer.maskToken("abcdef123456")).isEqualTo("abcd***");
        assertThat(LogSanitizer.maskToken("xy")).isEqualTo("xy***");
        assertThat(LogSanitizer.maskToken(null)).isEqualTo("<none>");
    }
}
