package com.aulara.course.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.course.dto.request.GroupRequest;
import com.aulara.course.dto.request.UpdateGroupRequest;
import com.aulara.course.dto.response.GroupResponse;
import com.aulara.course.service.GroupService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Groups of a course — scheduled cohorts (teacher + capacity; schedule via session-service templates).
 * Creating/editing a group needs MANAGE_COURSES, the same gate as its course.
 */
@RestController
@RequestMapping("/api")
public class GroupController {

    private final GroupService service;
    private final CapabilityGuard capabilityGuard;

    public GroupController(GroupService service, CapabilityGuard capabilityGuard) {
        this.service = service;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping("/courses/{courseId}/groups")
    public ResponseEntity<GroupResponse> create(@PathVariable Long courseId, @Valid @RequestBody GroupRequest request) {
        capabilityGuard.require(Capability.MANAGE_COURSES);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(courseId, request));
    }

    @GetMapping("/courses/{courseId}/groups")
    public List<GroupResponse> listByCourse(@PathVariable Long courseId) {
        return service.listByCourse(courseId);
    }

    @PatchMapping("/groups/{id}")
    public GroupResponse patch(@PathVariable Long id, @Valid @RequestBody UpdateGroupRequest request) {
        capabilityGuard.require(Capability.MANAGE_COURSES);
        return service.patch(id, request);
    }

    /** Archive a group (MANAGE_COURSES). Hides it and blocks new enrollment; never deletes. */
    @PostMapping("/groups/{id}/archive")
    public GroupResponse archive(@PathVariable Long id) {
        capabilityGuard.require(Capability.MANAGE_COURSES);
        return service.archive(id);
    }

    /**
     * Identity-optional: called service-to-service (session-service validates a groupId and reads its
     * teacher/branch) without gateway headers — same trusted-network model as the course lookup. External
     * callers always arrive through the gateway, which enforces the JWT.
     */
    @GetMapping("/groups/{id}")
    public GroupResponse get(@PathVariable Long id) {
        return service.get(id);
    }
}
