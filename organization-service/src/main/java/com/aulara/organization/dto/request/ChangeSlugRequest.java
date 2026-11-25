package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Platform request to give a school a new slug (its public identity and login selector). */
public record ChangeSlugRequest(@NotBlank @Size(max = 50) String slug) {
}
