package com.aulara.subscription.repository;

import com.aulara.subscription.domain.entity.UnentitledAttendance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UnentitledAttendanceRepository extends JpaRepository<UnentitledAttendance, Long> {

    boolean existsBySessionIdAndStudentId(Long sessionId, Long studentId);

    List<UnentitledAttendance> findByOrganizationIdAndResolvedOrderByFlaggedAtDesc(Long organizationId, boolean resolved);

    Optional<UnentitledAttendance> findByIdAndOrganizationId(Long id, Long organizationId);
}
