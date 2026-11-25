package com.aulara.session.repository;

import com.aulara.session.domain.entity.TeacherAvailability;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TeacherAvailabilityRepository extends JpaRepository<TeacherAvailability, Long> {

    List<TeacherAvailability> findByOrganizationIdAndTeacherUserId(Long organizationId, Long teacherUserId);

    void deleteByOrganizationIdAndTeacherUserId(Long organizationId, Long teacherUserId);
}
