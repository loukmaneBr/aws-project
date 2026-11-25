package com.aulara.notification.client;

import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.util.Optional;

/**
 * Resolves a recipient's email from user-service (this service's one deliberate outbound dependency).
 * A distinction the dispatch pipeline depends on: an <em>unknown</em> recipient (404) or one with no
 * address is a definite {@link Optional#empty()} → a SKIPPED send; any other failure (user-service
 * down) propagates so the caller retries rather than silently skipping.
 */
@Component
public class UserDirectory {

    private final UserClient users;

    public UserDirectory(UserClient users) {
        this.users = users;
    }

    public Optional<String> emailOf(Long userId) {
        try {
            UserContact contact = users.getUser(userId);
            return Optional.ofNullable(contact)
                    .map(UserContact::email)
                    .filter(email -> email != null && !email.isBlank());
        } catch (HttpClientErrorException.NotFound unknownUser) {
            return Optional.empty();
        }
    }
}
