package com.aulara.session.service;

import com.aulara.common.security.TenantContext;
import com.aulara.session.client.DomainGateway;
import com.aulara.session.domain.entity.OrganizationRef;
import com.aulara.session.domain.entity.ScheduleTemplate;
import com.aulara.session.domain.enums.GenerationOutcome;
import com.aulara.session.dto.response.GenerationLedgerResponse;
import com.aulara.session.dto.response.GenerationRunSummary;
import com.aulara.session.repository.GenerationLedgerRepository;
import com.aulara.session.repository.OrganizationRefRepository;
import com.aulara.session.repository.ScheduleTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * The materialization engine (Phase 22, ADR-007). Turns weekly templates into ordinary session rows over
 * a configurable horizon, per organization, in the organization's own timezone. Idempotent (the ledger
 * is the memory), holiday-skipping and conflict-marking (reusing Phase 21), and isolated per org and per
 * occurrence — one org's or one occurrence's failure never aborts the rest of the run.
 */
@Service
public class GenerationService {

    private static final Logger log = LoggerFactory.getLogger(GenerationService.class);

    private final ScheduleTemplateRepository templates;
    private final SessionMaterializer materializer;
    private final GenerationLedgerRepository ledger;
    private final DomainGateway domain;
    private final OrgTime orgTime;
    private final OrganizationRefRepository organizations;
    private final int horizonDays;

    public GenerationService(ScheduleTemplateRepository templates, SessionMaterializer materializer,
                             GenerationLedgerRepository ledger, DomainGateway domain, OrgTime orgTime,
                             OrganizationRefRepository organizations,
                             @Value("${aulara.generation.horizon-days:21}") int horizonDays) {
        this.templates = templates;
        this.materializer = materializer;
        this.ledger = ledger;
        this.domain = domain;
        this.orgTime = orgTime;
        this.organizations = organizations;
        this.horizonDays = horizonDays;
    }

    /** The generation ledger for a template — the run-visibility view (created / skipped / conflicted). */
    @Transactional(readOnly = true)
    public List<GenerationLedgerResponse> ledgerFor(long orgId, Long templateId) {
        return ledger.findByOrganizationIdAndTemplateIdOrderByOccurrenceDateAsc(orgId, templateId).stream()
                .map(r -> new GenerationLedgerResponse(r.getId(), r.getTemplateId(), r.getOccurrenceDate(),
                        r.getOutcome(), r.getSessionId()))
                .toList();
    }

    /** Generate every organization's chunk; a failing org is logged and skipped, never blocking others. */
    public List<GenerationRunSummary> generateAll() {
        List<GenerationRunSummary> summaries = new ArrayList<>();
        for (OrganizationRef org : organizations.findAll()) {
            try {
                summaries.add(generateForOrg(org.getId()));
            } catch (RuntimeException ex) {
                log.warn("generation chunk failed for org {} — other orgs continue: {}", org.getId(), ex.toString());
            }
        }
        return summaries;
    }

    /**
     * Generate one org's horizon. The org's timezone defines "today" and the occurrence dates; the tenant
     * context is set so the emitted {@code SessionCreated} events carry the right organization.
     */
    public GenerationRunSummary generateForOrg(long orgId) {
        int created = 0;
        int skipped = 0;
        int conflicts = 0;
        // Save/restore rather than clear: the scheduled job has no prior context (falls back to clear),
        // but the template-edit path calls this mid-request and must keep the request's tenant context.
        Long prior = TenantContext.orgIdOrNull();
        TenantContext.set(orgId);
        try {
            LocalDate today = orgTime.now(orgId).toLocalDate();
            LocalDate horizon = today.plusDays(horizonDays);
            for (ScheduleTemplate template : templates.findByOrganizationIdAndActiveTrue(orgId)) {
                String courseName = resolveCourseName(template.getCourseId());
                if (courseName == null) {
                    continue; // course unresolvable right now — defer this template's occurrences to a later run
                }
                for (LocalDate date : occurrences(template, today, horizon)) {
                    try {
                        GenerationOutcome outcome = materializer.materialize(template, courseName, date, orgId);
                        if (outcome == GenerationOutcome.CREATED) {
                            created++;
                        } else if (outcome == GenerationOutcome.SKIPPED_HOLIDAY) {
                            skipped++;
                        } else if (outcome == GenerationOutcome.CONFLICT) {
                            conflicts++;
                        }
                    } catch (RuntimeException ex) {
                        // A raced ledger claim or a transient error on one occurrence: skip it, keep going.
                        log.warn("occurrence {} for template {} skipped: {}", date, template.getId(), ex.toString());
                    }
                }
            }
        } finally {
            if (prior != null) {
                TenantContext.set(prior);
            } else {
                TenantContext.clear();
            }
        }
        GenerationRunSummary summary = new GenerationRunSummary(orgId, created, skipped, conflicts);
        log.info("generation run: org={} created={} skipped_holiday={} conflicts={}",
                orgId, created, skipped, conflicts);
        return summary;
    }

    /**
     * The occurrence dates for a template within [from, to], clamped to the template's active window and
     * computed by weekday. Holidays are NOT removed here — the materializer records them as SKIPPED_HOLIDAY
     * so the run stays fully auditable.
     */
    List<LocalDate> occurrences(ScheduleTemplate template, LocalDate from, LocalDate to) {
        LocalDate start = template.getActiveFrom().isAfter(from) ? template.getActiveFrom() : from;
        LocalDate end = template.getActiveUntil() != null && template.getActiveUntil().isBefore(to)
                ? template.getActiveUntil() : to;
        List<LocalDate> dates = new ArrayList<>();
        if (start.isAfter(end)) {
            return dates;
        }
        LocalDate date = start.with(TemporalAdjusters.nextOrSame(template.getWeekday()));
        while (!date.isAfter(end)) {
            dates.add(date);
            date = date.plusWeeks(1);
        }
        return dates;
    }

    private String resolveCourseName(Long courseId) {
        try {
            return domain.requireCourse(courseId).name();
        } catch (RuntimeException ex) {
            log.warn("course {} unresolvable; deferring its templates this run: {}", courseId, ex.toString());
            return null;
        }
    }
}
