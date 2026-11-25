package com.aulara.organization.domain.enums;

/**
 * Tenant lifecycle (BUILD_PLAN_V3 Phase 02). Transitions are platform-triggered until Phase 17
 * automates trial expiry. {@code SUSPENDED} blocks tenant logins (enforced at the gateway from
 * Phase 04) without destroying data; {@code ARCHIVED} is terminal (offboarding, Phase 26).
 */
public enum OrganizationStatus {
    /** Phase 25: signed up but email-unverified — inert (no trial, no OrganizationCreated) until verified or purged. */
    PENDING_VERIFICATION,
    TRIAL,
    ACTIVE,
    PAST_DUE,
    SUSPENDED,
    ARCHIVED
}
