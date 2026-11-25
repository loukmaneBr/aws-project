package com.aulara.user.repository;

import com.aulara.user.domain.entity.TeacherProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TeacherProfileRepository extends JpaRepository<TeacherProfile, Long> {

    Optional<TeacherProfile> findByUserIdAndOrganizationId(Long userId, Long organizationId);
}
