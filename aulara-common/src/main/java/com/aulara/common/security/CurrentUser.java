package com.aulara.common.security;

import java.util.Set;

/**
 * The trusted identity of the caller for the current request, derived from the gateway headers.
 * {@code branches} are the caller's assigned branch ids (Phase E): empty means no branch assignment
 * (org-wide for a staff role, or not applicable for admins/family). {@code capabilities} are the
 * delegable write capabilities the caller holds (Phase K): empty for admins (who hold all implicitly)
 * and for family/read-only roles. Immutable.
 */
public record CurrentUser(Long userId, Role role, Set<Long> branches, Set<Capability> capabilities) {

    public CurrentUser {
        branches = branches == null ? Set.of() : Set.copyOf(branches);
        capabilities = capabilities == null ? Set.of() : Set.copyOf(capabilities);
    }

    /** Convenience for callers/tests that carry no branch scope and no capabilities. */
    public CurrentUser(Long userId, Role role) {
        this(userId, role, Set.of(), Set.of());
    }

    /** Convenience for callers/tests that carry a branch scope but no explicit capabilities. */
    public CurrentUser(Long userId, Role role, Set<Long> branches) {
        this(userId, role, branches, Set.of());
    }

    public boolean hasAnyRole(Role... roles) {
        if (role == null || roles == null) {
            return false;
        }
        for (Role candidate : roles) {
            if (candidate == role) {
                return true;
            }
        }
        return false;
    }
}
