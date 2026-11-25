package com.aulara.subscription.client.dto;

import java.util.List;

/** Slice of user-service's StudentRecipientsResponse: guardians for a minor, self for an adult. */
public record RecipientsDto(Long studentId, List<Long> recipientIds) {
}
