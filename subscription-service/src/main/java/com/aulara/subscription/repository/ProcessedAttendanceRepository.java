package com.aulara.subscription.repository;

import com.aulara.subscription.domain.entity.ProcessedAttendance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProcessedAttendanceRepository extends JpaRepository<ProcessedAttendance, Long> {

    boolean existsBySessionIdAndStudentId(Long sessionId, Long studentId);

    /** Used by a correction to find the pack the original attendance was deducted from (Phase 15). */
    Optional<ProcessedAttendance> findByOrganizationIdAndSessionIdAndStudentId(
            Long organizationId, Long sessionId, Long studentId);
}
