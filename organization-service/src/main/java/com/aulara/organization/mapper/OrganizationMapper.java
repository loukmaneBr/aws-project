package com.aulara.organization.mapper;

import com.aulara.organization.domain.entity.Branch;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.dto.response.BranchResponse;
import com.aulara.organization.dto.response.GalleryPhoto;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.dto.response.PublicSchoolProfile;
import com.aulara.organization.dto.response.PublicSchoolSummary;
import com.aulara.organization.media.MediaUrls;

import java.util.List;

public final class OrganizationMapper {

    private OrganizationMapper() {
    }

    public static OrganizationResponse toResponse(Organization org, List<Branch> branches) {
        String slug = org.getSlug();
        return new OrganizationResponse(
                org.getId(), slug, org.getName(), org.getTimezone(), org.getStatus().name(),
                branches.stream().map(OrganizationMapper::toBranch).toList(), org.getCreatedAt(),
                org.isPublicListed(), org.getPublicCity(), org.getPublicDescription(),
                org.getTagline(), org.getPublicCountry(), org.getPublicAddress(), org.getPublicPhone(),
                org.getPublicEmail(), org.getPublicWebsite(), org.getFoundedYear(), org.getLevels(),
                org.getHighlights(), org.getTheme(), org.getBrandColor(),
                MediaUrls.school(slug, org.getLogoFile()), MediaUrls.school(slug, org.getCoverFile()),
                org.getGalleryFiles().stream().map(file -> new GalleryPhoto(file, MediaUrls.school(slug, file))).toList(),
                org.getAccentColor(), org.isAdminsMayEditBranding(), org.isDirectoryBlocked(),
                org.getDirectoryBlockReason(), org.isDirectoryFeatured(), org.getSignupReview().name(),
                org.getOffboardRequestedAt());
    }

    public static BranchResponse toBranch(Branch branch) {
        return new BranchResponse(branch.getId(), branch.getName(), branch.getAddress(), branch.isActive());
    }

    /**
     * The public-directory whitelist. These two mappers are the ONLY thing that turns an Organization
     * into public JSON, and they read strictly registry columns — never the numeric id, status,
     * commercial data, or branches. Keeping the projection here, beside the internal one, makes the
     * difference between what is internal and what is public reviewable in one place.
     */
    public static PublicSchoolSummary toPublicSummary(Organization org) {
        String slug = org.getSlug();
        return new PublicSchoolSummary(slug, org.getName(), org.getPublicCity(), org.getTimezone(),
                org.getPublicCountry(), org.getTagline(), org.getLevels(), org.getTheme(), org.getBrandColor(),
                MediaUrls.school(slug, org.getLogoFile()), MediaUrls.school(slug, org.getCoverFile()),
                org.getAccentColor());
    }

    public static PublicSchoolProfile toPublicProfile(Organization org) {
        String slug = org.getSlug();
        return new PublicSchoolProfile(slug, org.getName(), org.getPublicCity(), org.getTimezone(),
                org.getPublicDescription(), org.getPublicCountry(), org.getTagline(), org.getLevels(),
                org.getTheme(), org.getBrandColor(), MediaUrls.school(slug, org.getLogoFile()),
                MediaUrls.school(slug, org.getCoverFile()), MediaUrls.school(slug, org.getGalleryFiles()),
                org.getPublicAddress(), org.getPublicPhone(), org.getPublicEmail(), org.getPublicWebsite(),
                org.getFoundedYear(), org.getHighlights(), org.getAccentColor());
    }
}
