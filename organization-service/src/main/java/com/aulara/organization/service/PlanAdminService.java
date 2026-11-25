package com.aulara.organization.service;

import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.domain.entity.PlanBand;
import com.aulara.organization.domain.entity.PlanBandChange;
import com.aulara.organization.dto.request.CreateBandRequest;
import com.aulara.organization.dto.request.EditBandRequest;
import com.aulara.organization.dto.response.PlanResponse;
import com.aulara.organization.repository.PlanBandChangeRepository;
import com.aulara.organization.repository.PlanBandRepository;
import com.aulara.organization.repository.SaasPlanRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Runtime management of the plan catalog (Phase F). The operator adjusts caps and pricing without a
 * deploy; a <b>cap</b> change is re-fanned-out to Phase 18's entitlement cache, a <b>price</b> change
 * takes effect at the next draft/renewal only (issued invoices snapshot their amount), and every change
 * is recorded in {@code plan_band_changes} for catalog history.
 */
@Service
public class PlanAdminService {

    private static final Logger log = LoggerFactory.getLogger(PlanAdminService.class);

    private final SaasPlanRepository plans;
    private final PlanBandRepository bands;
    private final PlanBandChangeRepository changes;
    private final SaasSubscriptionService subscriptions;

    public PlanAdminService(SaasPlanRepository plans, PlanBandRepository bands,
                            PlanBandChangeRepository changes, SaasSubscriptionService subscriptions) {
        this.plans = plans;
        this.bands = bands;
        this.changes = changes;
        this.subscriptions = subscriptions;
    }

    @Transactional(readOnly = true)
    public List<PlanResponse> catalog() {
        return plans.findAll().stream()
                .map(plan -> PlanResponse.of(plan, bands.findByPlanIdOrderBySortOrderAsc(plan.getId())))
                .toList();
    }

    @Transactional
    public PlanBand createBand(Long planId, CreateBandRequest request, String actor) {
        plans.findById(planId).orElseThrow(() -> new ResourceNotFoundException("SaasPlan", planId));
        bands.findByPlanIdAndCode(planId, request.code()).ifPresent(existing -> {
            throw new ConflictException("A band '" + request.code() + "' already exists on plan " + planId);
        });
        int sort = request.sortOrder() != null ? request.sortOrder() : 0;
        int teachers = request.maxActiveTeachers() != null
                ? request.maxActiveTeachers() : Math.max(5, request.maxActiveStudents() / 5);
        PlanBand band = bands.save(new PlanBand(planId, request.code(), request.maxActiveStudents(), teachers,
                request.monthlyPrice(), request.annualPrice(),
                request.currency().toUpperCase(Locale.ROOT), sort));
        record(band.getId(), "created", null, request.code(), actor);
        log.info("plan band {} created on plan {} (cap {}, {}/{} {}) by {}", band.getCode(), planId,
                band.getMaxActiveStudents(), band.getMonthlyPrice(), band.getAnnualPrice(),
                band.getCurrency(), actor);
        return band;
    }

    @Transactional
    public PlanBand editBand(Long bandId, EditBandRequest request, String actor) {
        PlanBand band = require(bandId);
        boolean capChanged = false;

        if (request.maxActiveStudents() != null
                && !request.maxActiveStudents().equals(band.getMaxActiveStudents())) {
            record(bandId, "max_active_students", band.getMaxActiveStudents(), request.maxActiveStudents(), actor);
            band.changeMaxActiveStudents(request.maxActiveStudents());
            capChanged = true;
        }
        if (request.maxActiveTeachers() != null
                && !request.maxActiveTeachers().equals(band.getMaxActiveTeachers())) {
            record(bandId, "max_active_teachers", band.getMaxActiveTeachers(), request.maxActiveTeachers(), actor);
            band.changeMaxActiveTeachers(request.maxActiveTeachers());
            capChanged = true; // the teacher limit rides the same entitlement event as the student cap
        }
        if (request.monthlyPrice() != null && band.getMonthlyPrice().compareTo(request.monthlyPrice()) != 0) {
            record(bandId, "monthly_price", band.getMonthlyPrice(), request.monthlyPrice(), actor);
            band.changeMonthlyPrice(request.monthlyPrice());
        }
        if (request.annualPrice() != null && band.getAnnualPrice().compareTo(request.annualPrice()) != 0) {
            record(bandId, "annual_price", band.getAnnualPrice(), request.annualPrice(), actor);
            band.changeAnnualPrice(request.annualPrice());
        }
        if (request.currency() != null && !request.currency().equalsIgnoreCase(band.getCurrency())) {
            String next = request.currency().toUpperCase(Locale.ROOT);
            record(bandId, "currency", band.getCurrency(), next, actor);
            band.changeCurrency(next);
        }
        if (request.sortOrder() != null && !request.sortOrder().equals(band.getSortOrder())) {
            record(bandId, "sort_order", band.getSortOrder(), request.sortOrder(), actor);
            band.changeSortOrder(request.sortOrder());
        }

        bands.save(band);
        if (capChanged) {
            int n = subscriptions.refanoutBand(bandId);
            log.info("plan band {} cap -> {}: re-fanned entitlement to {} subscriber(s)",
                    band.getCode(), band.getMaxActiveStudents(), n);
        }
        return band;
    }

    /** A band with live (non-cancelled) subscribers cannot be retired — move them first. */
    @Transactional
    public PlanBand retireBand(Long bandId, String actor) {
        PlanBand band = require(bandId);
        if (band.isDefault()) {
            throw new ConflictException("The default band cannot be retired; set another default first");
        }
        if (subscriptions.hasLiveSubscribers(bandId)) {
            throw new ConflictException("Band " + band.getCode()
                    + " still has active subscribers; move them to another band first");
        }
        if (band.isActive()) {
            band.retire();
            record(bandId, "active", "true", "false", actor);
            bands.save(band);
            log.info("plan band {} retired by {}", band.getCode(), actor);
        }
        return band;
    }

    /** Makes this band the one new trials land on; exactly one band is the default at a time. */
    @Transactional
    public PlanBand setDefault(Long bandId, String actor) {
        PlanBand band = require(bandId);
        if (!band.isActive()) {
            throw new ConflictException("A retired band cannot be the trial default");
        }
        bands.findByDefaultBandTrue().forEach(current -> {
            if (!current.getId().equals(bandId)) {
                current.setDefault(false);
                bands.save(current);
                record(current.getId(), "is_default", "true", "false", actor);
            }
        });
        if (!band.isDefault()) {
            band.setDefault(true);
            bands.save(band);
            record(bandId, "is_default", "false", "true", actor);
            log.info("plan band {} is now the trial default (by {})", band.getCode(), actor);
        }
        return band;
    }

    private void record(Long bandId, String field, Object oldValue, Object newValue, String actor) {
        changes.save(new PlanBandChange(bandId, field,
                oldValue != null ? String.valueOf(oldValue) : null,
                newValue != null ? String.valueOf(newValue) : null,
                actor == null || actor.isBlank() ? "platform" : actor));
    }

    private PlanBand require(Long bandId) {
        return bands.findById(bandId).orElseThrow(() -> new ResourceNotFoundException("PlanBand", bandId));
    }
}
