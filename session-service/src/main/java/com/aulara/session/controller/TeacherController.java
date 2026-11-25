package com.aulara.session.controller;

import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.session.dto.request.SetAvailabilityRequest;
import com.aulara.session.dto.response.AvailabilityResponse;
import com.aulara.session.dto.response.TeacherLoadResponse;
import com.aulara.session.service.SessionService;
import com.aulara.session.service.TeacherAvailabilityService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Instructor management (Phase L): a teacher's weekly working hours and a per-teacher load view.
 * Availability is managed by an admin or the teacher themselves; the load view is admin-only.
 */
@RestController
@RequestMapping("/api/sessions/teachers")
public class TeacherController {

    private final TeacherAvailabilityService availability;
    private final SessionService sessions;
    private final CapabilityGuard capabilityGuard;

    public TeacherController(TeacherAvailabilityService availability, SessionService sessions,
                            CapabilityGuard capabilityGuard) {
        this.availability = availability;
        this.sessions = sessions;
        this.capabilityGuard = capabilityGuard;
    }

    @PutMapping("/{id}/availability")
    public List<AvailabilityResponse> setAvailability(@PathVariable Long id,
                                                      @Valid @RequestBody SetAvailabilityRequest request) {
        requireAdminOrSelf(id);
        return availability.setAvailability(id, request.slots());
    }

    @GetMapping("/{id}/availability")
    public List<AvailabilityResponse> getAvailability(@PathVariable Long id) {
        requireAdminOrSelf(id);
        return availability.listAvailability(id);
    }

    /** Per-teacher scheduled load over a window — a management report (RUN_REPORTS). */
    @GetMapping("/load")
    public List<TeacherLoadResponse> load(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        capabilityGuard.require(Capability.RUN_REPORTS);
        return sessions.teacherLoad(from, to);
    }

    private static void requireAdminOrSelf(Long teacherId) {
        CurrentUser me = CurrentUserContext.require();
        if (me.role() != null && me.role().isAdminLevel()) {
            return;
        }
        if (me.role() == Role.TEACHER && teacherId.equals(me.userId())) {
            return;
        }
        throw new ForbiddenException("Only an admin or the teacher themselves may manage this availability");
    }
}
