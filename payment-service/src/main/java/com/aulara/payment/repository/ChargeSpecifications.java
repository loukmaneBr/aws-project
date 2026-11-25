package com.aulara.payment.repository;

import com.aulara.payment.domain.entity.Charge;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Dynamic filters for the charge listing (M7). Everything expressible as a column predicate —
 * org, optional student, and Phase E branch confinement — is pushed into SQL so paging and totals
 * are computed by the database over the full matching set, not an arbitrary in-memory scan cap.
 * Status and overdue stay <b>derived</b> (computed from coverage and due date), so the service
 * still materializes and filters those in memory; see {@code ChargeService.listCharges}.
 */
public final class ChargeSpecifications {

    private ChargeSpecifications() {
    }

    public static Specification<Charge> forListing(Long organizationId, Long studentId,
                                                   Collection<Long> branchIds) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("organizationId"), organizationId));
            if (studentId != null) {
                predicates.add(cb.equal(root.get("studentId"), studentId));
            }
            if (branchIds != null) {
                // Mirrors CurrentUserContext.outOfBranchScope: org-wide rows (branch_id IS NULL)
                // stay visible to a branch-scoped caller alongside their own branches.
                predicates.add(cb.or(cb.isNull(root.get("branchId")), root.get("branchId").in(branchIds)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
