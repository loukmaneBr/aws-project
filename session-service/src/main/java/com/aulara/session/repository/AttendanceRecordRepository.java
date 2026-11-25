package com.aulara.session.repository;

import com.aulara.session.domain.entity.AttendanceRecord;
import com.aulara.session.domain.enums.AttendanceStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AttendanceRecordRepository extends JpaRepository<AttendanceRecord, Long> {

    List<AttendanceRecord> findBySessionId(Long sessionId);

    Optional<AttendanceRecord> findBySessionIdAndStudentId(Long sessionId, Long studentId);

    List<AttendanceRecord> findByStudentIdAndStatus(Long studentId, AttendanceStatus status);

    List<AttendanceRecord> findByStudentIdOrderByIdDesc(Long studentId);

    /** Delta read (Phase 16): a student's attendance rows changed since the client's checkpoint. */
    List<AttendanceRecord> findByStudentIdAndUpdatedAtGreaterThanOrderByUpdatedAtAsc(
            Long studentId, java.time.LocalDateTime updatedAfter);

    long countByStudentIdAndStatus(Long studentId, AttendanceStatus status);
}
