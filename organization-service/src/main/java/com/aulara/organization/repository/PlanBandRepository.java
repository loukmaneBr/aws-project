package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.PlanBand;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PlanBandRepository extends JpaRepository<PlanBand, Long> {

    Optional<PlanBand> findByCode(String code);

    List<PlanBand> findAllByOrderBySortOrderAsc();

    Optional<PlanBand> findByPlanIdAndCode(Long planId, String code);

    List<PlanBand> findByPlanIdOrderBySortOrderAsc(Long planId);

    /** The public/tenant pricing catalog (Phase I): active bands only, in display order. */
    List<PlanBand> findByActiveTrueOrderBySortOrderAsc();

    /** The current trial default(s) — normally exactly one; a list so a stray extra can be cleared. */
    List<PlanBand> findByDefaultBandTrue();

    /** The band a new trial lands on: the active default, or empty to fall back to the seed code. */
    Optional<PlanBand> findFirstByDefaultBandTrueAndActiveTrueOrderBySortOrderAsc();
}
