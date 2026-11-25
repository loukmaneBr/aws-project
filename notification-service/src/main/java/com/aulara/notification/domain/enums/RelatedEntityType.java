package com.aulara.notification.domain.enums;

/** What a notification points at, so a client can deep-link (spec §1.5). */
public enum RelatedEntityType {
    SESSION,
    SUBSCRIPTION,
    PAYMENT,
    CHARGE,
    CHANGE_REQUEST,
    ORGANIZATION,
    BROADCAST
}
