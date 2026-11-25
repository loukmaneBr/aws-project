package com.aulara.course.client;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.exception.ServiceUnavailableException;
import com.aulara.common.security.Role;
import com.aulara.common.security.TenantContext;
import com.aulara.course.client.dto.GuardianDto;
import com.aulara.course.client.dto.UserDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.util.List;

/**
 * The resilient facade over {@link UserClient}: every call runs inside a circuit breaker, and
 * failures are translated into domain exceptions. A downstream outage fails the request (503) —
 * validation is never silently skipped (blueprint §4 design note).
 */
@Component
public class UserGateway {

    private static final Logger log = LoggerFactory.getLogger(UserGateway.class);

    private final UserClient client;
    private final CircuitBreaker circuitBreaker;

    public UserGateway(UserClient client, CircuitBreakerFactory<?, ?> circuitBreakerFactory) {
        this.client = client;
        this.circuitBreaker = circuitBreakerFactory.create("user-service");
    }

    /** Resolves {@code teacherId} and asserts the user is a TEACHER. */
    public UserDto requireTeacher(Long teacherId) {
        UserDto user = call(() -> client.getUser(teacherId), "Teacher", teacherId);
        if (!Role.TEACHER.name().equalsIgnoreCase(user.role())) {
            throw new BadRequestException("User " + teacherId + " is not a TEACHER (role: " + user.role() + ")");
        }
        return user;
    }

    /** Resolves {@code studentId} and asserts the user is a STUDENT. */
    public UserDto requireStudent(Long studentId) {
        UserDto user = call(() -> client.getUser(studentId), "Student", studentId);
        if (!Role.STUDENT.name().equalsIgnoreCase(user.role())) {
            throw new BadRequestException("User " + studentId + " is not a STUDENT (role: " + user.role() + ")");
        }
        return user;
    }

    /** Best-effort display name for a user id (roster rendering). */
    public String nameOf(Long userId) {
        return call(() -> client.getUser(userId), "User", userId).name();
    }

    /** H2: display names for a set of user ids in one call (id -> name), replacing the per-id roster N+1. */
    public java.util.Map<Long, String> namesOf(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return java.util.Map.of();
        }
        return call(() -> client.namesOf(userIds), "Users", null);
    }

    /** Guardian user ids of a student (empty for adults, who are their own recipients). */
    public List<Long> guardianIdsOf(Long studentId) {
        return call(() -> client.getGuardians(studentId), "Student", studentId).stream()
                .map(GuardianDto::userId)
                .toList();
    }

    private <T> T call(java.util.function.Supplier<T> supplier, String resource, Long id) {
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
