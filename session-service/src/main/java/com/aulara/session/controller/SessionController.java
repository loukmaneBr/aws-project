package com.aulara.session.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.session.domain.enums.SessionStatus;
import com.aulara.session.dto.request.CreateSessionRequest;
import com.aulara.session.dto.request.RescheduleRequest;
import com.aulara.session.dto.request.SubstituteRequest;
import com.aulara.session.dto.response.SessionResponse;
import com.aulara.session.service.SessionService;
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
@RequestMapping("/api/sessions")
public class SessionController {

    private final SessionService service;
    private final CapabilityGuard capabilityGuard;

    public SessionController(SessionService service, CapabilityGuard capabilityGuard) {
        this.service = service;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping
    public ResponseEntity<SessionResponse> create(@Valid @RequestBody CreateSessionRequest request) {
        capabilityGuard.require(Capability.MANAGE_SESSIONS);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    /** Scoped per role (§2): admin all; teacher own; student self; parent own children's. */
    @GetMapping
    public List<SessionResponse> list(@RequestParam(required = false) String scope,
                                      @RequestParam(required = false) SessionStatus status,
                                      @RequestParam(required = false) Long courseId,
                                      @RequestParam(required = false)
                                      @org.springframework.format.annotation.DateTimeFormat(
                                              iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
                                      java.time.LocalDateTime updatedAfter) {
        CurrentUser me = CurrentUserContext.require();
        return service.list(scope, status, courseId, me, updatedAfter);
    }

    @GetMapping("/{id}")
    public SessionResponse get(@PathVariable Long id) {
        CurrentUser me = CurrentUserContext.require();
        return service.get(id, me);
    }

    @PostMapping("/{id}/cancel")
    public SessionResponse cancel(@PathVariable Long id) {
        capabilityGuard.require(Capability.MANAGE_SESSIONS);
        return service.cancel(id);
    }

    @PostMapping("/{id}/reschedule")
    public SessionResponse reschedule(@PathVariable Long id, @Valid @RequestBody RescheduleRequest request) {
        capabilityGuard.require(Capability.MANAGE_SESSIONS);
        return service.reschedule(id, request);
    }

    /** Assign a substitute teacher for one session (Phase 23) — requires the MANAGE_SESSIONS capability. */
    @PostMapping("/{id}/substitute")
    public SessionResponse substitute(@PathVariable Long id, @Valid @RequestBody SubstituteRequest request) {
        CurrentUser me = CurrentUserContext.require();
        capabilityGuard.require(Capability.MANAGE_SESSIONS);
        return service.substitute(id, request.substituteTeacherId(), me.userId());
    }
}
