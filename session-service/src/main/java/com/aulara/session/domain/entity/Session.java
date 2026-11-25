package com.aulara.session.domain.entity;

import com.aulara.session.domain.enums.SessionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "sessions")
public class Session {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "branch_id")
    private Long branchId; // denormalized from the course (null = org-wide)

    @Column(name = "course_id", nullable = false)
    private Long courseId; // denormalized from the group (the sellable program the student subscribes to)

    @Column(name = "group_id", nullable = false)
    private Long groupId; // the scheduled cohort this session belongs to

    @Column(name = "teacher_id", nullable = false)
    private Long teacherId; // denormalized from the group at creation

    @Column(name = "room_id")
    private Long roomId; // optional physical room (Phase 21); same branch as the session

    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalDateTime endTime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private SessionStatus status;

    @Column(name = "superseded_by_session_id")
    private Long supersededBySessionId;

    /** The teacher this session had before any substitution (Phase 23) — preserved for audit. */
    @Column(name = "original_teacher_id")
    private Long originalTeacherId;

    /** The substitute currently teaching this session, if any (Phase 23); equals {@code teacherId} when set. */
    @Column(name = "substitute_teacher_id")
    private Long substituteTeacherId;

    /** The cancelled session this one makes up, if any (Phase 23). */
    @Column(name = "makeup_for_session_id")
    private Long makeupForSessionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected Session() {
        // for JPA
    }

    public Session(Long organizationId, Long courseId, Long groupId, Long teacherId, LocalDateTime startTime,
                   LocalDateTime endTime, Long branchId, Long roomId) {
        this.organizationId = organizationId;
        this.courseId = courseId;
        this.groupId = groupId;
        this.teacherId = teacherId;
        this.startTime = startTime;
        this.endTime = endTime;
        this.branchId = branchId;
        this.roomId = roomId;
        this.status = SessionStatus.PLANNED;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getBranchId() {
        return branchId;
    }

    public Long getCourseId() {
        return courseId;
    }

    public Long getGroupId() {
        return groupId;
    }

    public Long getTeacherId() {
        return teacherId;
    }

    public Long getRoomId() {
        return roomId;
    }

    public LocalDateTime getStartTime() {
        return startTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    public SessionStatus getStatus() {
        return status;
    }

    public Long getSupersededBySessionId() {
        return supersededBySessionId;
    }

    public Long getOriginalTeacherId() {
        return originalTeacherId;
    }

    public Long getSubstituteTeacherId() {
        return substituteTeacherId;
    }

    public Long getMakeupForSessionId() {
        return makeupForSessionId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public boolean isPlanned() {
        return status == SessionStatus.PLANNED;
    }

    public void cancel() {
        this.status = SessionStatus.CANCELLED;
        touch();
    }

    public void markRescheduled(Long newSessionId) {
        this.status = SessionStatus.RESCHEDULED;
        this.supersededBySessionId = newSessionId;
        touch();
    }

    public void complete() {
        this.status = SessionStatus.COMPLETED;
        touch();
    }

    /**
     * Swap in a substitute teacher for this one session (Phase 23). The effective {@code teacherId}
     * becomes the substitute — so attendance ownership, conflict checks, and listings all follow the
     * person actually teaching — while the very first original is preserved for audit.
     */
    public void substitute(Long newTeacherId) {
        if (this.originalTeacherId == null) {
            this.originalTeacherId = this.teacherId;
        }
        this.substituteTeacherId = newTeacherId;
        this.teacherId = newTeacherId;
        touch();
    }

    /** Link this (new) session to the cancelled session it makes up (Phase 23). */
    public void linkMakeup(Long makeupForSessionId) {
        this.makeupForSessionId = makeupForSessionId;
    }

    private void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
