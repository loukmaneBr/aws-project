package com.aulara.user.repository;

import com.aulara.common.security.Role;
import com.aulara.user.domain.entity.User;
import com.aulara.user.domain.enums.UserStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

/**
 * All finders are organization-scoped (Phase 03): a user id or email is only ever resolved within a
 * tenant, so a caller in organization A can never reach organization B's rows by id manipulation.
 */
public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    Optional<User> findByIdAndOrganizationId(Long id, Long organizationId);

    /** Batch org-scoped lookup — one query for a whole set of ids (H2: avoids per-id name N+1). */
    java.util.List<User> findByIdInAndOrganizationId(java.util.Collection<Long> ids, Long organizationId);

    Optional<User> findByOrganizationIdAndEmail(Long organizationId, String email);

    boolean existsByOrganizationIdAndEmail(Long organizationId, String email);

    boolean existsByOrganizationIdAndRole(Long organizationId, Role role);

    long countByOrganizationIdAndRole(Long organizationId, Role role);

    long countByOrganizationIdAndRoleAndStatus(Long organizationId, Role role, UserStatus status);

    /** Never-activated owners of a shell org, for the signup purge (Phase 25). */
    List<User> findByOrganizationIdAndStatus(Long organizationId, UserStatus status);
}
