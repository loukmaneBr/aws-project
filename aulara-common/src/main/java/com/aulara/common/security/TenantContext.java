package com.aulara.common.security;

import com.aulara.common.exception.ForbiddenException;

/**
 * Request-scoped holder for the caller's organization (tenant) id, populated by
 * {@link IdentityFilter} from the gateway-injected {@code X-Org-Id} header and cleared at the end
 * of each request. Mirrors {@link CurrentUserContext}: a {@link ThreadLocal}, one request per
 * thread (including virtual threads).
 *
 * <p>Until the gateway injects the header (BUILD_PLAN_V3 Phase 04) the context is simply empty;
 * {@link #orgIdOrNull()} then returns {@code null} and {@link #require()} throws.
 */
public final class TenantContext {

    private static final ThreadLocal<Long> HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(Long organizationId) {
        HOLDER.set(organizationId);
    }

    /** @return the current organization id, or {@code null} if no tenant context is present. */
    public static Long orgIdOrNull() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    /** @return the current organization id, or throws {@link ForbiddenException} if absent. */
    public static Long require() {
        Long orgId = HOLDER.get();
        if (orgId == null) {
            throw new ForbiddenException("No tenant context present on this request");
        }
        return orgId;
    }

    /**
     * Wraps {@code task} so it runs with the CALLER'S tenant even when it is executed on another thread.
     *
     * <p>The context is a {@link ThreadLocal}, so it does not follow work that is handed to a worker thread — and the
     * Resilience4j circuit breaker every inter-service gateway goes through does exactly that (its time limiter runs the
     * call on an executor). Without this, {@link TenantForwardingInterceptor} sees no tenant inside the guarded call,
     * sends no {@code X-Org-Id}, and the callee falls back to organization #1. The tenant is captured NOW (on the calling
     * thread), set for the duration of the task, and the worker thread's previous value is restored afterwards.
     */
    public static <T> java.util.function.Supplier<T> propagating(java.util.function.Supplier<T> task) {
        Long captured = HOLDER.get();
        if (captured == null) {
            return task; // no tenant to carry: behave exactly as before
        }
        return () -> {
            Long previous = HOLDER.get();
            HOLDER.set(captured);
            try {
                return task.get();
            } finally {
                if (previous == null) {
                    HOLDER.remove();
                } else {
                    HOLDER.set(previous);
                }
            }
        };
    }
}
