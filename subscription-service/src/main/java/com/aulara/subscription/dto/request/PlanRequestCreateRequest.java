package com.aulara.subscription.dto.request;

import jakarta.validation.constraints.NotNull;

/**
 * A family's ask for a FIRST plan on a course the student holds no subscription for yet. The admin
 * decides the plan details (type, sessions, dates, price) at approval — the family only names the
 * target, mirroring the renewal flow's "the center will confirm shortly".
 */
public record PlanRequestCreateRequest(
        @NotNull Long studentId,
        @NotNull Long courseId
) {
}
