package com.aulara.user.config;

import com.aulara.common.observability.LogSanitizer;
import com.aulara.common.security.Role;
import com.aulara.user.domain.entity.User;
import com.aulara.user.repository.UserRepository;
import com.aulara.user.service.TenantResolver;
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
    private final TenantResolver tenant;
    private final String email;
    private final String password;
    private final String name;

    public BootstrapAdminRunner(UserRepository users, PasswordEncoder passwordEncoder, TenantResolver tenant,
                                @Value("${aulara.bootstrap.admin.email:}") String email,
                                @Value("${aulara.bootstrap.admin.password:}") String password,
                                @Value("${aulara.bootstrap.admin.name:Administrator}") String name) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tenant = tenant;
        this.email = email;
        this.password = password;
        this.name = name;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // Runs at startup (no request context), so the resolver yields the default organization (#1).
        long orgId = tenant.orgId();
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
