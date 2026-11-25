package com.aulara.organization.controller;

import com.aulara.organization.dto.response.PublicSchoolPage;
import com.aulara.organization.dto.response.PublicSchoolProfile;
import com.aulara.organization.dto.response.PublicSchoolSummary;
import com.aulara.organization.service.PublicDirectoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The public school directory — the only UNAUTHENTICATED surface on organization-service, consumed by the
 * Flutter app's public entry screen. The gateway opens {@code GET /api/public/**} without a token and
 * strips every client-supplied identity header, so nothing here reads a caller identity or a tenant
 * context; safety is enforced by {@link PublicDirectoryService} (opt-in only, registry columns only).
 *
 * <p>Keyed on {@code slug} — the centre's stable, URL-safe public identifier — never the internal numeric
 * id. Reads only; there is no public write path.
 */
@RestController
@RequestMapping("/api/public/schools")
public class PublicDirectoryController {

    private final PublicDirectoryService directory;

    public PublicDirectoryController(PublicDirectoryService directory) {
        this.directory = directory;
    }

    /**
     * Browse listed schools. {@code q} is a free-text search over name and city; {@code city} narrows by
     * city; {@code page} is zero-based and {@code size} is capped server-side. All parameters are optional.
     */
    @GetMapping
    public PublicSchoolPage list(@RequestParam(required = false) String q,
                                 @RequestParam(required = false) String city,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size) {
        return directory.directory(q, city, page, size);
    }

    /** One school's public profile, or 404 if the slug is unknown, private, or not currently listable. */
    @GetMapping("/{slug}")
    public PublicSchoolProfile profile(@PathVariable String slug) {
        return directory.profile(slug);
    }

    /**
     * Resolves any existing, non-archived school by slug for the login page — regardless of directory
     * opt-in or platform block, since a school's own members must always be able to find and sign in to it.
     * 404 if the slug is unknown or the school is archived.
     */
    @GetMapping("/{slug}/login")
    public PublicSchoolSummary forLogin(@PathVariable String slug) {
        return directory.forLogin(slug);
    }
}
