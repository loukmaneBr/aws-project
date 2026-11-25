/**
 * Aulara shared library.
 *
 * <p>Holds the contracts that must stay identical across services — RabbitMQ event records,
 * the standard {@code ApiError} envelope, cross-service security helpers (the
 * {@code X-User-Id} / {@code X-User-Role} identity model), and shared constants.
 *
 * <p>Populated in Step 2 of the build plan; intentionally minimal in Step 1.
 */
package com.aulara.common;
