package com.aulara.user.domain.enums;

import com.aulara.common.security.Capability;

import java.util.Set;

/**
 * Named bundles of {@link Capability} for common hires (Phase K), so an admin picks a role preset
 * instead of hand-checking a dozen boxes. An admin may still add explicit capabilities on top of (or
 * instead of) a preset. These sets are house defaults, meant to be tuned, not a fixed contract.
 */
public enum CapabilityPreset {

    /** Front desk: take payments, mark attendance, enrol students. */
    RECEPTION(Set.of(Capability.RECORD_PAYMENT, Capability.MARK_ATTENDANCE, Capability.MANAGE_ENROLLMENTS,
            Capability.MANAGE_SUBSCRIPTIONS)),

    /** Finance desk: money and reporting, no scheduling. */
    FINANCE(Set.of(Capability.RECORD_PAYMENT, Capability.VIEW_FINANCE, Capability.RUN_REPORTS)),

    /** Branch lead: runs a location day-to-day (everything delegable except user/course admin). */
    BRANCH_LEAD(Set.of(Capability.MANAGE_SUBSCRIPTIONS, Capability.RECORD_PAYMENT, Capability.VIEW_FINANCE, Capability.MARK_ATTENDANCE,
            Capability.MANAGE_SESSIONS, Capability.MANAGE_SCHEDULE_TEMPLATES, Capability.DECIDE_CHANGE_REQUESTS,
            Capability.MANAGE_ENROLLMENTS, Capability.MANAGE_COURSES, Capability.MANAGE_ROOMS,
            Capability.RUN_REPORTS));

    private final Set<Capability> capabilities;

    CapabilityPreset(Set<Capability> capabilities) {
        this.capabilities = capabilities;
    }

    public Set<Capability> capabilities() {
        return capabilities;
    }
}
