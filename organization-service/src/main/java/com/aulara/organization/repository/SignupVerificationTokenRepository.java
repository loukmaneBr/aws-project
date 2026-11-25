package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.SignupVerificationToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SignupVerificationTokenRepository extends JpaRepository<SignupVerificationToken, Long> {

    Optional<SignupVerificationToken> findByTokenHash(String tokenHash);

    Optional<SignupVerificationToken> findFirstByOrganizationIdOrderByCreatedAtDesc(Long organizationId);

    void deleteByOrganizationId(Long organizationId);
}
