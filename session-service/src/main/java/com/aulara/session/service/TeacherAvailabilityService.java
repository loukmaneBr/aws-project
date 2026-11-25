package com.aulara.session.service;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.session.domain.entity.TeacherAvailability;
import com.aulara.session.dto.request.AvailabilitySlotRequest;
import com.aulara.session.dto.response.AvailabilityResponse;
import com.aulara.session.repository.TeacherAvailabilityRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * A teacher's weekly working hours (Phase L): CRUD, plus the scheduler check that a session falls within
 * them. Enforcement is opt-in ({@code aulara.scheduling.enforce-availability}); with it off the check is
 * a no-op (advisory rollout), and a teacher with no windows defined is always unconstrained.
 */
@Service
public class TeacherAvailabilityService {

    private final TeacherAvailabilityRepository availability;
    private final TenantResolver tenant;
    private final boolean enforce;

    public TeacherAvailabilityService(TeacherAvailabilityRepository availability, TenantResolver tenant,
                                      @Value("${aulara.scheduling.enforce-availability:false}") boolean enforce) {
        this.availability = availability;
        this.tenant = tenant;
        this.enforce = enforce;
    }

    /** Replaces a teacher's whole weekly availability at once. An empty list clears it. */
    @Transactional
    public List<AvailabilityResponse> setAvailability(Long teacherUserId, List<AvailabilitySlotRequest> slots) {
        long orgId = tenant.orgId();
        for (AvailabilitySlotRequest slot : slots) {
            if (!slot.endTime().isAfter(slot.startTime())) {
                throw new BadRequestException("endTime must be after startTime");
            }
        }
        availability.deleteByOrganizationIdAndTeacherUserId(orgId, teacherUserId);
        return slots.stream()
                .map(s -> availability.save(new TeacherAvailability(orgId, teacherUserId,
                        s.dayOfWeek(), s.startTime(), s.endTime(), s.branchId())))
                .map(AvailabilityResponse::of)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AvailabilityResponse> listAvailability(Long teacherUserId) {
        return availability.findByOrganizationIdAndTeacherUserId(tenant.orgId(), teacherUserId).stream()
                .map(AvailabilityResponse::of).toList();
    }

    /**
     * When enforcement is on, refuses a session that falls outside every one of the teacher's windows.
     * A teacher with no windows is unconstrained; off, this does nothing.
     */
    @Transactional(readOnly = true)
    public void assertWithin(long orgId, Long teacherId, LocalDateTime start, LocalDateTime end) {
        if (!enforce) {
            return;
        }
        List<TeacherAvailability> windows = availability.findByOrganizationIdAndTeacherUserId(orgId, teacherId);
        if (windows.isEmpty()) {
            return;
        }
        int day = start.getDayOfWeek().getValue();
        LocalTime from = start.toLocalTime();
        LocalTime to = end.toLocalTime();
        boolean within = windows.stream().anyMatch(w -> w.getDayOfWeek() == day
                && !from.isBefore(w.getStartTime()) && !to.isAfter(w.getEndTime()));
        if (!within) {
            throw new ConflictException("Session falls outside the teacher's availability");
        }
    }
}
