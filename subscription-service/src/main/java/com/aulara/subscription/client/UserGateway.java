package com.aulara.subscription.client;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.exception.ServiceUnavailableException;
import com.aulara.common.security.Role;
import com.aulara.common.security.TenantContext;
import com.aulara.subscription.client.dto.UserDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.util.List;
import java.util.function.Supplier;

/** Circuit-broken facade over {@link UserClient} (same pattern as course-service, Step 7). */
@Component
public class UserGateway {

    private static final Logger log = LoggerFactory.getLogger(UserGateway.class);

    private final UserClient client;
    private final CircuitBreaker circuitBreaker;

    public UserGateway(UserClient client, CircuitBreakerFactory<?, ?> circuitBreakerFactory) {
        this.client = client;
        this.circuitBreaker = circuitBreakerFactory.create("user-service");
    }

    public UserDto requireStudent(Long studentId) {
        UserDto user = call(() -> client.getUser(studentId), "Student", studentId);
        if (!Role.STUDENT.name().equalsIgnoreCase(user.role())) {
            throw new BadRequestException("User " + studentId + " is not a STUDENT (role: " + user.role() + ")");
        }
        return user;
    }

    /** Notification recipients: guardians for a minor, the student themselves for an adult. */
    public List<Long> recipientsOf(Long studentId) {
        return call(() -> client.getRecipients(studentId), "Student", studentId).recipientIds();
    }

    private <T> T call(Supplier<T> supplier, String resource, Long id) {
        // The breaker runs the call on a worker thread: carry the caller's tenant across, or user-service reads org #1.
        return circuitBreaker.run(TenantContext.propagating(supplier), throwable -> {
            throw translate(resource, id, throwable);
        });
    }

    private RuntimeException translate(String resource, Long id, Throwable throwable) {
        if (throwable instanceof HttpClientErrorException.NotFound) {
            return new ResourceNotFoundException(resource, id);
        }
        log.warn("user-service call failed for {} {}: {}", resource, id, throwable.toString());
        return new ServiceUnavailableException("user-service is unavailable; cannot resolve " + resource + " " + id);
    }
}
