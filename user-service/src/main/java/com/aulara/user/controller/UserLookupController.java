package com.aulara.user.controller;

import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.user.dto.response.ChildResponse;
import com.aulara.user.dto.response.GuardianResponse;
import com.aulara.user.dto.response.StudentRecipientsResponse;
import com.aulara.user.dto.response.UserResponse;
import com.aulara.user.service.UserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Lookup endpoints with a dual audience: trusted service-to-service callers inside the network (which do
 * NOT hop through the gateway and carry no {@code X-User-*} identity headers), and end-users reaching the
 * same paths through the gateway (which always injects identity headers for an authenticated request).
 *
 * <p>SEC-002 fix: these resolvers must not become an intra-tenant PII/enumeration primitive for any
 * authenticated role. When a <b>gateway</b> identity is present ({@link CurrentUserContext#get()} is
 * non-null), an explicit role/ownership guard applies — directory/id resolution is admin-only, a specific
 * user is admin-or-self. When no identity is present the call is a trusted internal resolution and passes
 * through unchanged (the internal-trust posture — SEC-005 — is unchanged by this fix).
 */
@RestController
@RequestMapping("/api/users")
public class UserLookupController {

    private final UserService service;

    public UserLookupController(UserService service) {
        this.service = service;
    }

    /**
     * Applies {@code allowed} only to gateway-originated calls (an end-user identity is present). A
     * headerless internal service-to-service call carries no identity and is trusted as before.
     */
    private static void guardGatewayCaller(Predicate<CurrentUser> allowed) {
        CurrentUser me = CurrentUserContext.get();
        if (me != null && !allowed.test(me)) {
            throw new ForbiddenException("You are not authorized to access this resource");
        }
    }

    @GetMapping("/{id}")
    public UserResponse getUser(@PathVariable Long id) {
        guardGatewayCaller(me -> me.role().isAdminLevel() || me.userId().equals(id));
        return service.getUser(id);
    }

    /**
     * H2: names for a set of user ids in one call (id -> name). Internal batch resolution for roster /
     * attendance name display, replacing the per-id {@code GET /{id}} N+1. Through the gateway it is an
     * admin-only enumeration, like the other directory resolvers (SEC-002). The literal segment beats {id}.
     */
    @GetMapping("/names")
    public Map<Long, String> namesOf(@RequestParam List<Long> ids) {
        guardGatewayCaller(me -> me.role().isAdminLevel());
        return service.namesOf(ids);
    }

    /**
     * H2: notification recipients for a set of students in one call — batched fan-out resolution for session
     * announcements, replacing the per-student {@code /students/{id}/parent} N+1. Internal audience; admin-only
     * through the gateway.
     */
    @GetMapping("/students/recipients")
    public List<StudentRecipientsResponse> studentRecipients(@RequestParam List<Long> ids) {
        guardGatewayCaller(me -> me.role().isAdminLevel());
        return service.getStudentRecipients(ids);
    }

    /**
     * Active user ids of a role — internal audience resolution for notification fan-out
     * (headerless service-to-service; the literal path segment beats the {id} mapping). Through the
     * gateway this is an admin-only enumeration (SEC-002).
     */
    @GetMapping("/ids")
    public List<Long> idsByRole(@org.springframework.web.bind.annotation.RequestParam Role role) {
        guardGatewayCaller(me -> me.role().isAdminLevel());
        return service.idsByRole(role);
    }

    /**
     * A parent's children. Through the gateway only an admin or the parent themselves; a headerless internal call is
     * trusted like every other lookup here — session-service resolves a parent's children this way (it forwards the
     * tenant, not the end user) for the parent's own sessions/attendance reads. Demanding an identity answered 403,
     * which the circuit breaker surfaced to every parent as a 503.
     */
    @GetMapping("/parents/{parentId}/children")
    public List<ChildResponse> listChildren(@PathVariable Long parentId) {
        guardGatewayCaller(me -> me.role().isAdminLevel() || me.userId().equals(parentId));
        return service.listChildren(parentId);
    }

    @GetMapping("/students/{studentId}/guardians")
    public List<GuardianResponse> listGuardians(@PathVariable Long studentId) {
        guardGatewayCaller(me -> me.role().isAdminLevel());
        return service.listGuardians(studentId);
    }

    /** Notification recipients for a student: guardians for a minor, self for an adult. */
    @GetMapping("/students/{studentId}/parent")
    public StudentRecipientsResponse getStudentRecipients(@PathVariable Long studentId) {
        guardGatewayCaller(me -> me.role().isAdminLevel());
        return service.getStudentRecipients(studentId);
    }
}
