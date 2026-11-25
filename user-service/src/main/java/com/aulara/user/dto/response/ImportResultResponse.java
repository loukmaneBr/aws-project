package com.aulara.user.dto.response;

/**
 * The outcome of a confirmed import: how many records were created in the (single) transaction and how
 * many rows were skipped (invalid + duplicate). On success {@code status} is COMMITTED.
 */
public record ImportResultResponse(
        long jobId,
        String status,
        int created,
        int skipped,
        String message
) {
}
