package com.aulara.common.security;

import java.util.Arrays;

/**
 * The flag-aware gate for a delegable write (Phase K rollout). With {@code aulara.rbac.capabilities}
 * <b>off</b> it behaves exactly like the legacy {@code requireAdmin()} gate — OWNER/ORG_ADMIN
 * only — so enforcement ships dark with no behaviour change. <b>On</b>, it requires the specific
 * {@link Capability} (OWNER/ORG_ADMIN hold all implicitly, so a delegated staff member with the grant
 * also passes). Callers still bound the action to their branch(es) via
 * {@link CurrentUserContext#outOfBranchScope(Long)} at the resource — a capability is never enough on
 * its own for a branch-scoped caller.
 *
 * <p>One shared bean, registered by {@code AularaCommonAutoConfiguration}, so every service enforces
 * the same way rather than each re-deriving the flag.
 */
public class CapabilityGuard {

    private final boolean enabled;

    public CapabilityGuard(boolean enabled) {
        this.enabled = enabled;
    }

    /** Requires the capability when enabled; otherwise the legacy admin-level gate (OWNER/ORG_ADMIN). */
    public void require(Capability capability) {
        if (enabled) {
            CurrentUserContext.requireCapability(capability);
        } else {
            CurrentUserContext.requireAdmin();
        }
    }

    /**
     * The gate for an operational surface that predates capabilities and was open to every staff-level role
     * (OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF) — the receivables desk, for one. With the flag <b>off</b> exactly
     * those roles keep it, so nothing changes; <b>on</b>, the caller must hold {@code capability} (admins hold
     * all), so a front-desk account sees and does only what it was granted.
     */
    public void requireStaffOr(Capability capability) {
        if (enabled) {
            CurrentUserContext.requireCapability(capability);
        } else {
            CurrentUserContext.requireRole(Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF);
        }
    }

    /**
     * Non-throwing form of {@link #requireStaffOr}, accepting any one of the given capabilities. For a read that a
     * family member also has (a parent's own receipt): staff-side access is decided here, anyone else falls through
     * to the family check.
     */
    public boolean isStaffWith(Capability... anyOf) {
        CurrentUser me = CurrentUserContext.get();
        if (me == null || me.role() == null) {
            return false;
        }
        if (!enabled) {
            return me.hasAnyRole(Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF);
        }
        return me.role().isAdminLevel() || Arrays.stream(anyOf).anyMatch(me.capabilities()::contains);
    }

    /**
     * Non-throwing: true only when enforcement is enabled AND the caller holds the capability (admins hold
     * all). Use this to add a capability-based allow-path alongside another (e.g. a session's own
     * teacher), so that with the flag off nothing new is permitted.
     */
    public boolean allows(Capability capability) {
        return enabled && CurrentUserContext.hasCapability(capability);
    }

    public boolean enabled() {
        return enabled;
    }
}
