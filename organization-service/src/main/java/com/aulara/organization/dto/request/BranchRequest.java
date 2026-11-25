package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Tenant branch create/update (Phase 17, R1-B). There is no limit on branch count, by decision D1. */
public record BranchRequest(
        @NotBlank @Size(max = 255) String name,
        @Size(max = 500) String address,
        Boolean active
) {
}
