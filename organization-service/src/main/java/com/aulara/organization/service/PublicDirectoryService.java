package com.aulara.organization.service;

import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.dto.response.PublicSchoolPage;
import com.aulara.organization.dto.response.PublicSchoolProfile;
import com.aulara.organization.dto.response.PublicSchoolSummary;
import com.aulara.organization.mapper.OrganizationMapper;
import com.aulara.organization.repository.OrganizationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.Set;

/**
 * The public, UNAUTHENTICATED read side of the tenant registry: the school directory the Flutter app
 * renders and the per-school profile it opens. This is the one surface in the platform served to callers
 * with no identity and no tenant in context, so its safety rests on two invariants it never breaks:
 *
 * <ol>
 *   <li><b>Opt-in only.</b> A centre appears only when it has turned {@code public_listed} on AND is in a
 *       publicly-listable lifecycle state ({@link #PUBLICLY_LISTABLE}). The default is private, so nothing
 *       is exposed by accident. A non-listed slug is reported as 404 — identical to a slug that does not
 *       exist — so the endpoint is not an oracle for the existence of private centres.</li>
 *   <li><b>Registry columns only.</b> Every read here touches only the non-row-secured {@code organizations}
 *       table and maps through the {@link PublicSchoolSummary}/{@link PublicSchoolProfile} whitelist. It
 *       never loads {@code branches} or any tenant-scoped row — which matters because a no-tenant request
 *       runs under the RLS maintenance bypass (app.current_org = 0) and would NOT be shielded by RLS.</li>
 * </ol>
 */
@Service
public class PublicDirectoryService {

    /**
     * The lifecycle states a listed centre is shown in: a live, operational, verified centre. Everything
     * else is withheld even when {@code public_listed} is on — PENDING_VERIFICATION (not real yet),
     * PAST_DUE / SUSPENDED (not in good standing), ARCHIVED (leaving/gone).
     */
    static final Set<OrganizationStatus> PUBLICLY_LISTABLE =
            EnumSet.of(OrganizationStatus.ACTIVE, OrganizationStatus.TRIAL);

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;

    private final OrganizationRepository organizations;

    public PublicDirectoryService(OrganizationRepository organizations) {
        this.organizations = organizations;
    }

    /**
     * A page of listed schools, optionally narrowed by a free-text query (matched against name or city)
     * and/or a city filter. Page size is clamped to {@link #MAX_PAGE_SIZE} so no caller can ask for the
     * whole registry in one request.
     */
    @Transactional(readOnly = true)
    public PublicSchoolPage directory(String q, String city, int page, int size) {
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        Pageable pageable = PageRequest.of(safePage, safeSize,
                Sort.by(Sort.Order.desc("directoryFeatured"), Sort.Order.asc("name"))); // featured first

        Page<PublicSchoolSummary> found = organizations
                .searchPublic(likePattern(q), likePattern(city), PUBLICLY_LISTABLE, pageable)
                .map(OrganizationMapper::toPublicSummary);
        return PublicSchoolPage.of(found);
    }

    /** A lowercased, wildcard-wrapped LIKE pattern; an absent/blank filter becomes match-all ("%"). */
    private static String likePattern(String value) {
        return value == null || value.isBlank() ? "%" : "%" + value.trim().toLowerCase() + "%";
    }

    /** One listed school's public profile, or 404 if the slug is unknown, private, or not listable. */
    @Transactional(readOnly = true)
    public PublicSchoolProfile profile(String slug) {
        return organizations
                .findBySlugAndPublicListedIsTrueAndDirectoryBlockedIsFalseAndStatusIn(blankToNull(slug), PUBLICLY_LISTABLE)
                .map(OrganizationMapper::toPublicProfile)
                .orElseThrow(() -> new ResourceNotFoundException("School", slug));
    }

    /**
     * Resolves a school for the LOGIN page, deliberately independent of directory listing: a school's own
     * members must always be able to find and sign in to it, even when the school has chosen to stay out of
     * the public marketing directory ({@code publicListed=false}) or the platform has blocked it from the
     * directory ({@code directoryBlocked}) — neither means "this school does not operate," only "do not
     * advertise it." Only a genuinely gone school (ARCHIVED) is withheld here; suspended/past-due schools
     * still resolve so their members see a specific reason at the actual login attempt, not a dead end
     * before they even reach the form. 404 if the slug is unknown or the school is archived — kept
     * indistinguishable from each other, the same anti-enumeration property as {@link #profile(String)}.
     */
    @Transactional(readOnly = true)
    public PublicSchoolSummary forLogin(String slug) {
        return organizations
                .findBySlug(blankToNull(slug))
                .filter(org -> org.getStatus() != OrganizationStatus.ARCHIVED)
                .map(OrganizationMapper::toPublicSummary)
                .orElseThrow(() -> new ResourceNotFoundException("School", slug));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
