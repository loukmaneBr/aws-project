package com.aulara.common.security;

import com.aulara.common.exception.ForbiddenException;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/**
 * Request-scoped holder for the {@link CurrentUser}, populated by {@link IdentityFilter} and cleared
 * at the end of each request. Backed by a {@link ThreadLocal} (each request runs on its own thread,
 * including virtual threads).
 */
public final class CurrentUserContext {

    private static final ThreadLocal<CurrentUser> HOLDER = new ThreadLocal<>();

    private CurrentUserContext() {
    }

    public static void set(CurrentUser user) {
        HOLDER.set(user);
    }

    /** @return the current identity, or {@code null} if none was supplied. */
    public static CurrentUser get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    /** @return the current identity, or throws {@link ForbiddenException} if none is present. */
    public static CurrentUser require() {
        CurrentUser user = HOLDER.get();
        if (user == null) {
            throw new ForbiddenException("No trusted identity present on this request");
        }
        return user;
    }

    /** Ensures the caller holds one of the given roles, else throws {@link ForbiddenException}. */
    public static void requireRole(Role... roles) {
        CurrentUser user = require();
        if (!user.hasAnyRole(roles)) {
            throw new ForbiddenException("Access denied; requires one of roles " + Arrays.toString(roles));
        }
    }

    /** Ensures the caller is an admin-level role (OWNER or ORG_ADMIN). */
    public static void requireAdmin() {
        requireRole(Role.OWNER, Role.ORG_ADMIN);
    }

    /** Ensures the caller is the organization OWNER (billing/plan, admin management, org deletion). */
    public static void requireOwner() {
        requireRole(Role.OWNER);
    }

    /**
     * The caller's branch confinement (Phase E). {@code empty} means unrestricted — OWNER/ORG_ADMIN, no
     * or internal identity, or a role scoped some other way (PARENT/STUDENT are row-level). A present
     * <em>non-empty</em> set means the caller — BRANCH_MANAGER/STAFF/TEACHER — may only touch those
     * branches; org-wide rows ({@code branch_id IS NULL}) remain visible and are handled by the caller.
     *
     * <p>A branch-scoped role that carries <em>no</em> branch assignment (empty set) is treated as
     * unrestricted, not confined-to-nothing: Phase E only tightens access for a caller who actually has
     * branches, so an unassigned teacher keeps the pre-Phase-E org-wide reach rather than being denied all.
     */
    public static Optional<Set<Long>> branchScope() {
        CurrentUser me = HOLDER.get();
        if (me == null || me.role() == null) {
            return Optional.empty();
        }
        return switch (me.role()) {
            case BRANCH_MANAGER, STAFF, TEACHER ->
                    me.branches().isEmpty() ? Optional.empty() : Optional.of(me.branches());
            default -> Optional.empty();
        };
    }

    /**
     * Ensures the caller holds a delegable write capability (Phase K). OWNER/ORG_ADMIN implicitly hold
     * every one; any other role must carry it explicitly. Callers combine this with {@link #branchScope()}
     * to bound the action to the caller's own branch(es).
     */
    public static void requireCapability(Capability capability) {
        CurrentUser user = require();
        if (user.role() != null && user.role().isAdminLevel()) {
            return;
        }
        if (!user.capabilities().contains(capability)) {
            throw new ForbiddenException("Access denied; requires capability " + capability);
        }
    }

    /** @return whether the caller holds the capability (admins hold all); false if there is no identity. */
    public static boolean hasCapability(Capability capability) {
        CurrentUser user = HOLDER.get();
        if (user == null || user.role() == null) {
            return false;
        }
        return user.role().isAdminLevel() || user.capabilities().contains(capability);
    }

    /**
     * True when the caller is branch-scoped (BRANCH_MANAGER/STAFF/TEACHER) and the given branch is not
     * one of theirs (Phase E enforcement helper). An org-wide row ({@code branchId == null}) is always
     * in scope, and admins/family (empty scope) are never out of scope. Callers use this to filter a
     * list or to treat an out-of-scope single resource as not-found.
     */
    public static boolean outOfBranchScope(Long branchId) {
        Optional<Set<Long>> scope = branchScope();
        return scope.isPresent() && branchId != null && !scope.get().contains(branchId);
    }
}
