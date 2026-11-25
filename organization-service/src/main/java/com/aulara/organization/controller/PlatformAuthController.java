package com.aulara.organization.controller;

import com.aulara.organization.dto.request.PlatformLoginRequest;
import com.aulara.organization.dto.response.PlatformAuthResponse;
import com.aulara.organization.exception.InvalidPlatformCredentialsException;
import com.aulara.organization.security.PlatformAdminAuthenticator;
import com.aulara.organization.security.PlatformJwtIssuer;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Platform-operator login — the one open platform endpoint (exempted by {@code PlatformAuthFilter}
 * and opened at the gateway). Authenticates the bootstrap platform admin and mints a
 * {@code PLATFORM_ADMIN} token for the provisioning API.
 */
@RestController
@RequestMapping("/api/platform")
public class PlatformAuthController {

    private final PlatformAdminAuthenticator authenticator;
    private final PlatformJwtIssuer issuer;

    public PlatformAuthController(PlatformAdminAuthenticator authenticator, PlatformJwtIssuer issuer) {
        this.authenticator = authenticator;
        this.issuer = issuer;
    }

    @PostMapping("/login")
    public PlatformAuthResponse login(@Valid @RequestBody PlatformLoginRequest request) {
        if (!authenticator.authenticate(request.email(), request.password())) {
            throw new InvalidPlatformCredentialsException();
        }
        return new PlatformAuthResponse(issuer.issue(authenticator.subject()));
    }
}
