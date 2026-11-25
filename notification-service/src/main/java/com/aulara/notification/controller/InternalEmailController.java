package com.aulara.notification.controller;

import com.aulara.notification.dispatch.TokenEmailService;
import com.aulara.notification.dto.request.TokenEmailRequest;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service email seam (Phase 24), consumed by Phase 25 signup and by auth's password-reset.
 * Under {@code /internal} — not routed through the gateway, so it is reachable only inside the trusted
 * network, the same posture as the headerless user lookups. Present only when email is enabled.
 */
@RestController
@RequestMapping("/internal/email")
@ConditionalOnProperty(name = "aulara.email.enabled", havingValue = "true")
public class InternalEmailController {

    private final TokenEmailService tokenEmails;

    public InternalEmailController(TokenEmailService tokenEmails) {
        this.tokenEmails = tokenEmails;
    }

    @PostMapping("/verification")
    public ResponseEntity<Void> sendVerification(@Valid @RequestBody TokenEmailRequest request) {
        tokenEmails.sendVerification(request.email(), request.organizationId(), request.link());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/signup-decision")
    public ResponseEntity<Void> sendSignupDecision(
            @Valid @RequestBody com.aulara.notification.dto.request.SignupDecisionEmailRequest request) {
        tokenEmails.sendSignupDecision(request.email(), request.organizationName(), request.approved(),
                request.note(), request.link());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/password-reset")
    public ResponseEntity<Void> sendPasswordReset(@Valid @RequestBody TokenEmailRequest request) {
        tokenEmails.sendPasswordReset(request.email(), request.organizationId(), request.link());
        return ResponseEntity.accepted().build();
    }
}
