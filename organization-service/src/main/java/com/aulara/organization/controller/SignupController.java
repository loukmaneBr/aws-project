package com.aulara.organization.controller;

import com.aulara.organization.dto.request.ResendVerificationRequest;
import com.aulara.organization.dto.request.SignupRequest;
import com.aulara.organization.dto.request.VerifySignupRequest;
import com.aulara.organization.dto.response.SignupResponse;
import com.aulara.organization.service.SignupService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The public front door (Phase 25). These are open paths at the gateway — no token, identity headers
 * stripped, per-IP throttled — the approved amendment to no-public-registration: org-owner signup
 * only. In-org accounts stay admin-created.
 */
@RestController
@RequestMapping("/api/signup")
public class SignupController {

    private final SignupService signup;

    public SignupController(SignupService signup) {
        this.signup = signup;
    }

    @PostMapping
    public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity.accepted().body(signup.signup(request));
    }

    @PostMapping("/verify")
    public SignupResponse verify(@Valid @RequestBody VerifySignupRequest request) {
        return signup.verify(request.token());
    }

    @PostMapping("/resend")
    public ResponseEntity<SignupResponse> resend(@Valid @RequestBody ResendVerificationRequest request) {
        return ResponseEntity.accepted().body(signup.resend(request.slug()));
    }
}
