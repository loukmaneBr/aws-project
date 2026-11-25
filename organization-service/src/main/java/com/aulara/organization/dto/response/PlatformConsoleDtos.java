package com.aulara.organization.dto.response;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * The read models of the platform operator's console (matrix rows PA-02 .. PA-23). They describe schools as the
 * operator sees them: registry and commercial data plus a few aggregate counts. They never carry tenant records
 * (no student, teacher or parent rows): only how many there are.
 */
public final class PlatformConsoleDtos {

    private PlatformConsoleDtos() {
    }

    /** The paged envelope every list in this API uses. */
    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
        public static <T> PageResponse<T> of(org.springframework.data.domain.Page<T> page) {
            return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(),
                    page.getTotalPages());
        }
    }

    /** Head counts of a school; {@code null} when user-service could not be reached. */
    public record UserCounts(long users, long teachers, long students, long parents, long staff) {
    }

    /** One row of the schools list. */
    public record SchoolRow(
            Long id,
            String slug,
            String name,
            String timezone,
            String status,
            String city,
            String country,
            boolean publicListed,
            boolean directoryBlocked,
            boolean directoryFeatured,
            String signupReview,
            String bandCode,
            String subscriptionStatus,
            String billingInterval,
            LocalDate trialEndsAt,
            int studentsUsed,
            Integer studentsAllowed,
            Integer teachersAllowed,
            Long teachersUsed,
            Long usersTotal,
            LocalDateTime createdAt) {
    }

    /** A school's usage against its plan limits (PA-15). */
    public record Usage(
            String bandCode,
            int studentsUsed,
            Integer studentsAllowed,
            Long teachersUsed,
            Integer teachersAllowed,
            Long usersTotal,
            Long parents,
            Long staff) {
    }

    /** Who owns the school (from user-service). */
    public record OwnerInfo(Long userId, String name, String email, boolean active) {
    }

    public record SlugChangeRow(String oldSlug, String newSlug, LocalDateTime changedAt, String changedBy) {
    }

    /**
     * Where a school is in its life: signup, trial, live, leaving (PA-23). {@code lastExportAt} is when the owner last
     * exported the school's data (null = never) — a timestamp only, so support can tell whether a school that is about
     * to be purged has taken its data.
     */
    public record Lifecycle(
            String status,
            LocalDateTime createdAt,
            String signupReview,
            LocalDateTime signupEmailVerifiedAt,
            LocalDateTime signupReviewedAt,
            String signupReviewNote,
            LocalDateTime offboardRequestedAt,
            LocalDateTime archivedAt,
            LocalDateTime purgeEligibleAt,
            String subscriptionStatus,
            LocalDateTime lastExportAt) {
    }

    public record AuditRow(Long id, LocalDateTime occurredAt, String actor, String action, Long organizationId,
                           String organizationSlug, String summary) {
    }

    /** Everything the operator needs on one screen (PA-07, PA-22). */
    public record SchoolOverview(
            OrganizationResponse organization,
            SaasSubscriptionResponse subscription,
            Usage usage,
            OwnerInfo owner,
            Lifecycle lifecycle,
            List<SlugChangeRow> slugHistory,
            List<AuditRow> recentActivity) {
    }

    /** One entry of the signup review queue (PA-09). */
    public record SignupRow(
            Long organizationId,
            String slug,
            String name,
            String timezone,
            String ownerEmail,
            String state,
            LocalDateTime createdAt,
            LocalDateTime emailVerifiedAt) {
    }

    public record Alert(String kind, String severity, Long organizationId, String slug, String message,
                        LocalDate since) {
    }

    public record GrowthPoint(String month, long newSchools, long totalSchools) {
    }

    /** The global dashboard (PA-17, PA-19). */
    public record PlatformStats(
            long schools,
            Map<String, Long> schoolsByStatus,
            Map<String, Long> schoolsByBand,
            long pendingReview,
            long unverifiedSignups,
            long offboardingRequests,
            long studentsTotal,
            Long teachersTotal,
            Long usersTotal,
            BigDecimal monthlyRecurringRevenue,
            String currency,
            List<Alert> alerts) {
    }
}
