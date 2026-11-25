package com.aulara.organization.dto.response;

import java.util.List;

/**
 * A single card in the public school directory (GET /api/public/schools). This is the <b>complete</b>
 * public whitelist for a listing: a centre's chosen public name, an optional city and country, its
 * tagline, the levels it teaches, its colour, its logo and cover image URLs, and its timezone.
 *
 * <p>Deliberately absent — and never to be added here: the numeric organization id (the public identity
 * is the {@code slug}), the lifecycle {@code status}, any billing/usage/subscription data, branch rows
 * (a row-secured tenant table), and of course any student/teacher/staff information. This record only ever
 * carries columns of the non-RLS {@code organizations} registry.
 */
public record PublicSchoolSummary(
        String slug,
        String name,
        String city,
        String timezone,
        String country,
        String tagline,
        List<String> levels,
        String theme,
        String brandColor,
        String logoUrl,
        String coverUrl,
        String accentColor
) {
}
