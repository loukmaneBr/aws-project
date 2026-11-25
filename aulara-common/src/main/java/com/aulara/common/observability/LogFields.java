package com.aulara.common.observability;

/**
 * Canonical MDC keys every Aulara service logs with. Filters in this library populate them per
 * request; log configuration may reference them (e.g. {@code %X{correlationId}}) and the future
 * JSON log encoder (BUILD_PLAN_V3 Phase 27) emits them as structured fields.
 */
public final class LogFields {

    public static final String CORRELATION_ID = "correlationId";
    public static final String USER_ID = "userId";
    public static final String ORG_ID = "orgId";

    private LogFields() {
    }
}
