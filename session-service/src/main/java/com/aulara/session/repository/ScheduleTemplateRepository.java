package com.aulara.session.repository;

import com.aulara.session.domain.entity.ScheduleTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ScheduleTemplateRepository extends JpaRepository<ScheduleTemplate, Long> {

    Optional<ScheduleTemplate> findByIdAndOrganizationId(Long id, Long organizationId);

    List<ScheduleTemplate> findByOrganizationIdOrderByIdAsc(Long organizationId);

    /** Active templates for an org — the generator's working set for that org's chunk. */
    List<ScheduleTemplate> findByOrganizationIdAndActiveTrue(Long organizationId);
}
