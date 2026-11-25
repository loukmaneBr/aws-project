package com.aulara.notification.domain.enums;

/**
 * The lifecycle of one channel's delivery attempt for a notification (Phase 24 §919).
 * {@code SKIPPED} is a visible, deliberate non-send (e.g. the recipient has no email) — never silent.
 */
public enum SendState {
    PENDING,
    SENT,
    FAILED,
    SKIPPED
}
