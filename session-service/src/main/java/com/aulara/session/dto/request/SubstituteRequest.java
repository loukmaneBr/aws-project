package com.aulara.session.dto.request;

import jakarta.validation.constraints.NotNull;

/** Assign a substitute teacher to a session (Phase 23). */
public record SubstituteRequest(
        @NotNull Long substituteTeacherId
) {
}
