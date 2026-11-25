package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The stated reason for an operator action that changes access or voids money (suspend, cancel, void).
 * Mandatory by design: these are exactly the actions someone will need explained months later.
 */
public record ReasonRequest(@NotBlank @Size(max = 500) String reason) {
}
