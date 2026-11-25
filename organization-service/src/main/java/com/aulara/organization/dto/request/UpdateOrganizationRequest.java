package com.aulara.organization.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Tenant-editable organization settings (Phase 17, R1-C). Every field is optional — a PATCH changes only
 * what it names (a {@code null} field is left untouched). A timezone change is audited: it silently moves
 * every "today" boundary the centre's schedule is computed against.
 *
 * <p>The {@code public*} fields (V11) govern the centre's public directory listing. {@code publicListed}
 * is the opt-in switch (default off, so a centre is never listed by accident). For the text fields a
 * {@code null} means "leave unchanged" while a blank string means "clear", letting a centre remove its
 * public city or description.
 *
 * <p>Branding (V16): {@code tagline}, the public contact block, {@code foundedYear}, {@code levels},
 * {@code highlights} and the school's colour ({@code theme} = a named preset, {@code brandColor} = a custom
 * {@code #rrggbb}; setting one clears the other). For the lists, {@code null} = unchanged and an empty list =
 * clear. The images themselves are uploaded through their own multipart endpoints, never through this JSON.
 */
public record UpdateOrganizationRequest(
        @Size(max = 255) String name,
        @Size(max = 64) String timezone,
        Boolean publicListed,
        @Size(max = 120) String publicCity,
        @Size(max = 1000) String publicDescription,
        @Size(max = 255) String tagline,
        @Size(max = 120) String publicCountry,
        @Size(max = 255) String publicAddress,
        @Size(max = 60) String publicPhone,
        @Email @Size(max = 255) String publicEmail,
        @Size(max = 255) String publicWebsite,
        @Min(1800) @Max(2100) Integer foundedYear,
        @Size(max = 6) List<@Size(max = 40) String> levels,
        @Size(max = 8) List<@Size(max = 160) String> highlights,
        @Size(max = 24) String theme,
        @Size(max = 7) String brandColor,
        @Size(max = 7) String accentColor,
        Boolean adminsMayEditBranding
) {
}
