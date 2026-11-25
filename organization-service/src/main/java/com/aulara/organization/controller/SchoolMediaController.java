package com.aulara.organization.controller;

import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.Role;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.TenantContext;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.mapper.OrganizationMapper;
import com.aulara.organization.media.SchoolMediaService;
import com.aulara.organization.service.TenantOrganizationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * A school's own logo, cover image and gallery (Settings → Branding). Owner / admin only, always scoped to the
 * caller's own organization — the id comes from the tenant context, never from the request, so one school can
 * never touch another's images. Uploads are validated server-side (JPEG / PNG / WebP by magic number; logo ≤ 1 MB,
 * cover and gallery photos ≤ 5 MB) — see {@link SchoolMediaService}. Every endpoint returns the refreshed
 * {@link OrganizationResponse}, which carries the ABSOLUTE image URLs.
 */
@RestController
@RequestMapping("/api/organization")
public class SchoolMediaController {

    private final SchoolMediaService media;
    private final TenantOrganizationService tenants;

    public SchoolMediaController(SchoolMediaService media, TenantOrganizationService tenants) {
        this.media = media;
        this.tenants = tenants;
    }

    @PutMapping(value = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public OrganizationResponse replaceLogo(@RequestPart("file") MultipartFile file) {
        CurrentUser me = requireBrandingAdmin();
        return respond(media.replaceLogo(currentOrg(), file, me.userId()));
    }

    @DeleteMapping("/logo")
    public OrganizationResponse removeLogo() {
        CurrentUser me = requireBrandingAdmin();
        return respond(media.removeLogo(currentOrg(), me.userId()));
    }

    @PutMapping(value = "/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public OrganizationResponse replaceCover(@RequestPart("file") MultipartFile file) {
        CurrentUser me = requireBrandingAdmin();
        return respond(media.replaceCover(currentOrg(), file, me.userId()));
    }

    @DeleteMapping("/cover")
    public OrganizationResponse removeCover() {
        CurrentUser me = requireBrandingAdmin();
        return respond(media.removeCover(currentOrg(), me.userId()));
    }

    @PostMapping(value = "/gallery", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<OrganizationResponse> addPhoto(@RequestPart("file") MultipartFile file) {
        CurrentUser me = requireBrandingAdmin();
        return ResponseEntity.status(HttpStatus.CREATED).body(respond(media.addPhoto(currentOrg(), file, me.userId())));
    }

    @DeleteMapping("/gallery/{file}")
    public OrganizationResponse removePhoto(@PathVariable String file) {
        CurrentUser me = requireBrandingAdmin();
        return respond(media.removePhoto(currentOrg(), file, me.userId()));
    }

    private OrganizationResponse respond(Organization org) {
        return OrganizationMapper.toResponse(org, tenants.branchesOf(org.getId()));
    }

    /** Admin-level caller who is also allowed to edit branding (the owner always is). */
    private CurrentUser requireBrandingAdmin() {
        CurrentUser me = requireOrgAdmin();
        tenants.requireBrandingRight(currentOrg(), me.role() == Role.OWNER);
        return me;
    }

    private static CurrentUser requireOrgAdmin() {
        CurrentUser me = CurrentUserContext.require();
        if (!me.role().isAdminLevel()) {
            throw new ForbiddenException("Only the organization's owner or admin may manage its branding");
        }
        return me;
    }

    private static long currentOrg() {
        return TenantContext.require();
    }
}
