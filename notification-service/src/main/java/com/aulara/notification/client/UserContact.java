package com.aulara.notification.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** The subset of user-service's user view this service needs to address an email. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserContact(Long id, String name, String email) {
}
