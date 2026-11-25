package com.aulara.common.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tenant context is a ThreadLocal, but the circuit breaker in front of every inter-service call runs the call on
 * a worker thread. {@link TenantContext#propagating} must carry the caller's tenant across that hop — and only for
 * the duration of the task.
 */
class TenantContextPropagationTest {

    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @AfterEach
    void cleanUp() {
        TenantContext.clear();
        worker.shutdownNow();
    }

    @Test
    void aTaskRunOnAnotherThreadSeesTheCallersTenant() throws Exception {
        TenantContext.set(42L);
        assertThat(worker.submit(TenantContext.propagating(TenantContext::orgIdOrNull)::get).get()).isEqualTo(42L);
    }

    @Test
    void withoutPropagationTheWorkerThreadSeesNoTenant() throws Exception {
        TenantContext.set(42L); // this is the bug: the plain hop loses it
        assertThat(worker.submit(TenantContext::orgIdOrNull).get()).isNull();
    }

    @Test
    void theWorkerThreadIsLeftExactlyAsItWasFound() throws Exception {
        TenantContext.set(7L);
        worker.submit(() -> TenantContext.set(99L)).get();                                   // the worker already has its own value
        assertThat(worker.submit(TenantContext.propagating(TenantContext::orgIdOrNull)::get).get()).isEqualTo(7L);
        assertThat(worker.submit(TenantContext::orgIdOrNull).get()).isEqualTo(99L);          // …and it is restored, not cleared
        worker.submit(TenantContext::clear).get();
        worker.submit(TenantContext.propagating(TenantContext::orgIdOrNull)::get).get();
        assertThat(worker.submit(TenantContext::orgIdOrNull).get()).isNull();                // nothing leaks to the next request
    }

    @Test
    void withNoTenantTheTaskIsRunUnchanged() throws Exception {
        assertThat(worker.submit(TenantContext.propagating(TenantContext::orgIdOrNull)::get).get()).isNull();
    }
}
