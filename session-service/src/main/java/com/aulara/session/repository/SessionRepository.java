package com.aulara.session.repository;

import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.enums.SessionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SessionRepository extends JpaRepository<Session, Long>, JpaSpecificationExecutor<Session> {

    Optional<Session> findByIdAndOrganizationId(Long id, Long organizationId);

    long countByOrganizationIdAndStartTimeBetween(Long organizationId, LocalDateTime from, LocalDateTime to);

    /** Sessions starting within a window — the teacher-load view aggregates these (Phase L). */
    List<Session> findByOrganizationIdAndStartTimeBetween(Long organizationId, LocalDateTime from, LocalDateTime to);

    long countByOrganizationIdAndTeacherIdAndStartTimeBetween(
            Long organizationId, Long teacherId, LocalDateTime from, LocalDateTime to);

    /**
     * Sessions that would clash with a booking of the given teacher over {@code [start, end)} — strict
     * interval overlap ({@code start < existing.end AND existing.start < end}), so touching endpoints do
     * not conflict. Only occupying statuses count; {@code excludeId} skips the session being rescheduled.
     */
    @Query("select s from Session s where s.organizationId = :orgId and s.teacherId = :teacherId "
            + "and s.status in :statuses and s.endTime > :now and s.startTime < :end and s.endTime > :start "
            + "and (:excludeId is null or s.id <> :excludeId)")
    List<Session> overlappingForTeacher(@Param("orgId") Long organizationId, @Param("teacherId") Long teacherId,
                                        @Param("statuses") Collection<SessionStatus> statuses,
                                        @Param("now") LocalDateTime now,
                                        @Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                                        @Param("excludeId") Long excludeId);

    /** As {@link #overlappingForTeacher} but for a room. */
    @Query("select s from Session s where s.organizationId = :orgId and s.roomId = :roomId "
            + "and s.status in :statuses and s.endTime > :now and s.startTime < :end and s.endTime > :start "
            + "and (:excludeId is null or s.id <> :excludeId)")
    List<Session> overlappingForRoom(@Param("orgId") Long organizationId, @Param("roomId") Long roomId,
                                     @Param("statuses") Collection<SessionStatus> statuses,
                                     @Param("now") LocalDateTime now,
                                     @Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                                     @Param("excludeId") Long excludeId);
}
