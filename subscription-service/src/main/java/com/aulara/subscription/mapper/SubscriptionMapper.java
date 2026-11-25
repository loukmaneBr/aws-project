package com.aulara.subscription.mapper;

import com.aulara.subscription.domain.entity.RenewalRequest;
import com.aulara.subscription.domain.entity.Subscription;
import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.dto.response.RenewalRequestResponse;
import com.aulara.subscription.dto.response.SubscriptionResponse;

public final class SubscriptionMapper {

    private SubscriptionMapper() {
    }

    public static SubscriptionResponse toResponse(Subscription s) {
        return toResponse(s, s.getStatus());
    }

    /**
     * M8: render with an explicit status, so a read can show the purely-derived display status
     * ({@code SubscriptionLifecycle.displayStatus}) without mutating/persisting the entity.
     */
    public static SubscriptionResponse toResponse(Subscription s, SubscriptionStatus status) {
        return new SubscriptionResponse(s.getId(), s.getStudentId(), s.getCourseId(), s.getType(), s.getTotalSessions(),
                s.getUsedSessions(), s.sessionsLeft(), s.getStartDate(), s.getEndDate(), s.getPrice(), status, s.getUpdatedAt());
    }

    public static RenewalRequestResponse toResponse(RenewalRequest r, Long studentId) {
        return new RenewalRequestResponse(r.getId(), r.getSubscriptionId(), studentId, r.getCourseId(),
                r.getRequestedByUserId(), r.getStatus(), r.isFirstPlan(), r.getCreatedAt());
    }
}
