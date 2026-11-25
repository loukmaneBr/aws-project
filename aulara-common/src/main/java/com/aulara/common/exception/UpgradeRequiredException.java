package com.aulara.common.exception;

/**
 * The single approved growth gate (Phase 18): a write refused because it would exceed the plan's
 * active-student allowance. Maps to HTTP <b>422</b> with the machine-readable code {@code
 * upgrade_required}, carrying the current and allowed counts so the client can show "you're at 120 of
 * 120 — upgrade to add more" and route the owner to sales rather than to an error.
 *
 * <p>Deliberately not a 402 (which implies "pay to unblock this exact request") and not a 409 (which is
 * a state conflict the client can resolve). 422 says the request is well-formed but the plan does not
 * permit it — the resolution is a commercial one.
 */
public class UpgradeRequiredException extends RuntimeException {

    private final long current;
    private final long allowed;

    public UpgradeRequiredException(long current, long allowed) {
        this(current, allowed, "students");
    }

    /** The same gate for another plan limit ("teachers"): the code and status are identical, the message names it. */
    public UpgradeRequiredException(long current, long allowed, String resource) {
        super("upgrade_required: " + current + " of " + allowed
                + " active " + resource + " used; upgrade the plan to add more");
        this.current = current;
        this.allowed = allowed;
    }

    public long current() {
        return current;
    }

    public long allowed() {
        return allowed;
    }
}
