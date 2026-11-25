package com.aulara.notification.dispatch;

/**
 * The unit of work on the internal {@code notification.dispatch.email} queue: which notification row
 * to deliver by email. Only the id travels — the listener reloads the row (source of truth) and
 * resolves the recipient/org fresh, so a task can never carry stale content.
 */
public record EmailDispatchTask(String notificationId) {
}
