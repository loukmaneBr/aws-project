package com.aulara.organization.service;

import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.audit.PlatformAuditNotes;
import com.aulara.organization.client.UserDirectoryClient;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.entity.OrganizationSlugChange;
import com.aulara.organization.domain.entity.PlanBand;
import com.aulara.organization.domain.entity.PlatformAuditEntry;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.BillingInterval;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;
import com.aulara.organization.domain.enums.SignupReview;
import com.aulara.organization.dto.response.PlatformConsoleDtos.Alert;
import com.aulara.organization.dto.response.PlatformConsoleDtos.AuditRow;
import com.aulara.organization.dto.response.PlatformConsoleDtos.GrowthPoint;
import com.aulara.organization.dto.response.PlatformConsoleDtos.Lifecycle;
import com.aulara.organization.dto.response.PlatformConsoleDtos.OwnerInfo;
import com.aulara.organization.dto.response.PlatformConsoleDtos.PageResponse;
import com.aulara.organization.dto.response.PlatformConsoleDtos.PlatformStats;
import com.aulara.organization.dto.response.PlatformConsoleDtos.SchoolOverview;
import com.aulara.organization.dto.response.PlatformConsoleDtos.SchoolRow;
import com.aulara.organization.dto.response.PlatformConsoleDtos.SlugChangeRow;
import com.aulara.organization.dto.response.PlatformConsoleDtos.Usage;
import com.aulara.organization.dto.response.PlatformConsoleDtos.UserCounts;
import com.aulara.organization.dto.response.SaasSubscriptionResponse;
import com.aulara.organization.mapper.OrganizationMapper;
import com.aulara.organization.media.SchoolMediaStorage;
import com.aulara.organization.messaging.RegistryEventPublisher;
import com.aulara.organization.repository.BranchRepository;
import com.aulara.organization.repository.OrgUsageRepository;
import com.aulara.organization.repository.OrganizationRepository;
import com.aulara.organization.repository.OrganizationSlugChangeRepository;
import com.aulara.organization.repository.PlanBandRepository;
import com.aulara.organization.repository.PlatformAuditRepository;
import com.aulara.organization.repository.SaasSubscriptionRepository;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The platform operator's view of the schools (matrix rows PA-02, PA-05, PA-07, PA-15, PA-17..PA-23): searchable list,
 * one-screen overview, usage against limits, lifecycle, slug and directory control, dashboard statistics.
 * Cross-tenant by design and strictly read-mostly: it reads the registry and commercial tables plus head counts; it
 * never reads a tenant's records.
 */
@Service
public class PlatformSchoolService {

    private static final Logger log = LoggerFactory.getLogger(PlatformSchoolService.class);
    private static final Set<String> SORTABLE = Set.of("name", "slug", "createdAt", "status");

    private final OrganizationRepository organizations;
    private final BranchRepository branches;
    private final SaasSubscriptionRepository subscriptions;
    private final PlanBandRepository bands;
    private final OrgUsageRepository usage;
    private final OrganizationSlugChangeRepository slugChanges;
    private final PlatformAuditRepository audit;
    private final SlugValidator slugValidator;
    private final RegistryEventPublisher events;
    private final SchoolMediaStorage storage;
    private final UserDirectoryClient users;
    private final JdbcTemplate jdbc;
    private final int retentionDays;

    public PlatformSchoolService(OrganizationRepository organizations, BranchRepository branches,
                                 SaasSubscriptionRepository subscriptions, PlanBandRepository bands,
                                 OrgUsageRepository usage, OrganizationSlugChangeRepository slugChanges,
                                 PlatformAuditRepository audit, SlugValidator slugValidator,
                                 RegistryEventPublisher events, SchoolMediaStorage storage,
                                 UserDirectoryClient users, JdbcTemplate jdbc,
                                 @Value("${aulara.offboarding.retention-days:90}") int retentionDays) {
        this.organizations = organizations;
        this.branches = branches;
        this.subscriptions = subscriptions;
        this.bands = bands;
        this.usage = usage;
        this.slugChanges = slugChanges;
        this.audit = audit;
        this.slugValidator = slugValidator;
        this.events = events;
        this.storage = storage;
        this.users = users;
        this.jdbc = jdbc;
        this.retentionDays = retentionDays;
    }

    // ------------------------------------------------------------------------------------------------ list

    @Transactional(readOnly = true)
    public PageResponse<SchoolRow> search(String q, OrganizationStatus status, String band, Boolean listed,
                                          Boolean blocked, SignupReview review, int page, int size, String sort) {
        Specification<Organization> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), like),
                        cb.like(cb.lower(root.get("slug")), like),
                        cb.like(cb.lower(cb.coalesce(root.<String>get("publicCity"), "")), like)));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            } else {
                // Unverified signups are shells, not schools: they live in the signup queue.
                predicates.add(cb.notEqual(root.get("status"), OrganizationStatus.PENDING_VERIFICATION));
            }
            if (listed != null) {
                predicates.add(cb.equal(root.get("publicListed"), listed));
            }
            if (blocked != null) {
                predicates.add(cb.equal(root.get("directoryBlocked"), blocked));
            }
            if (review != null) {
                predicates.add(cb.equal(root.get("signupReview"), review));
            }
            if (band != null && !band.isBlank()) {
                List<Long> bandIds = bands.findAll().stream()
                        .filter(b -> b.getCode().equalsIgnoreCase(band.trim())).map(PlanBand::getId).toList();
                if (bandIds.isEmpty()) {
                    predicates.add(cb.disjunction());
                } else {
                    Subquery<Long> sub = query.subquery(Long.class);
                    Root<SaasSubscription> s = sub.from(SaasSubscription.class);
                    sub.select(s.get("organizationId")).where(
                            cb.equal(s.get("organizationId"), root.get("id")), s.get("bandId").in(bandIds));
                    predicates.add(cb.exists(sub));
                }
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        int safeSize = size <= 0 ? 20 : Math.min(size, 100);
        var found = organizations.findAll(spec, PageRequest.of(Math.max(page, 0), safeSize, sortOf(sort)));

        List<Long> ids = found.getContent().stream().map(Organization::getId).toList();
        Map<Long, SaasSubscription> subs = subscriptions.findByOrganizationIdIn(ids).stream()
                .collect(Collectors.toMap(SaasSubscription::getOrganizationId, Function.identity(), (a, b) -> a));
        Map<Long, PlanBand> bandById = bands.findAllById(
                subs.values().stream().map(SaasSubscription::getBandId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(PlanBand::getId, Function.identity()));
        Map<Long, Integer> studentsUsed = new LinkedHashMap<>();
        usage.findAllById(ids).forEach(u -> studentsUsed.put(u.getOrganizationId(), u.getActiveStudents()));
        Map<Long, UserCounts> counts = users.countsByOrganization();

        return PageResponse.of(found.map(org -> row(org, subs.get(org.getId()), bandById, studentsUsed, counts)));
    }

    private static SchoolRow row(Organization org, SaasSubscription sub, Map<Long, PlanBand> bandById,
                                 Map<Long, Integer> studentsUsed, Map<Long, UserCounts> counts) {
        PlanBand band = sub == null ? null : bandById.get(sub.getBandId());
        UserCounts c = counts.get(org.getId());
        return new SchoolRow(org.getId(), org.getSlug(), org.getName(), org.getTimezone(), org.getStatus().name(),
                org.getPublicCity(), org.getPublicCountry(), org.isPublicListed(), org.isDirectoryBlocked(),
                org.isDirectoryFeatured(), org.getSignupReview().name(),
                band == null ? null : band.getCode(),
                sub == null ? null : sub.getStatus().name(),
                sub == null ? null : sub.getBillingInterval().name(),
                sub == null ? null : sub.getTrialEndsAt(),
                studentsUsed.getOrDefault(org.getId(), 0),
                band == null ? null : band.getMaxActiveStudents(),
                band == null ? null : band.getMaxActiveTeachers(),
                c == null ? null : c.teachers(), c == null ? null : c.users(), org.getCreatedAt());
    }

    private static Sort sortOf(String sort) {
        String field = "createdAt";
        Sort.Direction direction = Sort.Direction.DESC; // newest first by default
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String requested = parts[0].trim();
            if (SORTABLE.contains(requested)) {
                field = requested;
                if (parts.length > 1) {
                    direction = "desc".equalsIgnoreCase(parts[1].trim()) ? Sort.Direction.DESC : Sort.Direction.ASC;
                } else {
                    direction = "createdAt".equals(requested) ? Sort.Direction.DESC : Sort.Direction.ASC;
                }
            }
        }
        return Sort.by(direction, field).and(Sort.by(Sort.Direction.ASC, "id"));
    }

    // -------------------------------------------------------------------------------------------- one school

    @Transactional(readOnly = true)
    public SchoolOverview overview(Long id) {
        Organization org = require(id);
        SaasSubscription sub = subscriptions.findByOrganizationId(id).orElse(null);
        PlanBand band = sub == null ? null : bands.findById(sub.getBandId()).orElse(null);
        List<SlugChangeRow> history = slugChanges.findByOrganizationIdOrderByChangedAtDesc(id).stream()
                .map(c -> new SlugChangeRow(c.getOldSlug(), c.getNewSlug(), c.getChangedAt(), c.getChangedBy())).toList();
        List<AuditRow> recent = audit.findAll(
                (root, query, cb) -> cb.equal(root.get("targetOrganizationId"), id),
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "occurredAt"))).map(PlatformSchoolService::auditRow)
                .getContent();
        return new SchoolOverview(
                OrganizationMapper.toResponse(org, branches.findByOrganizationId(id)),
                sub == null ? null : SaasSubscriptionResponse.of(sub, band),
                usageOf(org, sub, band),
                users.ownerOf(id).orElse(null),
                lifecycleOf(org, sub),
                history, recent);
    }

    @Transactional(readOnly = true)
    public Usage usage(Long id) {
        Organization org = require(id);
        SaasSubscription sub = subscriptions.findByOrganizationId(id).orElse(null);
        return usageOf(org, sub, sub == null ? null : bands.findById(sub.getBandId()).orElse(null));
    }

    private Usage usageOf(Organization org, SaasSubscription sub, PlanBand band) {
        UserCounts counts = users.countsByOrganization().get(org.getId());
        int students = usage.findById(org.getId()).map(u -> u.getActiveStudents()).orElse(0);
        return new Usage(band == null ? null : band.getCode(), students,
                band == null ? null : band.getMaxActiveStudents(),
                counts == null ? null : counts.teachers(), band == null ? null : band.getMaxActiveTeachers(),
                counts == null ? null : counts.users(), counts == null ? null : counts.parents(),
                counts == null ? null : counts.staff());
    }

    @Transactional(readOnly = true)
    public Lifecycle lifecycle(Long id) {
        Organization org = require(id);
        return lifecycleOf(org, subscriptions.findByOrganizationId(id).orElse(null));
    }

    private Lifecycle lifecycleOf(Organization org, SaasSubscription sub) {
        return new Lifecycle(org.getStatus().name(), org.getCreatedAt(), org.getSignupReview().name(),
                org.getSignupEmailVerifiedAt(), org.getSignupReviewedAt(), org.getSignupReviewNote(),
                org.getOffboardRequestedAt(), org.getArchivedAt(),
                org.getArchivedAt() == null ? null : org.getArchivedAt().plusDays(retentionDays),
                sub == null ? null : sub.getStatus().name(), lastExportOf(org.getId()));
    }

    /**
     * When the school's owner last took their data out (the tenant export is audited as {@code organization.exported}).
     * Support wants it before a purge: "has this school taken its data?". Only a timestamp — never any of the data.
     */
    private LocalDateTime lastExportOf(Long organizationId) {
        java.sql.Timestamp at = jdbc.queryForObject(
                "SELECT max(at) FROM audit_log WHERE organization_id = ? AND action = 'organization.exported'",
                java.sql.Timestamp.class, organizationId);
        return at == null ? null : at.toLocalDateTime();
    }

    // ------------------------------------------------------------------------------------- slug + directory

    /**
     * Changes a school's slug (PA-05). The slug is the public identity and the login selector, so the change is
     * validated like a new school's, recorded, and replicated to every service through the registry event; the
     * media folder follows once the change has committed. The old slug stops resolving.
     */
    @Transactional
    public Organization changeSlug(Long id, String requested, String actor) {
        Organization org = require(id);
        if (org.getStatus() == OrganizationStatus.ARCHIVED) {
            throw new ConflictException("An archived school cannot be renamed");
        }
        String slug = requested == null ? "" : requested.trim().toLowerCase(Locale.ROOT);
        slugValidator.validate(slug);
        String old = org.getSlug();
        if (slug.equals(old)) {
            throw new BadRequestException("The school already uses the slug '" + slug + "'");
        }
        if (organizations.existsBySlug(slug)) {
            throw new ConflictException("slug already in use: " + slug);
        }
        org.changeSlug(slug);
        organizations.saveAndFlush(org);
        slugChanges.save(new OrganizationSlugChange(id, old, slug, actor));
        events.publishOrganizationUpdated(new OrganizationUpdatedEvent(
                org.getId(), org.getSlug(), org.getName(), org.getTimezone(), org.getStatus().name()));
        PlatformAuditNotes.note("slug " + old + " -> " + slug);
        afterCommit(() -> {
            if (!storage.rename(old, slug)) {
                log.warn("slug {} -> {}: media folder could not be moved; media of this school will 404 until fixed", old, slug);
            }
        });
        return org;
    }

    /**
     * List, hide or feature a school in the public directory (PA-20). The owner's own opt-in is never touched. A flag
     * left out ({@code null}) keeps its current value; hiding a school needs a reason, either given now or already on
     * record from an earlier block.
     */
    @Transactional
    public Organization controlDirectory(Long id, Boolean blockedRequest, String reasonRequest, Boolean featuredRequest) {
        Organization org = require(id);
        boolean blocked = blockedRequest != null ? blockedRequest : org.isDirectoryBlocked();
        boolean featured = featuredRequest != null ? featuredRequest : org.isDirectoryFeatured();
        String reason = reasonRequest != null && !reasonRequest.isBlank() ? reasonRequest.trim() : org.getDirectoryBlockReason();
        if (blocked && (reason == null || reason.isBlank())) {
            throw new BadRequestException("A reason is required to hide a school from the directory");
        }
        org.controlDirectory(blocked, blocked ? reason : null, featured);
        PlatformAuditNotes.note((blocked ? "directory BLOCKED: " + reason : "directory unblocked")
                + (org.isDirectoryFeatured() ? ", featured" : ""));
        return org;
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    // -------------------------------------------------------------------------------------------- dashboard

    @Transactional(readOnly = true)
    public PlatformStats stats() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        EnumMap<OrganizationStatus, Long> raw = new EnumMap<>(OrganizationStatus.class);
        for (Object[] row : organizations.countGroupedByStatus()) {
            raw.put((OrganizationStatus) row[0], (Long) row[1]);
        }
        for (OrganizationStatus s : OrganizationStatus.values()) {
            byStatus.put(s.name(), raw.getOrDefault(s, 0L));
        }
        long schools = raw.entrySet().stream()
                .filter(e -> e.getKey() != OrganizationStatus.PENDING_VERIFICATION).mapToLong(Map.Entry::getValue).sum();

        List<SaasSubscription> subs = subscriptions.findAll();
        Map<Long, PlanBand> bandById = bands.findAll().stream().collect(Collectors.toMap(PlanBand::getId, b -> b));
        Map<String, Long> byBand = new LinkedHashMap<>();
        BigDecimal mrr = BigDecimal.ZERO;
        for (SaasSubscription s : subs) {
            PlanBand band = bandById.get(s.getBandId());
            if (band == null) {
                continue;
            }
            byBand.merge(band.getCode(), 1L, Long::sum);
            if (s.getStatus() == SaasSubscriptionStatus.ACTIVE) {
                BigDecimal monthly = s.getBillingInterval() == BillingInterval.MONTHLY ? band.getMonthlyPrice()
                        : band.getAnnualPrice().divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP);
                mrr = mrr.add(monthly);
            }
        }
        String currency = bandById.values().stream().map(PlanBand::getCurrency).findFirst().orElse("DZD");
        Map<Long, UserCounts> counts = users.countsByOrganization();
        Long teachers = counts.isEmpty() ? null : counts.values().stream().mapToLong(UserCounts::teachers).sum();
        Long allUsers = counts.isEmpty() ? null : counts.values().stream().mapToLong(UserCounts::users).sum();

        return new PlatformStats(schools, byStatus, byBand,
                organizations.countBySignupReview(SignupReview.PENDING),
                organizations.countByStatusAndSignupReview(OrganizationStatus.PENDING_VERIFICATION, SignupReview.NONE),
                organizations.countOffboardingRequests(), usage.totalActiveStudents(), teachers, allUsers, mrr,
                currency, alerts(subs));
    }

    private List<Alert> alerts(List<SaasSubscription> subs) {
        List<Alert> alerts = new ArrayList<>();
        LocalDate today = LocalDate.now();
        Map<Long, Organization> orgs = organizations.findAll().stream()
                .collect(Collectors.toMap(Organization::getId, o -> o));
        for (SaasSubscription s : subs) {
            Organization org = orgs.get(s.getOrganizationId());
            if (org == null) {
                continue;
            }
            if (s.getStatus() == SaasSubscriptionStatus.TRIALING && s.getTrialEndsAt() != null
                    && !s.getTrialEndsAt().isAfter(today.plusDays(7))) {
                long days = java.time.temporal.ChronoUnit.DAYS.between(today, s.getTrialEndsAt());
                alerts.add(new Alert("TRIAL_ENDING", "warning", org.getId(), org.getSlug(),
                        days < 0 ? "Trial ended " + (-days) + " day(s) ago" : "Trial ends in " + days + " day(s)",
                        s.getTrialEndsAt()));
            }
            if (s.getStatus() == SaasSubscriptionStatus.PAST_DUE) {
                alerts.add(new Alert("PAST_DUE", "danger", org.getId(), org.getSlug(),
                        "Subscription is past due", s.getUpdatedAt().toLocalDate()));
            }
        }
        for (Organization org : orgs.values()) {
            if (org.getStatus() == OrganizationStatus.SUSPENDED) {
                alerts.add(new Alert("SUSPENDED", "info", org.getId(), org.getSlug(), "School is suspended",
                        org.getUpdatedAt().toLocalDate()));
            }
            if (org.getSignupReview() == SignupReview.PENDING) {
                alerts.add(new Alert("SIGNUP_REVIEW", "info", org.getId(), org.getSlug(),
                        "Signup waiting for review", org.getCreatedAt().toLocalDate()));
            }
            if (org.getOffboardRequestedAt() != null && org.getArchivedAt() == null) {
                alerts.add(new Alert("OFFBOARDING", "warning", org.getId(), org.getSlug(),
                        "Owner requested offboarding; confirm to archive", org.getOffboardRequestedAt().toLocalDate()));
            }
        }
        alerts.sort(java.util.Comparator.comparing((Alert a) -> "danger".equals(a.severity()) ? 0
                : "warning".equals(a.severity()) ? 1 : 2).thenComparing(Alert::since));
        return alerts.size() > 50 ? alerts.subList(0, 50) : alerts;
    }

    /** New and cumulative schools per month over the last {@code months} months (PA-18). Shells are not counted. */
    @Transactional(readOnly = true)
    public List<GrowthPoint> growth(int months) {
        int n = Math.max(1, Math.min(months, 36));
        return jdbc.query("""
                SELECT to_char(m, 'YYYY-MM') AS month,
                       (SELECT count(*) FROM organizations o
                         WHERE o.status <> 'PENDING_VERIFICATION' AND date_trunc('month', o.created_at) = m) AS created,
                       (SELECT count(*) FROM organizations o
                         WHERE o.status <> 'PENDING_VERIFICATION' AND o.created_at < m + interval '1 month') AS total
                FROM generate_series(date_trunc('month', now()) - (? - 1) * interval '1 month',
                                     date_trunc('month', now()), interval '1 month') AS m
                ORDER BY m
                """, (rs, i) -> new GrowthPoint(rs.getString("month"), rs.getLong("created"), rs.getLong("total")), n);
    }

    // ------------------------------------------------------------------------------------------------ audit

    @Transactional(readOnly = true)
    public PageResponse<AuditRow> audit(Long organizationId, String action, LocalDate from, LocalDate to, int page,
                                        int size) {
        Specification<PlatformAuditEntry> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (organizationId != null) {
                predicates.add(cb.equal(root.get("targetOrganizationId"), organizationId));
            }
            if (action != null && !action.isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("action")), "%" + action.trim().toLowerCase(Locale.ROOT) + "%"));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<LocalDateTime>get("occurredAt"), from.atStartOfDay()));
            }
            if (to != null) {
                predicates.add(cb.lessThan(root.<LocalDateTime>get("occurredAt"), to.plusDays(1).atStartOfDay()));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        int safeSize = size <= 0 ? 25 : Math.min(size, 100);
        return PageResponse.of(audit.findAll(spec,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "occurredAt", "id")))
                .map(PlatformSchoolService::auditRow));
    }

    static AuditRow auditRow(PlatformAuditEntry e) {
        return new AuditRow(e.getId(), e.getOccurredAt(), e.getActor(), e.getAction(), e.getOrganizationId(),
                e.getOrganizationSlug(), e.getSummary());
    }

    private Organization require(Long id) {
        return organizations.findById(id).orElseThrow(() -> new ResourceNotFoundException("Organization", id));
    }

    /** Owner details for callers that only need them (used by the signup queue). */
    public OwnerInfo ownerOf(Long id) {
        return users.ownerOf(id).orElse(null);
    }
}
