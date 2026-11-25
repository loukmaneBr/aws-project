package com.aulara.course.client;

import com.aulara.course.client.dto.EntitlementDto;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;

import java.util.List;

/**
 * Declarative HTTP interface to subscription-service (base URL {@code http://subscription-service}).
 * Never call directly from business code — go through {@link SubscriptionGateway}, which adds the
 * circuit breaker and the fail-open contract for the roster's entitlement badges.
 */
public interface SubscriptionClient {

    @GetExchange("/api/subscriptions/entitlements")
    List<EntitlementDto> entitlements(@RequestParam("courseId") Long courseId,
                                      @RequestParam("studentIds") List<Long> studentIds);
}
