package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.PlanBandChange;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PlanBandChangeRepository extends JpaRepository<PlanBandChange, Long> {

    List<PlanBandChange> findByBandIdOrderByChangedAtDesc(Long bandId);
}
