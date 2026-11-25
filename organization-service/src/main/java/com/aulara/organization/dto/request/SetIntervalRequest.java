package com.aulara.organization.dto.request;

import com.aulara.organization.domain.enums.BillingInterval;
import jakarta.validation.constraints.NotNull;

/** Sets a tenant's billing cadence (Phase G). Takes effect on the next draft/renewal, never retroactively. */
public record SetIntervalRequest(@NotNull BillingInterval interval) {
}
