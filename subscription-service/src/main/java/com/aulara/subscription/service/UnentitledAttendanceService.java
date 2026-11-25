package com.aulara.subscription.service;

import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.subscription.domain.entity.UnentitledAttendance;
import com.aulara.subscription.dto.response.UnentitledAttendanceResponse;
import com.aulara.subscription.repository.UnentitledAttendanceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** The admin "à traiter" queue of unbilled PRESENT marks (Phase C read-model). */
@Service
public class UnentitledAttendanceService {

    private final UnentitledAttendanceRepository repo;
    private final TenantResolver tenant;

    public UnentitledAttendanceService(UnentitledAttendanceRepository repo, TenantResolver tenant) {
        this.repo = repo;
        this.tenant = tenant;
    }

    @Transactional(readOnly = true)
    public List<UnentitledAttendanceResponse> queue() {
        return repo.findByOrganizationIdAndResolvedOrderByFlaggedAtDesc(tenant.orgId(), false).stream()
                .map(UnentitledAttendanceResponse::of).toList();
    }

    @Transactional
    public void resolve(Long id) {
        UnentitledAttendance entry = repo.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("UnentitledAttendance", id));
        entry.resolve();
    }
}
