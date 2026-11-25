package com.aulara.user.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Teacher-specific attributes, 1:1 with a users row (PK = user id). */
@Entity
@Table(name = "teacher_profiles")
public class TeacherProfile {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "subject_area", length = 120)
    private String subjectArea;

    protected TeacherProfile() {
        // for JPA
    }

    public TeacherProfile(Long organizationId, Long userId, String subjectArea) {
        this.organizationId = organizationId;
        this.userId = userId;
        this.subjectArea = subjectArea;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public String getSubjectArea() {
        return subjectArea;
    }

    public void changeSubjectArea(String subjectArea) {
        this.subjectArea = subjectArea;
    }
}
