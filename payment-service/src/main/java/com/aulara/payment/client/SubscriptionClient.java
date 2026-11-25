package com.aulara.payment.client;

import com.aulara.payment.client.dto.SubscriptionDto;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;

/** Declarative HTTP interface to subscription-service. Business code goes through {@link DomainGateway}. */
public interface SubscriptionClient {

    @GetExchange("/api/subscriptions/{id}")
    SubscriptionDto getSubscription(@PathVariable("id") Long id);
}
