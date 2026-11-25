package com.aulara.organization.dto.response;

import java.util.List;

/**
 * The public profile of one school (GET /api/public/schools/{slug}) — what a visitor sees after tapping a
 * card in the directory. The summary's whitelist plus the centre's curated description, gallery and public
 * contact block ({@code address}/{@code phone}/{@code email}/{@code website} are the centre's own CURATED public
 * text on the registry row — not a branch record). See {@link PublicSchoolSummary} for the fields that are
 * deliberately excluded and why.
 */
public record PublicSchoolProfile(
        String slug,
        String name,
        String city,
        String timezone,
        String description,
        String country,
        String tagline,
        List<String> levels,
        String theme,
        String brandColor,
        String logoUrl,
        String coverUrl,
        List<String> gallery,
        String address,
        String phone,
        String email,
        String website,
        Integer foundedYear,
        List<String> highlights,
        String accentColor
) {
}
