package com.aulara.session.service;

import com.aulara.common.event.SessionCreatedEvent;
import com.aulara.session.domain.entity.GenerationLedger;
import com.aulara.session.domain.entity.ScheduleTemplate;
import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.enums.GenerationOutcome;
import com.aulara.session.messaging.SessionEventPublisher;
import com.aulara.session.repository.GenerationLedgerRepository;
import com.aulara.session.repository.SessionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Materializes ONE template occurrence in its own transaction (Phase 22) — the unit of idempotency and
 * failure isolation for the generator. The order of writes is deliberate: for a created session the
 * ledger row (the {@code UNIQUE(template, occurrence_date)} claim) is written <b>before</b> the event is
 * published, so a concurrent run that lost the race fails at the ledger insert and its whole transaction
 * rolls back — the session is undone and no phantom event escapes.
 */
@Component
public class SessionMaterializer {

    private final SessionRepository sessions;
    private final GenerationLedgerRepository ledger;
    private final HolidayService holidays;
    private final ConflictService conflicts;
    private final SessionEventPublisher publisher;

    public SessionMaterializer(SessionRepository sessions, GenerationLedgerRepository ledger,
                               HolidayService holidays, ConflictService conflicts, SessionEventPublisher publisher) {
        this.sessions = sessions;
        this.ledger = ledger;
        this.holidays = holidays;
        this.conflicts = conflicts;
        this.publisher = publisher;
    }

    /**
     * @return the outcome recorded, or {@code null} if the occurrence was already decided (idempotent skip).
     */
    @Transactional
    public GenerationOutcome materialize(ScheduleTemplate template, String courseName, LocalDate date, long orgId) {
        if (ledger.existsByTemplateIdAndOccurrenceDate(template.getId(), date)) {
            return null; // already created/skipped/conflicted on a prior run — the ledger is the memory
        }
        LocalDateTime start = date.atTime(template.getStartTime());
        LocalDateTime end = start.plusMinutes(template.getDurationMinutes());

        if (holidays.isHoliday(orgId, date)) {
            ledger.save(new GenerationLedger(orgId, template.getId(), date, GenerationOutcome.SKIPPED_HOLIDAY, null));
            return GenerationOutcome.SKIPPED_HOLIDAY;
        }
        if (conflicts.detect(orgId, template.getTeacherId(), template.getRoomId(), start, end, null).isPresent()) {
            ledger.save(new GenerationLedger(orgId, template.getId(), date, GenerationOutcome.CONFLICT, null));
            return GenerationOutcome.CONFLICT;
        }

        Session session = sessions.save(new Session(orgId, template.getCourseId(), template.getGroupId(),
                template.getTeacherId(), start, end, template.getBranchId(), template.getRoomId()));
        ledger.save(new GenerationLedger(orgId, template.getId(), date, GenerationOutcome.CREATED, session.getId()));
        // The generated session is an ordinary row: it emits the same SessionCreated event a manual one
        // does (ADR-007 — indistinguishable downstream).
        publisher.publishCreated(new SessionCreatedEvent(session.getId(), template.getCourseId(), courseName,
                template.getTeacherId(), start));
        return GenerationOutcome.CREATED;
    }
}
