package com.aulara.session.dto.response;

/** The outcome tally of one generation run for an org (Phase 22) — the ops view of scheduling health. */
public record GenerationRunSummary(
        long organizationId,
        int created,
        int skippedHoliday,
        int conflicts
) {
}
