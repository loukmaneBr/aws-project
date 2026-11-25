package com.aulara.organization.dto.response;

import java.time.LocalDateTime;
import java.util.List;

public record OrganizationResponse(
        Long id,
        String slug,
        String name,
        String timezone,
        String status,
        List<BranchResponse> branches,
        LocalDateTime createdAt,
        // Public directory settings (V11) — the centre's own view of how it is (or isn't) listed
        // publicly, so its owner/admin can see and change them. This is the authenticated tenant/platform
        // response; the public directory has its own strict whitelist DTOs.
        boolean publicListed,
        String publicCity,
        String publicDescription,
        // Branding (V16) — the same fields the UpdateOrganizationRequest edits, plus the ABSOLUTE image URLs.
        String tagline,
        String publicCountry,
        String publicAddress,
        String publicPhone,
        String publicEmail,
        String publicWebsite,
        Integer foundedYear,
        List<String> levels,
        List<String> highlights,
        String theme,
        String brandColor,
        String logoUrl,
        String coverUrl,
        List<GalleryPhoto> gallery,
        // Secondary accent + who may edit branding (V17).
        String accentColor,
        boolean adminsMayEditBranding,
        // Platform-controlled directory state and signup review (V17) — visible to the school and to the platform.
        boolean directoryBlocked,
        String directoryBlockReason,
        boolean directoryFeatured,
        String signupReview,
        // When the owner asked to leave (null = never): the owner's screen shows a pending request and hides the button.
        LocalDateTime offboardRequestedAt
) {
}
