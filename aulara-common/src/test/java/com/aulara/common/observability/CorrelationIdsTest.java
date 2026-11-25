package com.aulara.common.observability;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdsTest {

    @AfterEach
    void cleanup() {
        MDC.clear();
    }

    @Test
    void sanitizeKeepsValidId() {
        String valid = "abc123-DEF456";
        assertThat(CorrelationIds.sanitizeOrNew(valid)).isEqualTo(valid);
    }

    @Test
    void sanitizeReplacesNullOrTooShortOrIllegal() {
        assertThat(CorrelationIds.sanitizeOrNew(null)).isNotBlank();
        assertThat(CorrelationIds.sanitizeOrNew("short")).hasSizeGreaterThanOrEqualTo(8); // < 8 chars replaced
        assertThat(CorrelationIds.sanitizeOrNew("has space")).doesNotContain(" ");        // illegal char replaced
        assertThat(CorrelationIds.sanitizeOrNew("a\nb\rc:injection")).doesNotContain("\n", "\r", ":");
    }

    @Test
    void currentReadsFromMdc() {
        assertThat(CorrelationIds.currentOrNull()).isNull();
        MDC.put(LogFields.CORRELATION_ID, "flow-1234");
        assertThat(CorrelationIds.currentOrNull()).isEqualTo("flow-1234");
    }
}
