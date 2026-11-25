package com.aulara.organization.dto.request;

import com.aulara.organization.domain.enums.OrganizationStatus;
import jakarta.validation.constraints.NotNull;

/** Platform status transition (e.g. TRIAL → ACTIVE, ACTIVE → SUSPENDED). */
public record UpdateOrganizationStatusRequest(
        @NotNull OrganizationStatus status
) {
}
