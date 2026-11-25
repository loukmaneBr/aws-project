package com.aulara.subscription.client;

import com.aulara.subscription.client.dto.RecipientsDto;
import com.aulara.subscription.client.dto.UserDto;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;

/** Declarative HTTP interface to user-service. Business code goes through {@link UserGateway}. */
public interface UserClient {

    @GetExchange("/api/users/{id}")
    UserDto getUser(@PathVariable("id") Long id);

    @GetExchange("/api/users/students/{studentId}/parent")
    RecipientsDto getRecipients(@PathVariable("studentId") Long studentId);
}
