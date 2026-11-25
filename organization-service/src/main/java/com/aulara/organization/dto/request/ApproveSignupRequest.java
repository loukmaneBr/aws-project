package com.aulara.organization.dto.request;

import jakarta.validation.constraints.Size;

/** Optional note recorded with an approval. */
public record ApproveSignupRequest(@Size(max = 500) String note) {
}
