package com.aulara.session.repository;

import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.enums.SessionStatus;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Dynamic filters for the scoped session queries (today | upcoming | past, status, course, role),
 * always org-scoped. The today/upcoming/past boundaries are computed by the caller against the
 * organization's timezone (Phase 07) and passed in.
 */
public final class SessionSpecifications {

    private SessionSpecifications() {
    }

    public static Specification<Session> withFilters(Long organizationId, String scope, SessionStatus status,
                                                     Long courseId, Long teacherId, Collection<Long> groupIds,
                                                     LocalDateTime startOfToday, LocalDateTime startOfTomorrow) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("organizationId"), organizationId));

            if (scope != null) {
                switch (scope) {
                    case "today" -> {
                        predicates.add(cb.greaterThanOrEqualTo(root.get("startTime"), startOfToday));
                        predicates.add(cb.lessThan(root.get("startTime"), startOfTomorrow));
                    }
                    case "upcoming" -> predicates.add(cb.greaterThanOrEqualTo(root.get("startTime"), startOfTomorrow));
                    case "past" -> predicates.add(cb.lessThan(root.get("startTime"), startOfToday));
                    default -> { /* unknown scope: no time filter */ }
                }
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (courseId != null) {
                predicates.add(cb.equal(root.get("courseId"), courseId));
            }
            if (teacherId != null) {
                predicates.add(cb.equal(root.get("teacherId"), teacherId));
            }
            if (groupIds != null) {
                if (groupIds.isEmpty()) {
                    predicates.add(cb.disjunction()); // scoped caller with no groups sees nothing
                } else {
                    predicates.add(root.get("groupId").in(groupIds));
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /**
     * Delta read (Phase 16): rows changed since the client's checkpoint. Composed with
     * {@link #withFilters} rather than added as another parameter — it is an orthogonal concern and
     * that argument list is already long enough to be a hazard.
     */
    public static Specification<Session> updatedAfter(LocalDateTime checkpoint) {
        return (root, query, cb) -> cb.greaterThan(root.get("updatedAt"), checkpoint);
    }

    /**
     * Phase E branch confinement as a SQL predicate (M7): a branch-scoped caller sees only their
     * branches' rows plus org-wide rows ({@code branch_id IS NULL}). Composed like
     * {@link #updatedAfter} so the row cap bounds the already-branch-correct set rather than a
     * window that is then filtered in memory — the pre-M7 code capped at 500 first and filtered
     * after, so a scoped caller could see far fewer than their branch actually holds. Mirrors
     * {@link com.aulara.common.security.CurrentUserContext#outOfBranchScope}: an empty/absent scope
     * adds no predicate and is applied by the caller only when the scope is present.
     */
    public static Specification<Session> withinBranchScope(Collection<Long> branchIds) {
        return (root, query, cb) ->
                cb.or(cb.isNull(root.get("branchId")), root.get("branchId").in(branchIds));
    }
}
