package com.aulara.user.dto.request;

import com.aulara.common.security.Capability;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** Replaces a staff/teacher user's delegable capabilities (Phase K). An empty list clears them. */
public record UpdateCapabilitiesRequest(@NotNull List<Capability> capabilities) {
}
