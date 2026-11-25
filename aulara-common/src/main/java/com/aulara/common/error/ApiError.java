package com.aulara.common.error;

import java.time.LocalDateTime;
import java.util.List;

/**
 * The standard error envelope, identical across every service (blueprint §14.2), extended with
 * {@code path}, optional {@code fieldErrors} for validation failures, and an optional machine-readable
 * {@code code} (Phase 14) so a client can branch on the reason — {@code refresh_reused},
 * {@code version_conflict}, … — instead of parsing human prose. {@code code} is null on errors that
 * carry no specific vocabulary, and additive: existing consumers ignore it.
 */
public record ApiError(
        LocalDateTime timestamp,
        int status,
        String message,
        String path,
        String code,
        List<FieldValidationError> fieldErrors
) {
    public static ApiError of(int status, String message, String path) {
        return new ApiError(LocalDateTime.now(), status, message, path, null, List.of());
    }

    public static ApiError of(int status, String message, String path, List<FieldValidationError> fieldErrors) {
        return new ApiError(LocalDateTime.now(), status, message, path, null, fieldErrors);
    }

    /** Error carrying a machine-readable code (e.g. {@code refresh_reused}). */
    public static ApiError coded(int status, String message, String path, String code) {
        return new ApiError(LocalDateTime.now(), status, message, path, code, List.of());
    }
}
