package com.aulara.session.client;

import com.aulara.session.client.dto.SubscriptionDto;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;

/** Declarative HTTP interface to subscription-service. Business code goes through {@link DomainGateway}. */
public interface SubscriptionClient {

    @GetExchange("/api/subscriptions/student/{studentId}")
    SubscriptionDto getCurrent(@PathVariable("studentId") Long studentId);
}
