package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.SaasPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SaasPlanRepository extends JpaRepository<SaasPlan, Long> {

    Optional<SaasPlan> findByCodeAndVersion(String code, Integer version);
}
