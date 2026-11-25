package com.aulara.organization.domain.entity;

import com.aulara.organization.domain.enums.OrganizationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A tenant. {@code slug} is the stable, URL-safe identifier used for branded login (Phase 04);
 * {@code timezone} is the IANA zone every "today"/day-window computation resolves against
 * (consumed from Phase 07).
 */
@Entity
@Table(name = "organizations")
public class Organization {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String slug;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, length = 64)
    private String timezone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private OrganizationStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** Phase 26 offboarding: set by the OWNER's request; the platform confirm requires it (dual-control). */
    @Column(name = "offboard_requested_at")
    private LocalDateTime offboardRequestedAt;

    /** Stamped when the platform archives the org — the retention clock the purge job reads. */
    @Column(name = "archived_at")
    private LocalDateTime archivedAt;

    /**
     * Public school directory (V11). Opt-in visibility — a centre is invisible to the public directory
     * until it deliberately sets this true. {@code publicCity} and {@code publicDescription} are the
     * centre's curated public location and blurb, exposed only while {@code publicListed} is on.
     */
    @Column(name = "public_listed", nullable = false)
    private boolean publicListed;

    @Column(name = "public_city", length = 120)
    private String publicCity;

    @Column(name = "public_description", length = 1000)
    private String publicDescription;

    /**
     * School branding (V16): how the school presents itself publicly, on its branded login and in its dashboard.
     * Lives on this registry row for the same reason as the V11 columns above. Photos are stored as FILE NAMES only
     * ({@code logo_file}, {@code cover_file}, {@code gallery_files}); the bytes are on the media volume.
     */
    @Column(length = 255)
    private String tagline;

    @Column(name = "public_country", length = 120)
    private String publicCountry;

    @Column(name = "public_address", length = 255)
    private String publicAddress;

    @Column(name = "public_phone", length = 60)
    private String publicPhone;

    @Column(name = "public_email", length = 255)
    private String publicEmail;

    @Column(name = "public_website", length = 255)
    private String publicWebsite;

    @Column(name = "founded_year")
    private Integer foundedYear;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "levels", nullable = false, columnDefinition = "text[]")
    private List<String> levels = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "highlights", nullable = false, columnDefinition = "text[]")
    private List<String> highlights = new ArrayList<>();

    /** A named colour preset (e.g. "teal") or, if null, {@link #brandColor} / the platform default. */
    @Column(length = 24)
    private String theme;

    /** A custom {@code #rrggbb} primary colour. */
    @Column(name = "brand_color", length = 7)
    private String brandColor;

    @Column(name = "logo_file", length = 120)
    private String logoFile;

    @Column(name = "cover_file", length = 120)
    private String coverFile;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "gallery_files", nullable = false, columnDefinition = "text[]")
    private List<String> galleryFiles = new ArrayList<>();

    // ---- Platform console (V17) -----------------------------------------------------------------------------

    /** The platform forced this school out of the public directory — wins over the owner's own opt-in. */
    @Column(name = "directory_blocked", nullable = false)
    private boolean directoryBlocked;

    @Column(name = "directory_block_reason", length = 255)
    private String directoryBlockReason;

    @Column(name = "directory_featured", nullable = false)
    private boolean directoryFeatured;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "signup_review", nullable = false, length = 10)
    private com.aulara.organization.domain.enums.SignupReview signupReview =
            com.aulara.organization.domain.enums.SignupReview.NONE;

    @Column(name = "signup_email_verified_at")
    private LocalDateTime signupEmailVerifiedAt;

    @Column(name = "signup_reviewed_at")
    private LocalDateTime signupReviewedAt;

    @Column(name = "signup_review_note", length = 500)
    private String signupReviewNote;

    /** A second, secondary {@code #rrggbb} accent next to the primary brand colour. */
    @Column(name = "accent_color", length = 7)
    private String accentColor;

    /** The owner decides whether ORG_ADMINs may edit the school's branding (the owner always may). */
    @Column(name = "admins_may_edit_branding", nullable = false)
    private boolean adminsMayEditBranding = true;

    protected Organization() {
        // for JPA
    }

    public Organization(String slug, String name, String timezone, OrganizationStatus status) {
        this.slug = slug;
        this.name = name;
        this.timezone = timezone;
        this.status = status;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getSlug() {
        return slug;
    }

    public String getName() {
        return name;
    }

    public String getTimezone() {
        return timezone;
    }

    public OrganizationStatus getStatus() {
        return status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void rename(String name) {
        this.name = name;
        touch();
    }

    public void changeTimezone(String timezone) {
        this.timezone = timezone;
        touch();
    }

    public void changeStatus(OrganizationStatus status) {
        this.status = status;
        touch();
    }

    public LocalDateTime getOffboardRequestedAt() {
        return offboardRequestedAt;
    }

    public LocalDateTime getArchivedAt() {
        return archivedAt;
    }

    /** The OWNER asks to leave — recorded, but nothing is destroyed and the org stays live. */
    public void requestOffboarding() {
        this.offboardRequestedAt = LocalDateTime.now();
        touch();
    }

    /** The platform confirms — ARCHIVED (logins blocked instantly), the retention clock starts. */
    public void archive() {
        this.status = OrganizationStatus.ARCHIVED;
        this.archivedAt = LocalDateTime.now();
        touch();
    }

    public boolean isPublicListed() {
        return publicListed;
    }

    public String getPublicCity() {
        return publicCity;
    }

    public String getPublicDescription() {
        return publicDescription;
    }

    /** Opt into or out of the public school directory (V11). Default is out. */
    public void changePublicListed(boolean publicListed) {
        this.publicListed = publicListed;
        touch();
    }

    /** Set (non-null) or clear (null) the curated public city shown in the directory. */
    public void changePublicCity(String publicCity) {
        this.publicCity = publicCity;
        touch();
    }

    /** Set (non-null) or clear (null) the curated public description shown on the profile. */
    public void changePublicDescription(String publicDescription) {
        this.publicDescription = publicDescription;
        touch();
    }

    // ------------------------------------------------------------------ branding (V16)

    public String getTagline() {
        return tagline;
    }

    public String getPublicCountry() {
        return publicCountry;
    }

    public String getPublicAddress() {
        return publicAddress;
    }

    public String getPublicPhone() {
        return publicPhone;
    }

    public String getPublicEmail() {
        return publicEmail;
    }

    public String getPublicWebsite() {
        return publicWebsite;
    }

    public Integer getFoundedYear() {
        return foundedYear;
    }

    public List<String> getLevels() {
        return List.copyOf(levels);
    }

    public List<String> getHighlights() {
        return List.copyOf(highlights);
    }

    public String getTheme() {
        return theme;
    }

    public String getBrandColor() {
        return brandColor;
    }

    public String getLogoFile() {
        return logoFile;
    }

    public String getCoverFile() {
        return coverFile;
    }

    public List<String> getGalleryFiles() {
        return List.copyOf(galleryFiles);
    }

    /** A null argument clears the field; callers translate "unchanged" (null in a PATCH) before calling. */
    public void changeTagline(String tagline) {
        this.tagline = tagline;
        touch();
    }

    public void changeContact(String country, String address, String phone, String email, String website) {
        this.publicCountry = country;
        this.publicAddress = address;
        this.publicPhone = phone;
        this.publicEmail = email;
        this.publicWebsite = website;
        touch();
    }

    public void changeFoundedYear(Integer foundedYear) {
        this.foundedYear = foundedYear;
        touch();
    }

    public void changeLevels(List<String> levels) {
        this.levels = new ArrayList<>(levels);
        touch();
    }

    public void changeHighlights(List<String> highlights) {
        this.highlights = new ArrayList<>(highlights);
        touch();
    }

    /** The school's colour: a preset name, a custom hex, or (both null) the platform default. */
    public void changeBrandColour(String theme, String brandColor) {
        this.theme = theme;
        this.brandColor = brandColor;
        touch();
    }

    public void changeLogoFile(String logoFile) {
        this.logoFile = logoFile;
        touch();
    }

    public void changeCoverFile(String coverFile) {
        this.coverFile = coverFile;
        touch();
    }

    public void addGalleryFile(String file) {
        this.galleryFiles.add(file);
        touch();
    }

    public boolean removeGalleryFile(String file) {
        boolean removed = this.galleryFiles.remove(file);
        if (removed) {
            touch();
        }
        return removed;
    }

    // ---- Platform console (V17) -----------------------------------------------------------------------------

    /** Slug change (platform only): the old slug stops resolving; the registry event carries the new one. */
    public void changeSlug(String slug) {
        this.slug = slug;
        touch();
    }

    public boolean isDirectoryBlocked() {
        return directoryBlocked;
    }

    public String getDirectoryBlockReason() {
        return directoryBlockReason;
    }

    public boolean isDirectoryFeatured() {
        return directoryFeatured;
    }

    public void controlDirectory(boolean blocked, String reason, boolean featured) {
        this.directoryBlocked = blocked;
        this.directoryBlockReason = blocked ? reason : null;
        // A blocked school is never featured.
        this.directoryFeatured = featured && !blocked;
        touch();
    }

    public com.aulara.organization.domain.enums.SignupReview getSignupReview() {
        return signupReview;
    }

    public LocalDateTime getSignupEmailVerifiedAt() {
        return signupEmailVerifiedAt;
    }

    public LocalDateTime getSignupReviewedAt() {
        return signupReviewedAt;
    }

    public String getSignupReviewNote() {
        return signupReviewNote;
    }

    /** The owner's email is verified; with approval required the school now waits for a platform decision. */
    public void markEmailVerified(boolean awaitReview) {
        this.signupEmailVerifiedAt = LocalDateTime.now();
        if (awaitReview) {
            this.signupReview = com.aulara.organization.domain.enums.SignupReview.PENDING;
        }
        touch();
    }

    public void decideSignup(com.aulara.organization.domain.enums.SignupReview decision, String note) {
        this.signupReview = decision;
        this.signupReviewedAt = LocalDateTime.now();
        this.signupReviewNote = note;
        touch();
    }

    public String getAccentColor() {
        return accentColor;
    }

    public void changeAccentColour(String accentColor) {
        this.accentColor = accentColor;
        touch();
    }

    public boolean isAdminsMayEditBranding() {
        return adminsMayEditBranding;
    }

    public void changeAdminsMayEditBranding(boolean allowed) {
        this.adminsMayEditBranding = allowed;
        touch();
    }

    private void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
