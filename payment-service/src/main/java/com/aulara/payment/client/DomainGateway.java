package com.aulara.payment.client;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.exception.ServiceUnavailableException;
import com.aulara.common.security.Role;
import com.aulara.common.security.TenantContext;
import com.aulara.payment.client.dto.SubscriptionDto;
import com.aulara.payment.client.dto.UserDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.util.List;
import java.util.function.Supplier;

/**
 * Circuit-broken facade over the user- and subscription-service clients (the Step-7 pattern).
 * Both validation calls guard every write (blueprint §10): a downstream outage fails the request.
 */
@Component
public class DomainGateway {

    private static final Logger log = LoggerFactory.getLogger(DomainGateway.class);

    private final UserClient users;
    private final SubscriptionClient subscriptions;
    private final CircuitBreaker userBreaker;
    private final CircuitBreaker subscriptionBreaker;

    public DomainGateway(UserClient users, SubscriptionClient subscriptions, CircuitBreakerFactory<?, ?> factory) {
        this.users = users;
        this.subscriptions = subscriptions;
        this.userBreaker = factory.create("user-service");
        this.subscriptionBreaker = factory.create("subscription-service");
    }

    public SubscriptionDto requireSubscription(Long subscriptionId) {
        return call(subscriptionBreaker, () -> subscriptions.getSubscription(subscriptionId),
                "Subscription", subscriptionId, "subscription-service");
    }

    public UserDto requireStudent(Long studentId) {
        UserDto user = call(userBreaker, () -> users.getUser(studentId), "Student", studentId, "user-service");
        if (!Role.STUDENT.name().equalsIgnoreCase(user.role())) {
            throw new BadRequestException("User " + studentId + " is not a STUDENT (role: " + user.role() + ")");
        }
        return user;
    }

    /** Recipients for the payment notification; falls back to the student id on resolution failure. */
    public List<Long> recipientsOf(Long studentId) {
        try {
            return call(userBreaker, () -> users.getRecipients(studentId), "Student", studentId, "user-service")
                    .recipientIds();
        } catch (RuntimeException ex) {
            log.warn("could not resolve recipients for student {}: {}", studentId, ex.toString());
            return List.of(studentId);
        }
    }

    private <T> T call(CircuitBreaker breaker, Supplier<T> supplier, String resource, Long id, String service) {
        // The breaker runs the call on a worker thread: carry the caller's tenant across, or the callee reads org #1.
        return breaker.run(TenantContext.propagating(supplier), throwable -> {
            throw translate(resource, id, service, throwable);
        });
    }

    private RuntimeException translate(String resource, Long id, String service, Throwable throwable) {
        if (throwable instanceof HttpClientErrorException.NotFound) {
            return new ResourceNotFoundException(resource, id);
        }
        log.warn("{} call failed for {} {}: {}", service, resource, id, throwable.toString());
        return new ServiceUnavailableException(service + " is unavailable; cannot resolve " + resource + " " + id);
    }
}
