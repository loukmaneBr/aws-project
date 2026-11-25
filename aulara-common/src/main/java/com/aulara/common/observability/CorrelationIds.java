package com.aulara.common.observability;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Correlation-id conventions: one id per originating request, carried on the {@code X-Correlation-Id}
 * HTTP header, the {@code x-correlation-id} AMQP message header, the MDC, and the event envelope —
 * so a flow can be followed across services and the broker from a single grep.
 */
public final class CorrelationIds {

    /** HTTP header, accepted from clients (sanitized) and echoed on responses. */
    public static final String HTTP_HEADER = "X-Correlation-Id";
    /** AMQP message header set on publish and restored into the MDC on consume. */
    public static final String AMQP_HEADER = "x-correlation-id";

    /** Accepted client-supplied shape; anything else is replaced by a fresh id (log-injection guard). */
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    private CorrelationIds() {
    }

    /** @return the current request/message correlation id from the MDC, or {@code null}. */
    public static String currentOrNull() {
        return MDC.get(LogFields.CORRELATION_ID);
    }

    /** @return {@code candidate} if it is a valid correlation id, else a freshly generated one. */
    public static String sanitizeOrNew(String candidate) {
        if (candidate != null && VALID.matcher(candidate).matches()) {
            return candidate;
        }
        return newId();
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }
}
