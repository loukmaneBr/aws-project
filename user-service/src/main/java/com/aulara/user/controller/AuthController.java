package com.aulara.user.controller;

import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.user.dto.request.ChangePasswordRequest;
import com.aulara.user.dto.request.ForgotPasswordRequest;
import com.aulara.user.dto.request.LoginRequest;
import com.aulara.user.dto.request.LogoutRequest;
import com.aulara.user.dto.request.RefreshRequest;
import com.aulara.user.dto.request.ResetPasswordRequest;
import com.aulara.user.dto.request.UpdateOwnProfileRequest;
import com.aulara.user.dto.response.AuthResponse;
import com.aulara.user.dto.response.UserDetailResponse;
import com.aulara.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authentication endpoints. There is no public registration: login is the only open path at the
 * gateway; all accounts are admin-created (bootstrap admin comes from the environment).
 */
@RestController
@RequestMapping("/api/users")
public class AuthController {

    private final UserService service;

    public AuthController(UserService service) {
        this.service = service;
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return service.login(request);
    }

    /**
     * Open path (like login): exchanges a refresh token for a new access token and its rotated
     * successor. Refusals carry a machine-readable code — {@code refresh_reused} means the token
     * leaked and the whole device family has just been revoked.
     */
    @PostMapping("/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return service.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(name = SecurityHeaders.AUTH_JTI, required = false) String jti,
            @RequestBody(required = false) LogoutRequest request) {
        CurrentUserContext.require();
        service.logout(jti, request != null ? request.refreshToken() : null);
        return ResponseEntity.noContent().build();
    }

    /** Authenticated password change; signs out every other device (R1-A). */
    @PostMapping("/me/password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        CurrentUser me = CurrentUserContext.require();
        service.changePassword(me.userId(), request.currentPassword(), request.newPassword(),
                request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    /**
     * Open path (Phase 25, R1-A): begins self-service password recovery. Always 202 regardless of
     * whether the account exists — enumeration-safe, so it cannot be used to probe addresses.
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<Void> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        service.forgotPassword(request.slug(), request.email());
        return ResponseEntity.accepted().build();
    }

    /** Open path: redeems a reset token, sets the new password, and revokes every existing session. */
    @PostMapping("/reset-password")
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        service.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    /** Current user + role-specific profile (children for a parent, subject for a teacher, …). */
    @GetMapping("/me")
    public UserDetailResponse me() {
        CurrentUser me = CurrentUserContext.require();
        return service.getDetail(me.userId());
    }

    /** The signed-in person edits their own display name and phone — every role, only themselves, nothing else. */
    @PatchMapping("/me")
    public UserDetailResponse updateMe(@Valid @RequestBody UpdateOwnProfileRequest request) {
        CurrentUser me = CurrentUserContext.require();
        return service.updateOwnProfile(me.userId(), request);
    }
}
