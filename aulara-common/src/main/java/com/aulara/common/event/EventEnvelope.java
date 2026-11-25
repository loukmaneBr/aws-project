package com.aulara.common.event;

import com.aulara.common.observability.CorrelationIds;
import com.aulara.common.security.TenantContext;

import java.time.Instant;
import java.util.UUID;

/**
 * Envelope-v2 field sources for the records' producer-side constructors: each event record's
 * compact constructor calls these so existing publish sites gain a fully populated envelope with
 * zero service changes. Organization and correlation come from the request-scoped contexts and are
 * {@code null} when publishing happens outside a request (e.g. schedulers) until those paths set
 * their own context.
 */
public final class EventEnvelope {

    /** Current envelope version stamped by the producer-side constructors. */
    public static final int CURRENT_VERSION = 1;

    private EventEnvelope() {
    }

    public static UUID newEventId() {
        return UUID.randomUUID();
    }

    public static Instant now() {
        return Instant.now();
    }

    public static Long currentOrgId() {
        return TenantContext.orgIdOrNull();
    }

    public static String currentCorrelationId() {
        return CorrelationIds.currentOrNull();
    }
}
