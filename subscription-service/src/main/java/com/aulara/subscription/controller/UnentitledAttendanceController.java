package com.aulara.subscription.controller;

import com.aulara.common.security.CurrentUserContext;
import com.aulara.subscription.dto.response.UnentitledAttendanceResponse;
import com.aulara.subscription.service.UnentitledAttendanceService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The admin "à traiter" queue of PRESENT marks a plan couldn't cover (Phase C). Admin-only: the people
 * who bill the drop-in or correct the record. The literal {@code /unentitled} segment routes here rather
 * than to {@code /api/subscriptions/{id}}.
 */
@RestController
@RequestMapping("/api/subscriptions/unentitled")
public class UnentitledAttendanceController {

    private final UnentitledAttendanceService service;

    public UnentitledAttendanceController(UnentitledAttendanceService service) {
        this.service = service;
    }

    @GetMapping
    public List<UnentitledAttendanceResponse> queue() {
        CurrentUserContext.requireAdmin();
        return service.queue();
    }

    @PostMapping("/{id}/resolve")
    public ResponseEntity<Void> resolve(@PathVariable Long id) {
        CurrentUserContext.requireAdmin();
        service.resolve(id);
        return ResponseEntity.noContent().build();
    }
}
