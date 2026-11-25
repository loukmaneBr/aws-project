package com.aulara.session.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.session.dto.request.CreateRoomRequest;
import com.aulara.session.dto.request.UpdateRoomRequest;
import com.aulara.session.dto.response.RoomResponse;
import com.aulara.session.service.RoomService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Rooms (Phase 21). Mutation is BRANCH_MANAGER and above; reads are STAFF and above. Branch-scoped roles
 * (BRANCH_MANAGER/STAFF/TEACHER) are confined to their own branch(es) in {@link RoomService} via
 * {@code CurrentUserContext.branchScope()} (Phase E); OWNER/ORG_ADMIN are unrestricted.
 */
@RestController
@RequestMapping("/api/rooms")
public class RoomController {

    private static final Role[] STAFF_PLUS = {Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF};

    private final RoomService rooms;
    private final CapabilityGuard capabilityGuard;

    public RoomController(RoomService rooms, CapabilityGuard capabilityGuard) {
        this.rooms = rooms;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping
    public ResponseEntity<RoomResponse> create(@Valid @RequestBody CreateRoomRequest request) {
        capabilityGuard.require(Capability.MANAGE_ROOMS);
        return ResponseEntity.status(HttpStatus.CREATED).body(rooms.create(request));
    }

    @GetMapping
    public List<RoomResponse> list(@RequestParam(required = false) Long branchId) {
        CurrentUserContext.requireRole(STAFF_PLUS);
        return rooms.list(branchId);
    }

    @GetMapping("/{id}")
    public RoomResponse get(@PathVariable Long id) {
        CurrentUserContext.requireRole(STAFF_PLUS);
        return rooms.get(id);
    }

    @PutMapping("/{id}")
    public RoomResponse update(@PathVariable Long id, @Valid @RequestBody UpdateRoomRequest request) {
        capabilityGuard.require(Capability.MANAGE_ROOMS);
        return rooms.update(id, request);
    }
}
