package com.aulara.notification.domain.enums;

/**
 * A delivery channel for a notification. IN_APP is the always-on bell (the source of truth and the
 * mandatory floor); EMAIL is the Phase 24 outbound channel; PUSH is reserved (P2 — the port is ready).
 */
public enum Channel {
    IN_APP,
    EMAIL,
    PUSH
}
