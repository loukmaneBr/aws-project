package com.aulara.user.controller;

import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.user.dto.request.AdminCreateUserRequest;
import com.aulara.user.dto.request.UpdateCapabilitiesRequest;
import com.aulara.user.dto.request.UpdateGuardiansRequest;
import com.aulara.user.dto.request.UpdateUserRequest;
import com.aulara.user.domain.enums.UserStatus;

import java.util.List;
import com.aulara.user.dto.response.CapabilityCatalogResponse;
import com.aulara.user.dto.response.GuardianResponse;
import com.aulara.user.dto.response.PageResponse;
import com.aulara.user.dto.response.UserDetailResponse;
import com.aulara.user.dto.response.UserResponse;
import com.aulara.user.dto.response.UserStatsResponse;
import com.aulara.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin user management (prototype §3.2): create, edit, deactivate, search, stats. */
@RestController
@RequestMapping("/api/users")
public class UserAdminController {

    private final UserService service;
    private final CapabilityGuard capabilityGuard;

    /** OWNER/ORG_ADMIN plus the branch desk roles; the service confines desk roles to STUDENT/PARENT targets. */
    private static final Role[] STAFF_PLUS = {Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF};

    public UserAdminController(UserService service, CapabilityGuard capabilityGuard) {
        this.service = service;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping
    public ResponseEntity<UserDetailResponse> create(@Valid @RequestBody AdminCreateUserRequest request) {
        // Who may create whom:
        //  - admin-level accounts (OWNER / ORG_ADMIN): OWNER only.
        //  - families (STUDENT / PARENT): front-desk onboarding, so OWNER, ORG_ADMIN, BRANCH_MANAGER and
        //    STAFF may all do it by role.
        //  - STAFF / TEACHER: OWNER/ORG_ADMIN anywhere; a BRANCH_MANAGER may add them to their own branch(es)
        //    (the service enforces branch scope and forbids capability granting).
        //  - BRANCH_MANAGER accounts: OWNER / ORG_ADMIN only — a manager cannot appoint other managers.
        Role target = request.role();
        if (target == Role.OWNER || target == Role.ORG_ADMIN) {
            CurrentUserContext.requireOwner();
        } else if (target == Role.STUDENT || target == Role.PARENT) {
            CurrentUserContext.requireRole(Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF);
        } else if (target == Role.STAFF || target == Role.TEACHER) {
            CurrentUserContext.requireRole(Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER);
        } else {
            CurrentUserContext.requireAdmin();
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createUser(request));
    }

    @PatchMapping("/{id}")
    public UserDetailResponse update(@PathVariable Long id, @Valid @RequestBody UpdateUserRequest request) {
        // Caller gate; the service confines a desk role (BRANCH_MANAGER/STAFF) to STUDENT/PARENT targets.
        CurrentUserContext.requireRole(STAFF_PLUS);
        return service.updateUser(id, request);
    }

    /** Replace a staff/teacher user's delegable capabilities (Phase K). Admin-only, like all user management. */
    @PatchMapping("/{id}/capabilities")
    public List<Capability> updateCapabilities(@PathVariable Long id,
                                               @Valid @RequestBody UpdateCapabilitiesRequest request) {
        CurrentUserContext.requireAdmin();
        return service.updateCapabilities(id, request.capabilities());
    }

    /** Soft delete: the user becomes INACTIVE (cannot log in), the row is preserved. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deactivate(@PathVariable Long id) {
        CurrentUserContext.requireRole(STAFF_PLUS);
        service.deactivateUser(id);
        return ResponseEntity.noContent().build();
    }

    /** Re-enables a deactivated account and clears its immediate-lockout key. */
    @PostMapping("/{id}/reactivate")
    public ResponseEntity<Void> reactivate(@PathVariable Long id) {
        CurrentUserContext.requireRole(STAFF_PLUS);
        service.reactivateUser(id);
        return ResponseEntity.noContent().build();
    }

    /** People list: role, text, status, campus (people explicitly assigned to it) and sort; one school only. */
    @GetMapping
    public PageResponse<UserResponse> search(@RequestParam(required = false) Role role,
                                             @RequestParam(required = false) String q,
                                             @RequestParam(required = false) UserStatus status,
                                             @RequestParam(required = false) Long branchId,
                                             @RequestParam(required = false) String sort,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        CurrentUser me = CurrentUserContext.require();
        if (!me.role().isAdminLevel()) {
            // Delegated family browsing: BRANCH_MANAGER / STAFF may list only students or parents.
            boolean deskRole = me.role() == Role.BRANCH_MANAGER || me.role() == Role.STAFF;
            if (!deskRole || (role != Role.STUDENT && role != Role.PARENT)) {
                throw new ForbiddenException("Staff may list only students or parents (role=STUDENT or role=PARENT)");
            }
        }
        return service.search(role, q, status, branchId, sort, page, size);
    }

    /** The capabilities an admin can delegate and the house presets (RECEPTION, FINANCE, BRANCH_LEAD) with their contents. */
    @GetMapping("/capabilities/catalog")
    public CapabilityCatalogResponse capabilityCatalog() {
        CurrentUserContext.requireAdmin();
        return CapabilityCatalogResponse.current();
    }

    /** One person with everything the admin edits: guardians / children, campuses, delegated capabilities. */
    @GetMapping("/{id}/detail")
    public UserDetailResponse detail(@PathVariable Long id) {
        CurrentUserContext.requireRole(STAFF_PLUS);
        return service.getDetail(id);
    }

    /** Replace a minor student's guardians with exactly this set (at least one; each an active parent). */
    @PutMapping("/students/{studentId}/guardians")
    public List<GuardianResponse> replaceGuardians(@PathVariable Long studentId,
                                                   @Valid @RequestBody UpdateGuardiansRequest request) {
        CurrentUserContext.requireAdmin();
        return service.replaceGuardians(studentId, request.guardianUserIds());
    }

    @GetMapping("/stats")
    public UserStatsResponse stats() {
        capabilityGuard.require(Capability.RUN_REPORTS);
        return service.stats();
    }
}
