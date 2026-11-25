package com.aulara.organization.dto.response;

/**
 * What the owner sees: active students and active teachers used against the plan's allowances (Phase 18, and the
 * per-band teacher limit). An {@code allowed} is null when the band cap is unknown — which the client shows as
 * "unlimited/contact us" rather than a scary zero — and {@code teachersUsed} is null when user-service could not be
 * asked (the figure degrades to "unknown"; it never fails the request).
 */
public record UsageResponse(int studentsUsed, Integer studentsAllowed, Long teachersUsed, Integer teachersAllowed) {

    /** Students only (the pre-teacher-limit shape). */
    public UsageResponse(int studentsUsed, Integer studentsAllowed) {
        this(studentsUsed, studentsAllowed, null, null);
    }
}
