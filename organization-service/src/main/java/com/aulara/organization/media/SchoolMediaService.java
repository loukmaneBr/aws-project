package com.aulara.organization.media;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.config.MediaProperties;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.exception.MediaTooLargeException;
import com.aulara.organization.repository.OrganizationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * A school's logo, cover and gallery photos: validation, storage and the link from the registry row.
 *
 * <p>What an upload must satisfy (server-side; the UI is a convenience, never the gate): a non-empty file, at most
 * 1 MB for a logo / 5 MB for a cover or gallery photo, and — by MAGIC NUMBER, not by declared type or file name — a
 * real JPEG, PNG or WebP. Everything is scoped to the caller's own organization: the id comes from the tenant
 * context, so a school can only ever change its own images.
 *
 * <p>Replacing or removing an image deletes the old file only AFTER the database change commits, so a failed
 * commit can never leave the row pointing at a file that is gone.
 */
@Service
public class SchoolMediaService {

    private static final Logger log = LoggerFactory.getLogger(SchoolMediaService.class);

    /** Media of a centre in one of these states is served publicly (it is the school's own public branding). */
    private static final Set<OrganizationStatus> SERVABLE =
            EnumSet.of(OrganizationStatus.ACTIVE, OrganizationStatus.TRIAL, OrganizationStatus.PAST_DUE);

    /** A resolved, servable file. */
    public record MediaFile(Path path, String contentType, long size) {
    }

    private enum Kind {
        LOGO("logo"), COVER("cover"), PHOTO("photo");

        final String prefix;

        Kind(String prefix) {
            this.prefix = prefix;
        }
    }

    private final OrganizationRepository organizations;
    private final SchoolMediaStorage storage;
    private final MediaProperties.Values properties;

    public SchoolMediaService(OrganizationRepository organizations, SchoolMediaStorage storage,
                              MediaProperties.Values properties) {
        this.organizations = organizations;
        this.storage = storage;
        this.properties = properties;
    }

    // ------------------------------------------------------------------ write (tenant admin)

    @Transactional
    public Organization replaceLogo(long organizationId, MultipartFile file, long actorUserId) {
        Organization org = require(organizationId);
        String previous = org.getLogoFile();
        String stored = accept(org.getSlug(), Kind.LOGO, file);
        org.changeLogoFile(stored);
        deleteAfterCommit(org.getSlug(), previous, stored);
        log.info("AUDIT organization {} logo replaced by user {}", organizationId, actorUserId);
        return org;
    }

    @Transactional
    public Organization replaceCover(long organizationId, MultipartFile file, long actorUserId) {
        Organization org = require(organizationId);
        String previous = org.getCoverFile();
        String stored = accept(org.getSlug(), Kind.COVER, file);
        org.changeCoverFile(stored);
        deleteAfterCommit(org.getSlug(), previous, stored);
        log.info("AUDIT organization {} cover replaced by user {}", organizationId, actorUserId);
        return org;
    }

    @Transactional
    public Organization removeLogo(long organizationId, long actorUserId) {
        Organization org = require(organizationId);
        String previous = org.getLogoFile();
        org.changeLogoFile(null);
        deleteAfterCommit(org.getSlug(), previous, null);
        log.info("AUDIT organization {} logo removed by user {}", organizationId, actorUserId);
        return org;
    }

    @Transactional
    public Organization removeCover(long organizationId, long actorUserId) {
        Organization org = require(organizationId);
        String previous = org.getCoverFile();
        org.changeCoverFile(null);
        deleteAfterCommit(org.getSlug(), previous, null);
        log.info("AUDIT organization {} cover removed by user {}", organizationId, actorUserId);
        return org;
    }

    @Transactional
    public Organization addPhoto(long organizationId, MultipartFile file, long actorUserId) {
        Organization org = require(organizationId);
        int max = properties.getMaxGalleryPhotos();
        if (org.getGalleryFiles().size() >= max) {
            throw new ConflictException("The gallery is full (" + max + " photos) — remove one first");
        }
        String stored = accept(org.getSlug(), Kind.PHOTO, file);
        if (!org.getGalleryFiles().contains(stored)) { // identical bytes uploaded twice: idempotent
            org.addGalleryFile(stored);
        }
        log.info("AUDIT organization {} gallery photo added by user {}", organizationId, actorUserId);
        return org;
    }

    @Transactional
    public Organization removePhoto(long organizationId, String file, long actorUserId) {
        Organization org = require(organizationId);
        if (!org.removeGalleryFile(file)) {
            throw new ResourceNotFoundException("Photo", file);
        }
        deleteAfterCommit(org.getSlug(), file, null);
        log.info("AUDIT organization {} gallery photo removed by user {}", organizationId, actorUserId);
        return org;
    }

    // ------------------------------------------------------------------ read (public)

    /**
     * The file to serve for {@code /api/public/media/schools/<slug>/<file>}, or empty. It is served only if the school
     * exists, is live, and the file is one it CURRENTLY references — a replaced or removed image is a 404 even if the
     * bytes are still on disk, and a guessed name never reaches the file system unvalidated.
     */
    @Transactional(readOnly = true)
    public Optional<MediaFile> open(String slug, String file) {
        return organizations.findBySlug(slug)
                .filter(org -> SERVABLE.contains(org.getStatus()) && !org.isDirectoryBlocked())
                .filter(org -> file.equals(org.getLogoFile()) || file.equals(org.getCoverFile())
                        || org.getGalleryFiles().contains(file))
                .flatMap(org -> storage.resolve(org.getSlug(), file))
                .flatMap(path -> ImageSniffer.contentTypeOfExtension(path.getFileName().toString())
                        .map(contentType -> new MediaFile(path, contentType, sizeOf(path))));
    }

    // ------------------------------------------------------------------ internals

    private Organization require(long organizationId) {
        return organizations.findById(organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization", organizationId));
    }

    /** Validates the upload and stores it, returning the generated file name. */
    private String accept(String slug, Kind kind, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("A non-empty image 'file' is required");
        }
        long limit = kind == Kind.LOGO ? properties.getMaxLogoBytes() : properties.getMaxPhotoBytes();
        if (file.getSize() > limit) {
            throw tooLarge(kind, limit);
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the uploaded image", e);
        }
        if (bytes.length > limit) {
            throw tooLarge(kind, limit);
        }
        ImageSniffer.Format format = ImageSniffer.detect(bytes)
                .orElseThrow(() -> new BadRequestException("Unsupported image — upload a JPEG, PNG or WebP file"));
        return storage.save(slug, kind.prefix, bytes, format.extension());
    }

    private static MediaTooLargeException tooLarge(Kind kind, long limit) {
        return new MediaTooLargeException("The " + kind.prefix + " image is larger than the "
                + (limit / (1024 * 1024)) + " MB limit");
    }

    /** Deletes {@code previous} once the surrounding transaction commits — never if it rolls back, never the new file. */
    private void deleteAfterCommit(String slug, String previous, String current) {
        if (previous == null || previous.equals(current)) {
            return;
        }
        Runnable delete = () -> storage.delete(slug, previous);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    delete.run();
                }
            });
        } else {
            delete.run();
        }
    }

    private static long sizeOf(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return -1;
        }
    }
}
