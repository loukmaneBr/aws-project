package com.aulara.session.service;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.session.client.DomainGateway;
import com.aulara.session.client.dto.GroupDto;
import com.aulara.session.domain.entity.GenerationLedger;
import com.aulara.session.domain.entity.Room;
import com.aulara.session.domain.entity.ScheduleTemplate;
import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.enums.GenerationOutcome;
import com.aulara.session.dto.request.CreateTemplateRequest;
import com.aulara.session.dto.request.UpdateTemplateRequest;
import com.aulara.session.dto.response.TemplateResponse;
import com.aulara.session.mapper.TemplateMapper;
import com.aulara.session.repository.GenerationLedgerRepository;
import com.aulara.session.repository.RoomRepository;
import com.aulara.session.repository.ScheduleTemplateRepository;
import com.aulara.session.repository.SessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Schedule templates (Phase 22): CRUD plus the future-only edit semantics. Editing a template reconciles
 * only <b>future, unmarked</b> generated sessions — a still-PLANNED generated session for a future date is
 * cancelled and re-materialized under the new template; attendance-bearing (submitted) and past sessions
 * are left exactly as they are. Manual one-off session creation is untouched by any of this.
 */
@Service
public class TemplateService {

    private static final Logger log = LoggerFactory.getLogger(TemplateService.class);

    private final ScheduleTemplateRepository templates;
    private final RoomRepository rooms;
    private final GenerationLedgerRepository ledger;
    private final SessionRepository sessions;
    private final DomainGateway domain;
    private final OrgTime orgTime;
    private final GenerationService generation;
    private final TenantResolver tenant;

    public TemplateService(ScheduleTemplateRepository templates, RoomRepository rooms,
                           GenerationLedgerRepository ledger, SessionRepository sessions, DomainGateway domain,
                           OrgTime orgTime, GenerationService generation, TenantResolver tenant) {
        this.templates = templates;
        this.rooms = rooms;
        this.ledger = ledger;
        this.sessions = sessions;
        this.domain = domain;
        this.orgTime = orgTime;
        this.generation = generation;
        this.tenant = tenant;
    }

    @Transactional
    public TemplateResponse create(CreateTemplateRequest request, Long byUserId) {
        long orgId = tenant.orgId();
        GroupDto group = domain.requireGroup(request.groupId());
        if (CurrentUserContext.outOfBranchScope(group.branchId())) {
            // Phase E: a branch-scoped caller cannot schedule another branch's group — it reads as not-found.
            throw new ResourceNotFoundException("Group", request.groupId());
        }
        Long teacherId = request.teacherId() != null ? request.teacherId() : group.teacherId();
        Long branchId = group.branchId();
        assertRoomInBranch(orgId, request.roomId(), branchId);
        ScheduleTemplate template = templates.save(new ScheduleTemplate(orgId, group.courseId(), group.id(), teacherId,
                request.roomId(), branchId, request.weekday(), request.startTime(), request.durationMinutes(),
                request.activeFrom(), request.activeUntil(), byUserId));
        log.info("schedule template created: org={} group={} weekday={} {} (template {})",
                orgId, group.id(), request.weekday(), request.startTime(), template.getId());
        return TemplateMapper.toResponse(template);
    }

    @Transactional(readOnly = true)
    public List<TemplateResponse> list() {
        return templates.findByOrganizationIdOrderByIdAsc(tenant.orgId()).stream()
                .filter(t -> !CurrentUserContext.outOfBranchScope(t.getBranchId())) // Phase E: branch confinement
                .map(TemplateMapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public TemplateResponse get(Long id) {
        return templates.findByIdAndOrganizationId(id, tenant.orgId())
                .filter(t -> !CurrentUserContext.outOfBranchScope(t.getBranchId()))
                .map(TemplateMapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("ScheduleTemplate", id));
    }

    @Transactional
    public TemplateResponse update(Long id, UpdateTemplateRequest request) {
        long orgId = tenant.orgId();
        ScheduleTemplate template = templates.findByIdAndOrganizationId(id, orgId)
                .filter(t -> !CurrentUserContext.outOfBranchScope(t.getBranchId())) // out-of-scope reads as not-found
                .orElseThrow(() -> new ResourceNotFoundException("ScheduleTemplate", id));
        Long teacherId = request.teacherId() != null ? request.teacherId() : template.getTeacherId();
        assertRoomInBranch(orgId, request.roomId(), template.getBranchId());
        template.update(teacherId, request.roomId(), request.weekday(), request.startTime(),
                request.durationMinutes(), request.activeFrom(), request.activeUntil(), request.active());
        templates.save(template);
        reconcileFuture(template);
        log.info("schedule template updated: org={} template={} (future reconciled)", orgId, id);
        return TemplateMapper.toResponse(template);
    }

    /**
     * Frees future, unmarked generated occurrences so the edited template re-materializes them, and leaves
     * everything the edit must not touch: past occurrences, and sessions that already bear attendance
     * (anything no longer PLANNED). Then a regeneration fills the cleared future back in under the new
     * template — other templates' occurrences are already ledgered, so they are skipped (idempotent).
     */
    private void reconcileFuture(ScheduleTemplate template) {
        long orgId = template.getOrganizationId();
        LocalDate today = orgTime.now(orgId).toLocalDate();
        for (GenerationLedger row : ledger.findByTemplateIdAndOccurrenceDateGreaterThanEqual(template.getId(), today)) {
            if (row.getOutcome() == GenerationOutcome.CREATED && row.getSessionId() != null) {
                Session session = sessions.findByIdAndOrganizationId(row.getSessionId(), orgId).orElse(null);
                if (session != null && session.isPlanned()) {
                    session.cancel(); // superseded: the slot is freed and re-materialized below
                    ledger.delete(row);
                }
                // else: attendance-bearing or already terminal — untouched (the future-edit boundary)
            } else {
                // a future holiday/conflict decision — clear it so it is re-evaluated against the new template
                ledger.delete(row);
            }
        }
        generation.generateForOrg(orgId);
    }

    private void assertRoomInBranch(long orgId, Long roomId, Long branchId) {
        if (roomId == null) {
            return;
        }
        Room room = rooms.findByIdAndOrganizationId(roomId, orgId)
                .orElseThrow(() -> new BadRequestException("Unknown room " + roomId));
        if (!room.isActive()) {
            throw new BadRequestException("Room " + roomId + " is inactive");
        }
        if (branchId == null) {
            throw new BadRequestException("A room requires the course to belong to a branch");
        }
        if (!room.getBranchId().equals(branchId)) {
            throw new BadRequestException("Room " + roomId + " is in branch " + room.getBranchId()
                    + ", not the course's branch " + branchId);
        }
    }
}
