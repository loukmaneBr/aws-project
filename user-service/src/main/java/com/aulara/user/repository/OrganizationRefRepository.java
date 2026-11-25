package com.aulara.user.repository;

import com.aulara.user.domain.entity.OrganizationRef;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrganizationRefRepository extends JpaRepository<OrganizationRef, Long> {

    Optional<OrganizationRef> findBySlug(String slug);
}
