package com.aulara.common.idempotency;

import java.util.Optional;

/**
 * Client-side write idempotency (BUILD_PLAN_V3 Phase 13): a client supplies an {@code Idempotency-Key}
 * on a money- or attendance-bearing write, and a duplicate of the same key returns the first outcome
 * instead of executing again — the foundation for resilient double-taps and offline replay. Keys are
 * namespaced per organization ({@code UNIQUE(organization_id, op_id)}), so an org-B replay of an
 * org-A key is a fresh operation.
 *
 * <p>Usage at an endpoint: {@link #claim} the key first; if it returns {@code false} the operation
 * already ran, so return {@link #resultOf its recorded outcome}; otherwise execute the side effect and
 * {@link #saveResult record} its outcome reference. The claim and the side effect run in one
 * transaction, so a rolled-back operation releases its claim. Phase 19 (receivables) reuses this verbatim.
 */
public interface ClientOperationStore {

    /**
     * Atomically claims {@code (organizationId, opId)} for {@code endpoint}.
     *
     * @return {@code true} if this is the first time (the caller should execute the operation);
     *         {@code false} if the key was already claimed (the caller should replay the outcome).
     */
    boolean claim(long organizationId, String opId, String endpoint);

    /** Records the outcome reference (ids + status, never a live document) of a claimed operation. */
    void saveResult(long organizationId, String opId, String resultRef);

    /** The recorded outcome reference, or empty if the operation is still in flight or unknown. */
    Optional<String> resultOf(long organizationId, String opId);
}
