package com.aulara.course.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.course.dto.request.CourseRequest;
import com.aulara.course.dto.request.UpdateCourseRequest;
import com.aulara.course.dto.response.CourseResponse;
import com.aulara.course.service.CourseService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private final CourseService service;
    private final CapabilityGuard capabilityGuard;

    public CourseController(CourseService service, CapabilityGuard capabilityGuard) {
        this.service = service;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping
    public ResponseEntity<CourseResponse> create(@Valid @RequestBody CourseRequest request) {
        capabilityGuard.require(Capability.MANAGE_COURSES);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PatchMapping("/{id}")
    public CourseResponse patch(@PathVariable Long id, @Valid @RequestBody UpdateCourseRequest request) {
        capabilityGuard.require(Capability.MANAGE_COURSES);
        return service.patch(id, request);
    }

    /** Archive a course (MANAGE_COURSES). Hides it from listings and blocks new enrollment; never deletes. */
    @PostMapping("/{id}/archive")
    public CourseResponse archive(@PathVariable Long id) {
        capabilityGuard.require(Capability.MANAGE_COURSES);
        return service.archive(id);
    }

    /**
     * Identity-optional: called service-to-service (session-service validates courseId) without
     * gateway headers — same trusted-network model as the user-service lookups. External callers
     * always arrive through the gateway, which enforces the JWT.
     */
    @GetMapping("/{id}")
    public CourseResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    /** {@code mine=true}: a teacher's own courses (prototype "My courses" / profile stats). */
    @GetMapping
    public List<CourseResponse> list(@RequestParam(defaultValue = "false") boolean mine) {
        CurrentUser me = CurrentUserContext.require();
        if (mine) {
            CurrentUserContext.requireRole(Role.TEACHER);
            return service.listByTeacher(me.userId());
        }
        return service.list();
    }
}
