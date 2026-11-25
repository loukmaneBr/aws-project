package com.aulara.organization.service;

import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.BranchUpdatedEvent;
import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.domain.entity.Branch;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.dto.request.BranchRequest;
import com.aulara.organization.dto.request.UpdateOrganizationRequest;
import com.aulara.organization.messaging.RegistryEventPublisher;
import com.aulara.organization.repository.BranchRepository;
import com.aulara.organization.repository.OrganizationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.List;

/**
 * What a centre may change about itself (Phase 17, R1-B/C): its display name, its timezone, and its
 * branches. Everything here is scoped to the caller's own organization — the tenant surface can never
 * reach another centre, which is what separates it from the platform console.
 *
 * <p>Branch count is deliberately unlimited (decision D1): a centre with eleven locations is a good
 * customer, not a policy violation.
 */
@Service
public class TenantOrganizationService {

    private static final Logger log = LoggerFactory.getLogger(TenantOrganizationService.class);

    private final OrganizationRepository organizations;
    private final BranchRepository branches;
    private final RegistryEventPublisher events;

    public TenantOrganizationService(OrganizationRepository organizations, BranchRepository branches,
                                     RegistryEventPublisher events) {
        this.organizations = organizations;
        this.branches = branches;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Organization require(Long organizationId) {
        return organizations.findById(organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization", organizationId));
    }

    /**
     * Updates the centre's own settings. A timezone change is logged loudly and explicitly: it moves
     * every day boundary the schedule, attendance windows and nightly jobs are computed against, and
     * takes effect at the next day-window computation rather than retroactively.
     */
    /**
     * The tenant-facing update. Branding fields need the owner's permission for ORG_ADMINs
     * ({@code adminsMayEditBranding}); only the owner can change that switch itself. The platform calls
     * {@link #update} directly and is not subject to this.
     */
    @Transactional
    public Organization updateAs(Long organizationId, UpdateOrganizationRequest request, Long actorUserId,
                                 boolean callerIsOwner) {
        if (!callerIsOwner) {
            if (request.adminsMayEditBranding() != null) {
                throw new com.aulara.common.exception.ForbiddenException(
                        "Only the school owner decides whether admins may edit the branding");
            }
            if (touchesBranding(request)) {
                requireBrandingRight(organizationId, false);
            }
        }
        return update(organizationId, request, actorUserId);
    }

    /** Admins may edit branding only while the owner allows it; the owner always may. */
    @Transactional(readOnly = true)
    public void requireBrandingRight(Long organizationId, boolean callerIsOwner) {
        if (!callerIsOwner && !require(organizationId).isAdminsMayEditBranding()) {
            throw new com.aulara.common.exception.ForbiddenException(
                    "The school owner has not allowed admins to edit the branding");
        }
    }

    private static boolean touchesBranding(UpdateOrganizationRequest r) {
        return r.theme() != null || r.brandColor() != null || r.accentColor() != null || r.tagline() != null
                || r.highlights() != null || r.levels() != null;
    }

    @Transactional
    public Organization update(Long organizationId, UpdateOrganizationRequest request, Long actorUserId) {
        Organization org = require(organizationId);
        if (request.name() != null && !request.name().isBlank()) {
            org.rename(request.name().trim());
        }
        if (request.timezone() != null && !request.timezone().isBlank()) {
            String timezone = request.timezone().trim();
            validateTimezone(timezone);
            if (!timezone.equals(org.getTimezone())) {
                log.info("AUDIT organization {} timezone changed {} -> {} by user {} "
                                + "(effective at the next day-window computation)",
                        organizationId, org.getTimezone(), timezone, actorUserId);
                org.changeTimezone(timezone);
            }
        }
        // Public directory listing (V11). Opt-in is logged: turning a centre public is a deliberate,
        // audit-worthy act. For the text fields, null = leave unchanged, blank = clear.
        if (request.publicListed() != null && request.publicListed() != org.isPublicListed()) {
            log.info("AUDIT organization {} public listing {} by user {}",
                    organizationId, request.publicListed() ? "ENABLED" : "DISABLED", actorUserId);
            org.changePublicListed(request.publicListed());
        }
        if (request.publicCity() != null) {
            org.changePublicCity(request.publicCity().isBlank() ? null : request.publicCity().trim());
        }
        if (request.publicDescription() != null) {
            org.changePublicDescription(
                    request.publicDescription().isBlank() ? null : request.publicDescription().trim());
        }
        applyBranding(org, request);
        events.publishOrganizationUpdated(new OrganizationUpdatedEvent(
                org.getId(), org.getSlug(), org.getName(), org.getTimezone(), org.getStatus().name()));
        return org;
    }

    /** The only levels a school may declare. Kept identical to the labels the UI shows and filters by. */
    static final java.util.Set<String> LEVELS =
            java.util.Set.of("Kindergarten", "Primary", "Middle", "High", "Vocational");

    private static final java.util.regex.Pattern THEME = java.util.regex.Pattern.compile("^[a-z][a-z0-9-]{0,23}$");
    private static final java.util.regex.Pattern HEX_COLOUR = java.util.regex.Pattern.compile("^#[0-9A-Fa-f]{6}$");

    /**
     * Branding fields (V16). Same PATCH semantics as the public-directory text above: {@code null} = unchanged,
     * blank = clear. Everything is validated here, server-side — the UI's pickers are a convenience, not a gate.
     */
    private static void applyBranding(Organization org, UpdateOrganizationRequest request) {
        if (request.tagline() != null) {
            org.changeTagline(blankToNull(request.tagline()));
        }
        if (request.publicCountry() != null || request.publicAddress() != null || request.publicPhone() != null
                || request.publicEmail() != null || request.publicWebsite() != null) {
            // Each contact field is patched independently: an unnamed one keeps its current value.
            org.changeContact(
                    request.publicCountry() != null ? blankToNull(request.publicCountry()) : org.getPublicCountry(),
                    request.publicAddress() != null ? blankToNull(request.publicAddress()) : org.getPublicAddress(),
                    request.publicPhone() != null ? blankToNull(request.publicPhone()) : org.getPublicPhone(),
                    request.publicEmail() != null ? blankToNull(request.publicEmail()) : org.getPublicEmail(),
                    request.publicWebsite() != null ? validWebsite(request.publicWebsite()) : org.getPublicWebsite());
        }
        if (request.foundedYear() != null) {
            org.changeFoundedYear(request.foundedYear());
        }
        if (request.levels() != null) {
            org.changeLevels(normalisedLevels(request.levels()));
        }
        if (request.highlights() != null) {
            org.changeHighlights(request.highlights().stream().map(String::trim).filter(s -> !s.isEmpty()).toList());
        }
        if (request.theme() != null || request.brandColor() != null) {
            // Setting one clears the other: a school is either on a named preset or on a custom colour.
            String theme = request.theme() == null ? null : blankToNull(request.theme());
            String colour = request.brandColor() == null ? null : blankToNull(request.brandColor());
            if (theme != null && colour != null) {
                throw new BadRequestException("Choose either a theme preset or a custom brand colour, not both");
            }
            if (theme != null && !THEME.matcher(theme).matches()) {
                throw new BadRequestException("theme must be a lowercase preset name such as 'teal'");
            }
            if (colour != null && !HEX_COLOUR.matcher(colour).matches()) {
                throw new BadRequestException("brandColor must be a #rrggbb colour");
            }
            org.changeBrandColour(theme, colour == null ? null : colour.toLowerCase());
        }
        if (request.accentColor() != null) {
            String accent = blankToNull(request.accentColor());
            if (accent != null && !HEX_COLOUR.matcher(accent).matches()) {
                throw new BadRequestException("accentColor must be a #rrggbb colour");
            }
            org.changeAccentColour(accent == null ? null : accent.toLowerCase());
        }
        if (request.adminsMayEditBranding() != null) {
            org.changeAdminsMayEditBranding(request.adminsMayEditBranding());
        }
    }

    private static List<String> normalisedLevels(List<String> requested) {
        java.util.LinkedHashSet<String> levels = new java.util.LinkedHashSet<>();
        for (String raw : requested) {
            String match = LEVELS.stream().filter(level -> level.equalsIgnoreCase(raw == null ? "" : raw.trim()))
                    .findFirst()
                    .orElseThrow(() -> new BadRequestException(
                            "Unknown level '" + raw + "' — allowed: Kindergarten, Primary, Middle, High, Vocational"));
            levels.add(match);
        }
        return List.copyOf(levels);
    }

    private static String validWebsite(String website) {
        String value = blankToNull(website);
        if (value != null && !(value.startsWith("http://") || value.startsWith("https://") || !value.contains("://"))) {
            throw new BadRequestException("publicWebsite must be an http(s) address");
        }
        return value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    // ------------------------------------------------------------------ branches

    @Transactional(readOnly = true)
    public List<Branch> branchesOf(Long organizationId) {
        return branches.findByOrganizationId(organizationId);
    }

    @Transactional
    public Branch createBranch(Long organizationId, BranchRequest request) {
        require(organizationId);
        String name = request.name().trim();
        if (branches.existsByOrganizationIdAndName(organizationId, name)) {
            throw new ConflictException("A branch named '" + name + "' already exists");
        }
        Branch branch = branches.save(new Branch(organizationId, name, request.address()));
        events.publishBranchCreated(new BranchCreatedEvent(organizationId, branch.getId(), branch.getName()));
        log.info("organization {} created branch {} ({})", organizationId, branch.getId(), branch.getName());
        return branch;
    }

    @Transactional
    public Branch updateBranch(Long organizationId, Long branchId, BranchRequest request) {
        Branch branch = branches.findById(branchId)
                .filter(b -> b.getOrganizationId().equals(organizationId))
                .orElseThrow(() -> new ResourceNotFoundException("Branch", branchId));

        String name = request.name().trim();
        if (!name.equals(branch.getName())
                && branches.existsByOrganizationIdAndName(organizationId, name)) {
            throw new ConflictException("A branch named '" + name + "' already exists");
        }
        branch.rename(name);
        branch.changeAddress(request.address());
        branch.setActive(request.active() == null || request.active());
        events.publishBranchUpdated(new BranchUpdatedEvent(
                organizationId, branch.getId(), branch.getName(), branch.isActive()));
        log.info("organization {} updated branch {} (active={})", organizationId, branchId, branch.isActive());
        return branch;
    }

    private void validateTimezone(String timezone) {
        try {
            ZoneId.of(timezone);
        } catch (RuntimeException ex) {
            throw new BadRequestException("Unknown timezone: " + timezone);
        }
    }
}
