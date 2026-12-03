package com.aulara.user.config;

import com.aulara.common.observability.LogSanitizer;
import com.aulara.common.security.Role;
import com.aulara.user.domain.entity.User;
import com.aulara.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * There is no public registration (plan v2 §0.2 decision 5): every user is admin-created. This
 * runner seeds the first ADMIN from the environment on an empty system so someone can log in.
 */
@Component
public class BootstrapAdminRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminRunner.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final long defaultOrgId;
    private final String email;
    private final String password;
    private final String name;

    public BootstrapAdminRunner(UserRepository users, PasswordEncoder passwordEncoder,
                                @Value("${aulara.default-org-id:1}") long defaultOrgId,
                                @Value("${aulara.bootstrap.admin.email:}") String email,
                                @Value("${aulara.bootstrap.admin.password:}") String password,
                                @Value("${aulara.bootstrap.admin.name:Administrator}") String name) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.defaultOrgId = defaultOrgId;
        this.email = email;
        this.password = password;
        this.name = name;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // Runs at startup, with no tenant in scope: the first admin belongs to the default organization,
        // named explicitly (as DefaultOrgRegistryBootstrap does). The TenantResolver fallback to it is
        // dev/test only (M1, TenantFallbackPolicy) and would fail the startup in prod.
        long orgId = defaultOrgId;
        if (users.existsByOrganizationIdAndRole(orgId, Role.OWNER)) {
            return;
        }
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            log.warn("No ADMIN exists and no bootstrap credentials configured "
                    + "(AULARA_BOOTSTRAP_ADMIN_EMAIL / AULARA_BOOTSTRAP_ADMIN_PASSWORD): nobody can log in yet.");
            return;
        }
        users.save(new User(orgId, name, email, passwordEncoder.encode(password), null, Role.OWNER));
        log.info("Bootstrap ADMIN created for {} in organization {}", LogSanitizer.maskEmail(email), orgId);
    }
}
