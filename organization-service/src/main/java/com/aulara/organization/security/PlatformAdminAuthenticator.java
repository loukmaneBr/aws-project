package com.aulara.organization.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * The bootstrap platform administrator, configured from the environment (mirrors user-service's
 * bootstrap admin). There is no platform-admin table: a single super-operator credential is enough
 * to run provisioning. The password is BCrypt-encoded once at startup and matched on login, so the
 * plaintext lives only in the environment.
 */
@Component
public class PlatformAdminAuthenticator {

    private static final Logger log = LoggerFactory.getLogger(PlatformAdminAuthenticator.class);

    private final PasswordEncoder encoder;
    private final String email;
    private final String passwordHash;
    private final boolean configured;

    public PlatformAdminAuthenticator(PasswordEncoder encoder,
                                      @Value("${aulara.platform.admin.email:}") String email,
                                      @Value("${aulara.platform.admin.password:}") String password) {
        this.encoder = encoder;
        this.email = email == null ? "" : email.trim();
        this.configured = !this.email.isBlank() && password != null && !password.isBlank();
        this.passwordHash = configured ? encoder.encode(password) : null;
        if (!configured) {
            log.warn("No platform administrator configured (AULARA_PLATFORM_ADMIN_EMAIL / "
                    + "AULARA_PLATFORM_ADMIN_PASSWORD): the platform login is disabled.");
        }
    }

    /** @return true when the credentials match the configured platform administrator. */
    public boolean authenticate(String email, String password) {
        if (!configured || email == null || password == null) {
            return false;
        }
        return this.email.equalsIgnoreCase(email.trim()) && encoder.matches(password, passwordHash);
    }

    public String subject() {
        return email;
    }
}
