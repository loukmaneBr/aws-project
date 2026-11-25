package com.aulara.session.dto.response;

import com.aulara.session.domain.enums.GenerationOutcome;

import java.time.LocalDate;

/** One generation-ledger row for the run-visibility endpoint (Phase 22). */
public record GenerationLedgerResponse(
        Long id,
        Long templateId,
        LocalDate occurrenceDate,
        GenerationOutcome outcome,
        Long sessionId
) {
}
