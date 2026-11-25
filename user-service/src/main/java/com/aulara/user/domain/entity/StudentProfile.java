package com.aulara.user.domain.entity;

import com.aulara.user.domain.enums.StudentType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;

/** Student-specific attributes, 1:1 with a users row (PK = user id). */
@Entity
@Table(name = "student_profiles")
public class StudentProfile {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "student_type", nullable = false, length = 10)
    private StudentType studentType;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    protected StudentProfile() {
        // for JPA
    }

    public StudentProfile(Long organizationId, Long userId, StudentType studentType, LocalDate dateOfBirth) {
        this.organizationId = organizationId;
        this.userId = userId;
        this.studentType = studentType;
        this.dateOfBirth = dateOfBirth;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public StudentType getStudentType() {
        return studentType;
    }

    public LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    public void changeDateOfBirth(LocalDate dateOfBirth) {
        this.dateOfBirth = dateOfBirth;
    }
}
