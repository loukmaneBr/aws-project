package com.aulara.session.client.dto;

import java.util.List;

/** Slice of user-service's StudentRecipientsResponse. */
public record RecipientsDto(Long studentId, List<Long> recipientIds) {
}
