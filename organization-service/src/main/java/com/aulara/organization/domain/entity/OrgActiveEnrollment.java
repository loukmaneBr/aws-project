package com.aulara.organization.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * A mirror of a student's active enrollment in a course (Phase 18). Distinct students over this set is
 * the usage count. A replica of course-service's authority, kept only so the counter moves in near real
 * time between nightly reconciliations. M9: {@code activeCount} refcounts the backing group-enrollments
 * (a student may be in several groups of one course since V12), so the row survives until the last ends.
 */
@Entity
@Table(name = "org_active_enrollments",
        uniqueConstraints = @UniqueConstraint(name = "uq_org_active_enrollments",
                columnNames = {"organization_id", "student_id", "course_id"}))
public class OrgActiveEnrollment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Column(name = "course_id", nullable = false)
    private Long courseId;

    /** M9: how many ACTIVE group-enrollments for this (student, course) back this row. */
    @Column(name = "active_count", nullable = false)
    private int activeCount = 1;

    protected OrgActiveEnrollment() {
    }

    public OrgActiveEnrollment(Long organizationId, Long studentId, Long courseId) {
        this.organizationId = organizationId;
        this.studentId = studentId;
        this.courseId = courseId;
        this.activeCount = 1;
    }

    public Long getId() {
        return id;
    }

    public int getActiveCount() {
        return activeCount;
    }

    /** One more group-enrollment for this (student, course). */
    public void increment() {
        activeCount++;
    }

    /** One fewer group-enrollment; @return the remaining count (row should be deleted when it hits 0). */
    public int decrement() {
        return --activeCount;
    }
}
