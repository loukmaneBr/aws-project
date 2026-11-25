package com.aulara.session.service;

import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.session.domain.entity.OrgHoliday;
import com.aulara.session.dto.request.CreateHolidayRequest;
import com.aulara.session.dto.response.HolidayResponse;
import com.aulara.session.mapper.HolidayMapper;
import com.aulara.session.repository.OrgHolidayRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * The org holiday calendar (Phase 21). Org-level (no per-branch holidays). Exposes {@link #isHoliday}
 * for the Phase 22 generator, which skips these dates when materializing sessions.
 */
@Service
public class HolidayService {

    private final OrgHolidayRepository holidays;
    private final TenantResolver tenant;

    public HolidayService(OrgHolidayRepository holidays, TenantResolver tenant) {
        this.holidays = holidays;
        this.tenant = tenant;
    }

    @Transactional
    public HolidayResponse create(CreateHolidayRequest request) {
        long orgId = tenant.orgId();
        if (holidays.existsByOrganizationIdAndDate(orgId, request.date())) {
            throw new ConflictException("A holiday already exists on " + request.date());
        }
        return HolidayMapper.toResponse(holidays.save(new OrgHoliday(orgId, request.date(), request.label())));
    }

    @Transactional(readOnly = true)
    public List<HolidayResponse> list(LocalDate from, LocalDate to) {
        long orgId = tenant.orgId();
        List<OrgHoliday> found = (from != null && to != null)
                ? holidays.findByOrganizationIdAndDateBetweenOrderByDateAsc(orgId, from, to)
                : holidays.findByOrganizationIdOrderByDateAsc(orgId);
        return found.stream().map(HolidayMapper::toResponse).toList();
    }

    @Transactional
    public void delete(Long id) {
        OrgHoliday holiday = holidays.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Holiday", id));
        holidays.delete(holiday);
    }

    /** Holiday-awareness for the generator (Phase 22). */
    @Transactional(readOnly = true)
    public boolean isHoliday(long orgId, LocalDate date) {
        return holidays.existsByOrganizationIdAndDate(orgId, date);
    }
}
