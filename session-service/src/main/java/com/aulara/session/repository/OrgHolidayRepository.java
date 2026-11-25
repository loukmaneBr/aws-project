package com.aulara.session.repository;

import com.aulara.session.domain.entity.OrgHoliday;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface OrgHolidayRepository extends JpaRepository<OrgHoliday, Long> {

    Optional<OrgHoliday> findByIdAndOrganizationId(Long id, Long organizationId);

    List<OrgHoliday> findByOrganizationIdOrderByDateAsc(Long organizationId);

    List<OrgHoliday> findByOrganizationIdAndDateBetweenOrderByDateAsc(Long organizationId, LocalDate from, LocalDate to);

    /** The generator's holiday-awareness check (Phase 22). */
    boolean existsByOrganizationIdAndDate(Long organizationId, LocalDate date);

    boolean existsByOrganizationIdAndDateAndIdNot(Long organizationId, LocalDate date, Long id);
}
