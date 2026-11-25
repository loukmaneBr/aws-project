package com.aulara.session.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.session.domain.enums.ChangeRequestStatus;
import com.aulara.session.dto.request.CreateChangeRequestRequest;
import com.aulara.session.dto.response.ChangeRequestResponse;
import com.aulara.session.service.ChangeRequestService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class ChangeRequestController {

    private final ChangeRequestService service;
    private final CapabilityGuard capabilityGuard;

    public ChangeRequestController(ChangeRequestService service, CapabilityGuard capabilityGuard) {
        this.service = service;
        this.capabilityGuard = capabilityGuard;
    }

    /** Teacher files a cancel/reschedule request against their own session. */
    @PostMapping("/sessions/{sessionId}/change-requests")
    public ResponseEntity<ChangeRequestResponse> create(@PathVariable Long sessionId,
                                                        @Valid @RequestBody CreateChangeRequestRequest request) {
        CurrentUser me = CurrentUserContext.require();
        CurrentUserContext.requireRole(Role.TEACHER);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(sessionId, request, me));
    }

    /** Admin review queue. */
    @GetMapping("/change-requests")
    public List<ChangeRequestResponse> list(@RequestParam(required = false) ChangeRequestStatus status) {
        capabilityGuard.require(Capability.DECIDE_CHANGE_REQUESTS);
        return service.list(status);
    }

    @PostMapping("/change-requests/{id}/approve")
    public ChangeRequestResponse approve(@PathVariable Long id) {
        CurrentUser me = CurrentUserContext.require();
        capabilityGuard.require(Capability.DECIDE_CHANGE_REQUESTS);
        return service.approve(id, me.userId());
    }

    @PostMapping("/change-requests/{id}/reject")
    public ChangeRequestResponse reject(@PathVariable Long id) {
        CurrentUser me = CurrentUserContext.require();
        capabilityGuard.require(Capability.DECIDE_CHANGE_REQUESTS);
        return service.reject(id, me.userId());
    }
}
