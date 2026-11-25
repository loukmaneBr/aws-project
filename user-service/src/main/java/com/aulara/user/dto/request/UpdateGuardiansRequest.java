package com.aulara.user.dto.request;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/** The complete set of guardians of a minor student: what is not listed is unlinked, what is new is linked. */
public record UpdateGuardiansRequest(@NotEmpty List<Long> guardianUserIds) {
}
