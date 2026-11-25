package com.aulara.user.controller;

import com.aulara.user.dto.request.ProvisionOwnerRequest;
import com.aulara.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Trusted-network owner lifecycle for the signup funnel (Phase 25), called by organization-service.
 * Under {@code /internal} — not routed through the gateway, so reachable only inside the cluster, the
 * same posture as the headerless user lookups.
 */
@RestController
@RequestMapping("/internal/users")
public class InternalUserController {

    private final UserService service;

    public InternalUserController(UserService service) {
        this.service = service;
    }

    @PostMapping("/provision-owner")
    public Map<String, Long> provisionOwner(@Valid @RequestBody ProvisionOwnerRequest request) {
        return Map.of("userId",
                service.provisionOwner(request.organizationId(), request.name(), request.email(), request.password()));
    }

    @PostMapping("/{id}/activate")
    public ResponseEntity<Void> activate(@PathVariable Long id, @RequestParam Long organizationId) {
        service.activateOwner(organizationId, id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/pending")
    public ResponseEntity<Void> purgePending(@RequestParam Long organizationId) {
        service.purgePendingOwners(organizationId);
        return ResponseEntity.noContent().build();
    }
}
