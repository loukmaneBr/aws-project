package com.aulara.organization.controller;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.dto.request.ApproveSignupRequest;
import com.aulara.organization.dto.request.ChangeSlugRequest;
import com.aulara.organization.dto.request.DirectoryControlRequest;
import com.aulara.organization.dto.request.ReasonRequest;
import com.aulara.organization.dto.request.UpdateOrganizationRequest;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.domain.enums.SignupReview;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.dto.response.PlatformConsoleDtos.AuditRow;
import com.aulara.organization.dto.response.PlatformConsoleDtos.GrowthPoint;
import com.aulara.organization.dto.response.PlatformConsoleDtos.Lifecycle;
import com.aulara.organization.dto.response.PlatformConsoleDtos.PageResponse;
import com.aulara.organization.dto.response.PlatformConsoleDtos.PlatformStats;
import com.aulara.organization.dto.response.PlatformConsoleDtos.SchoolOverview;
import com.aulara.organization.dto.response.PlatformConsoleDtos.SchoolRow;
import com.aulara.organization.dto.response.PlatformConsoleDtos.SignupRow;
import com.aulara.organization.dto.response.PlatformConsoleDtos.Usage;
import com.aulara.organization.mapper.OrganizationMapper;
import com.aulara.organization.media.SchoolMediaService;
import com.aulara.organization.service.PlatformSchoolService;
import com.aulara.organization.service.PlatformSignupService;
import com.aulara.organization.service.TenantOrganizationService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;

/**
 * The platform operator's console API (matrix rows PA-02 .. PA-23): find and inspect schools, edit their profile and
 * branding, control their slug and directory presence, review signups, and read platform statistics and the audit
 * trail. Everything is gated to PLATFORM_ADMIN by {@code PlatformAuthFilter}; every mutation is recorded by the
 * platform audit interceptor.
 */
@RestController
@RequestMapping("/api/platform")
public class PlatformConsoleController {

    private final PlatformSchoolService schools;
    private final PlatformSignupService signups;
    private final TenantOrganizationService tenants;
    private final SchoolMediaService media;

    public PlatformConsoleController(PlatformSchoolService schools, PlatformSignupService signups,
                                     TenantOrganizationService tenants, SchoolMediaService media) {
        this.schools = schools;
        this.signups = signups;
        this.tenants = tenants;
        this.media = media;
    }

    // ---------------------------------------------------------------------------------------------- schools

    @GetMapping("/organizations/search")
    public PageResponse<SchoolRow> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) OrganizationStatus status,
            @RequestParam(required = false) String band,
            @RequestParam(required = false) Boolean listed,
            @RequestParam(required = false) Boolean blocked,
            @RequestParam(required = false) SignupReview review,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return schools.search(q, status, band, listed, blocked, review, page, size, sort);
    }

    @GetMapping("/organizations/{id}/overview")
    public SchoolOverview overview(@PathVariable Long id) {
        return schools.overview(id);
    }

    @GetMapping("/organizations/{id}/usage")
    public Usage usage(@PathVariable Long id) {
        return schools.usage(id);
    }

    @GetMapping("/organizations/{id}/lifecycle")
    public Lifecycle lifecycle(@PathVariable Long id) {
        return schools.lifecycle(id);
    }

    /** Edit a school's name, timezone, public profile and branding on the owner's behalf (PA-04, PA-08). */
    @PatchMapping("/organizations/{id}")
    public OrganizationResponse update(@PathVariable Long id, @Valid @RequestBody UpdateOrganizationRequest request) {
        Organization org = tenants.update(id, request, 0L);
        return respond(org);
    }

    @PatchMapping("/organizations/{id}/slug")
    public OrganizationResponse changeSlug(@PathVariable Long id, @Valid @RequestBody ChangeSlugRequest request,
                                           @RequestHeader(value = SecurityHeaders.USER_ID, required = false) String actor) {
        return respond(schools.changeSlug(id, request.slug(), actor == null ? "platform" : actor));
    }

    @PatchMapping("/organizations/{id}/directory")
    public OrganizationResponse directory(@PathVariable Long id, @Valid @RequestBody DirectoryControlRequest request) {
        return respond(schools.controlDirectory(id, request.blocked(), request.reason(), request.featured()));
    }

    // ---------------------------------------------------------------------- media on the school's behalf

    @PutMapping(value = "/organizations/{id}/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public OrganizationResponse replaceLogo(@PathVariable Long id, @RequestPart("file") MultipartFile file) {
        return respond(media.replaceLogo(id, file, 0L));
    }

    @DeleteMapping("/organizations/{id}/logo")
    public OrganizationResponse removeLogo(@PathVariable Long id) {
        return respond(media.removeLogo(id, 0L));
    }

    @PutMapping(value = "/organizations/{id}/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public OrganizationResponse replaceCover(@PathVariable Long id, @RequestPart("file") MultipartFile file) {
        return respond(media.replaceCover(id, file, 0L));
    }

    @DeleteMapping("/organizations/{id}/cover")
    public OrganizationResponse removeCover(@PathVariable Long id) {
        return respond(media.removeCover(id, 0L));
    }

    @PostMapping(value = "/organizations/{id}/gallery", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<OrganizationResponse> addPhoto(@PathVariable Long id, @RequestPart("file") MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED).body(respond(media.addPhoto(id, file, 0L)));
    }

    @DeleteMapping("/organizations/{id}/gallery/{file}")
    public OrganizationResponse removePhoto(@PathVariable Long id, @PathVariable String file) {
        return respond(media.removePhoto(id, file, 0L));
    }

    // ---------------------------------------------------------------------------------------------- signups

    /** {@code state}: AWAITING_REVIEW (default), UNVERIFIED or ALL. */
    @GetMapping("/signups")
    public List<SignupRow> signupQueue(@RequestParam(required = false) String state) {
        return signups.queue(state);
    }

    @PostMapping("/signups/{id}/verify")
    public SignupRow verifySignup(@PathVariable Long id) {
        return signups.markVerified(id);
    }

    @PostMapping("/signups/{id}/approve")
    public SignupRow approveSignup(@PathVariable Long id, @Valid @RequestBody(required = false) ApproveSignupRequest request) {
        return signups.approve(id, request == null ? null : request.note());
    }

    @PostMapping("/signups/{id}/reject")
    public ResponseEntity<Void> rejectSignup(@PathVariable Long id, @Valid @RequestBody ReasonRequest request) {
        signups.reject(id, request.reason());
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------------------------ statistics and audit

    @GetMapping("/stats")
    public PlatformStats stats() {
        return schools.stats();
    }

    @GetMapping("/stats/growth")
    public List<GrowthPoint> growth(@RequestParam(defaultValue = "12") int months) {
        return schools.growth(months);
    }

    @GetMapping("/audit")
    public PageResponse<AuditRow> audit(
            @RequestParam(required = false) Long organizationId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return schools.audit(organizationId, action, from, to, page, size);
    }

    private OrganizationResponse respond(Organization org) {
        return OrganizationMapper.toResponse(org, tenants.branchesOf(org.getId()));
    }
}
