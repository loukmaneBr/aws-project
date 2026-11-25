package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.OrgUsage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrgUsageRepository extends JpaRepository<OrgUsage, Long> {

    /** Active students across every school (platform dashboard). */
    @org.springframework.data.jpa.repository.Query("select coalesce(sum(u.activeStudents), 0) from OrgUsage u")
    long totalActiveStudents();
}
