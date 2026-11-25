package com.aulara.organization.media;

import com.aulara.organization.config.MediaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The media volume: {@code <dir>/schools/<slug>/<file>}. File names are generated here and are content-addressed
 * ({@code cover-3fa9c2d1.jpg}: kind + the first 8 hex chars of the SHA-256), so a URL is immutable — it can be
 * cached forever, and replacing a photo changes the URL. Slugs and file names are validated against strict
 * patterns before they ever touch the file system, so no caller-supplied string can escape the school's folder.
 */
@Component
public class SchoolMediaStorage {

    private static final Logger log = LoggerFactory.getLogger(SchoolMediaStorage.class);

    static final Pattern SLUG = Pattern.compile("^[a-z0-9]([a-z0-9-]{1,48}[a-z0-9])$");
    static final Pattern FILE = Pattern.compile("^(logo|cover|photo)-[0-9a-f]{8}\\.(jpg|png|webp)$");

    private final Path root;

    public SchoolMediaStorage(MediaProperties.Values properties) {
        this.root = properties.dirPath();
    }

    /** Stores {@code bytes} for the school and returns the generated file name. Idempotent per content. */
    public String save(String slug, String kind, byte[] bytes, String extension) {
        Path folder = folder(slug);
        String name = kind + "-" + shortHash(bytes) + "." + extension;
        try {
            Files.createDirectories(folder);
            Path target = folder.resolve(name);
            if (!Files.exists(target)) {
                Path temp = Files.createTempFile(folder, ".upload-", ".tmp");
                Files.write(temp, bytes);
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            return name;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store school media for " + slug, e);
        }
    }

    /** The stored file, if the names are well-formed and the file exists. Never resolves outside the school's folder. */
    public Optional<Path> resolve(String slug, String file) {
        if (!SLUG.matcher(String.valueOf(slug)).matches() || !FILE.matcher(String.valueOf(file)).matches()) {
            return Optional.empty();
        }
        Path path = folder(slug).resolve(file).normalize();
        if (!path.startsWith(folder(slug)) || !Files.isRegularFile(path)) {
            return Optional.empty();
        }
        return Optional.of(path);
    }

    /** Best-effort delete of one file; a leftover file is harmless (nothing references it), so this never throws. */
    public void delete(String slug, String file) {
        if (file == null) {
            return;
        }
        resolve(slug, file).ifPresent(path -> {
            try {
                Files.deleteIfExists(path);
            } catch (IOException e) {
                log.warn("Could not delete school media {}/{}: {}", slug, file, e.toString());
            }
        });
    }

    /** Removes a school's whole folder (offboarding purge: zero residue). Best-effort, logged. */
    public void deleteAll(String slug) {
        if (!SLUG.matcher(String.valueOf(slug)).matches()) {
            return;
        }
        try {
            FileSystemUtils.deleteRecursively(folder(slug));
        } catch (IOException e) {
            log.warn("Could not purge school media folder for {}: {}", slug, e.toString());
        }
    }

    /**
     * Moves a school's folder when its slug changes (platform action): media is stored, and served, under the slug.
     * Best-effort like every other storage operation here — a school with no media simply has no folder.
     *
     * @return true when a folder was moved (or there was nothing to move)
     */
    public boolean rename(String oldSlug, String newSlug) {
        if (!SLUG.matcher(String.valueOf(oldSlug)).matches() || !SLUG.matcher(String.valueOf(newSlug)).matches()) {
            return false;
        }
        Path from = folder(oldSlug);
        Path to = folder(newSlug);
        if (!java.nio.file.Files.isDirectory(from)) {
            return true;
        }
        try {
            java.nio.file.Files.move(from, to);
            return true;
        } catch (IOException e) {
            log.warn("Could not move school media folder {} -> {}: {}", oldSlug, newSlug, e.toString());
            return false;
        }
    }

    private Path folder(String slug) {
        return root.resolve("schools").resolve(slug).normalize();
    }

    private static String shortHash(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
