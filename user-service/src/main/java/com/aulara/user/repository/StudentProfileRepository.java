package com.aulara.user.repository;

import com.aulara.user.domain.entity.StudentProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;

public interface StudentProfileRepository extends JpaRepository<StudentProfile, Long> {

    Optional<StudentProfile> findByUserIdAndOrganizationId(Long userId, Long organizationId);

    /** Batch org-scoped lookup — one query for a set of student ids (H2: batched recipient resolution). */
    java.util.List<StudentProfile> findByUserIdInAndOrganizationId(java.util.Collection<Long> userIds, Long organizationId);

    /** Is there already a student of this school with this name (any case) and birth date? The import's twin check for minors. */
    @Query("select count(p) > 0 from StudentProfile p, User u "
            + "where u.id = p.userId and p.organizationId = :orgId and u.organizationId = :orgId "
            + "and lower(u.name) = lower(:name) and p.dateOfBirth = :birthDate")
    boolean existsByNameAndBirthDate(@Param("orgId") Long orgId, @Param("name") String name,
                                     @Param("birthDate") LocalDate birthDate);
}
