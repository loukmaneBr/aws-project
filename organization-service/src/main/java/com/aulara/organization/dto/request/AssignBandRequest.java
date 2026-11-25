package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Moves a tenant to another price band. The cap is advisory here; Phase 18 enforces it. */
public record AssignBandRequest(@NotBlank String bandCode) {
}
