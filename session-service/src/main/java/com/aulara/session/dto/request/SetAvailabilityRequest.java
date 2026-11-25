package com.aulara.session.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** Replaces a teacher's weekly availability (Phase L) — the whole set at once. An empty list clears it. */
public record SetAvailabilityRequest(@NotNull @Valid List<AvailabilitySlotRequest> slots) {
}
