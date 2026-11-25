package com.aulara.session.client;

import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.exception.ServiceUnavailableException;
import com.aulara.common.security.TenantContext;
import com.aulara.session.client.dto.ChildDto;
import com.aulara.session.client.dto.CourseDto;
import com.aulara.session.client.dto.GroupDto;
import com.aulara.session.client.dto.SubscriptionDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Circuit-broken facade over the course-service and user-service clients (the Step-7 pattern).
 * A downstream outage fails the request (503); validation is never silently skipped.
 */
@Component
public class DomainGateway {

    private static final Logger log = LoggerFactory.getLogger(DomainGateway.class);

    private final CourseClient courses;
    private final UserClient users;
    private final SubscriptionClient subscriptions;
    private final CircuitBreaker courseBreaker;
    private final CircuitBreaker userBreaker;
    private final CircuitBreaker subscriptionBreaker;

    public DomainGateway(CourseClient courses, UserClient users, SubscriptionClient subscriptions,
                         CircuitBreakerFactory<?, ?> factory) {
        this.courses = courses;
        this.users = users;
        this.subscriptions = subscriptions;
        this.courseBreaker = factory.create("course-service");
        this.userBreaker = factory.create("user-service");
        this.subscriptionBreaker = factory.create("subscription-service");
    }

    /**
     * The student's current plan, or {@code null} if they have none. A 404 from subscription-service
     * means "no plan" (not an error) — attendance decides what to do about it.
     */
    public SubscriptionDto currentSubscription(Long studentId) {
        // L4: the breaker's fallback already maps a 404 to null (below), so an outer catch for
        // HttpClientErrorException.NotFound was dead code — the exception never escapes the fallback.
        return subscriptionBreaker.run(TenantContext.propagating(() -> subscriptions.getCurrent(studentId)), throwable -> {
            if (throwable instanceof HttpClientErrorException.NotFound) {
                return null;
            }
            throw translate("Subscription for student", studentId, "subscription-service", throwable);
        });
    }

    /** Resolves a course for its display name (sessions/templates are keyed on a group now). */
    public CourseDto requireCourse(Long courseId) {
        return call(courseBreaker, () -> courses.getCourse(courseId), "Course", courseId, "course-service");
    }

    /** Resolves a group — the teacher/branch/course a session or template is scheduled against. */
    public GroupDto requireGroup(Long groupId) {
        return call(courseBreaker, () -> courses.getGroup(groupId), "Group", groupId, "course-service");
    }

    /** ACTIVE student ids enrolled in a group — the roster a session is marked and announced against. */
    public List<Long> rosterIds(Long groupId) {
        return call(courseBreaker, () -> courses.getGroupRosterIds(groupId), "Group", groupId, "course-service");
    }

    /** The groups a student is enrolled in — the scope of sessions they may see. */
    public List<Long> groupIdsOfStudent(Long studentId) {
        return call(courseBreaker, () -> courses.getGroupIdsOfStudent(studentId), "Student", studentId,
                "course-service");
    }

    /** Notification recipients of one student (guardians for a minor, self for an adult). */
    public List<Long> recipientsOf(Long studentId) {
        return call(userBreaker, () -> users.getRecipients(studentId), "Student", studentId, "user-service")
                .recipientIds();
    }

    /** Display name for a user id (roster rendering); tolerates lookup failure with a placeholder. */
    public String nameOf(Long userId) {
        try {
            return call(userBreaker, () -> users.getUser(userId), "User", userId, "user-service").name();
        } catch (RuntimeException ex) {
            log.warn("could not resolve name for user {}: {}", userId, ex.toString());
            return "Student #" + userId;
        }
    }

    /**
     * H2: display names for a set of user ids in one call (id -> name), replacing the per-id attendance N+1.
     * Tolerates a lookup failure with an empty map — callers fall back to a per-id placeholder.
     */
    public java.util.Map<Long, String> namesOf(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return java.util.Map.of();
        }
        try {
            return call(userBreaker, () -> users.namesOf(userIds), "Users", null, "user-service");
        } catch (RuntimeException ex) {
            log.warn("could not resolve names for {} users: {}", userIds.size(), ex.toString());
            return java.util.Map.of();
        }
    }

    /** Student ids of a parent's children. */
    public List<Long> childIdsOf(Long parentUserId) {
        return call(userBreaker, () -> users.getChildren(parentUserId), "Parent", parentUserId, "user-service")
                .stream().map(ChildDto::studentId).toList();
    }

    /**
     * De-duplicated recipients for a whole roster + the teacher — the fan-out list embedded in
     * cancel/reschedule events. Individual student resolution failures are tolerated (the student
     * id itself is used as the fallback recipient) so one bad record cannot block an announcement.
     */
    public List<Long> rosterRecipients(Long groupId, Long teacherId) {
        List<Long> studentIds = rosterIds(groupId);
        Set<Long> recipients = new LinkedHashSet<>();
        if (!studentIds.isEmpty()) {
            // H2: one batch recipient resolution for the whole roster instead of one call per student. If the
            // batch fails, fall back to each student id as its own recipient (the documented per-student fallback).
            try {
                call(userBreaker, () -> users.getRecipientsBatch(studentIds), "Students", null, "user-service")
                        .forEach(r -> recipients.addAll(r.recipientIds()));
            } catch (RuntimeException ex) {
                log.warn("could not resolve roster recipients for group {}: {}", groupId, ex.toString());
                recipients.addAll(studentIds);
            }
        }
        if (teacherId != null) {
            recipients.add(teacherId);
        }
        return List.copyOf(recipients);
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
