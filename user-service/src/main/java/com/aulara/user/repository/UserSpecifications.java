package com.aulara.user.repository;

import com.aulara.common.security.Role;
import com.aulara.user.domain.entity.User;
import com.aulara.user.domain.entity.UserBranch;
import com.aulara.user.domain.enums.UserStatus;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

/** Dynamic filters for the admin user search — always org-scoped (Phase 03), plus role chip, status, campus and query. */
public final class UserSpecifications {

    private UserSpecifications() {
    }

    public static Specification<User> withFilters(Long organizationId, Role role, String q) {
        return withFilters(organizationId, role, q, null, null);
    }

    /**
     * @param status   ACTIVE or INACTIVE, or {@code null} for both
     * @param branchId only the people explicitly assigned to this campus ({@code null} = any); staff with no campus
     *                 link are organization-wide and are not "assigned" to any one campus
     */
    public static Specification<User> withFilters(Long organizationId, Role role, String q, UserStatus status,
                                                  Long branchId) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("organizationId"), organizationId));
            if (role != null) {
                predicates.add(cb.equal(root.get("role"), role));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), like),
                        cb.like(cb.lower(root.get("email")), like)));
            }
            if (branchId != null) {
                Subquery<Long> assigned = query.subquery(Long.class);
                Root<UserBranch> link = assigned.from(UserBranch.class);
                assigned.select(link.get("id")).where(
                        cb.equal(link.get("userId"), root.get("id")),
                        cb.equal(link.get("branchId"), branchId));
                predicates.add(cb.exists(assigned));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
