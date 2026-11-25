package com.aulara.user.dto.response;

import java.util.List;

/**
 * Notification recipients for a student: all guardian user ids for a minor, or the student's own
 * user id for an adult. Embedded by producer services into events so notification-service never
 * calls back.
 */
public record StudentRecipientsResponse(Long studentId, List<Long> recipientIds) {
}
