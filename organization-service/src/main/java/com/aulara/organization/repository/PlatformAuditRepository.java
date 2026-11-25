package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.PlatformAuditEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PlatformAuditRepository
        extends JpaRepository<PlatformAuditEntry, Long>, JpaSpecificationExecutor<PlatformAuditEntry> {
}
