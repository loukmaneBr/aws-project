package com.aulara.session.repository;

import com.aulara.session.domain.entity.AttendanceCorrection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttendanceCorrectionRepository extends JpaRepository<AttendanceCorrection, Long> {

    /** Replay guard: the same correction id within an organization is the same correction. */
    Optional<AttendanceCorrection> findByOrganizationIdAndCorrectionId(Long organizationId, UUID correctionId);

    /** Newest first — the head of this list is the effective status for a (session, student). */
    List<AttendanceCorrection> findByOrganizationIdAndSessionIdOrderByIdDesc(Long organizationId, Long sessionId);

    List<AttendanceCorrection> findByOrganizationIdAndSessionIdAndStudentIdOrderByIdDesc(
            Long organizationId, Long sessionId, Long studentId);

    /** All corrections for a student, newest first — drives effective status in history and summary. */
    List<AttendanceCorrection> findByOrganizationIdAndStudentIdOrderByIdDesc(Long organizationId, Long studentId);
}
