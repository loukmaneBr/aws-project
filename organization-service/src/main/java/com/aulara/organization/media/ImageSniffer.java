package com.aulara.organization.media;

import java.util.Optional;

/**
 * Decides what an uploaded file REALLY is from its leading bytes. The client-declared content type and the file
 * name are attacker-controlled and are never trusted: only JPEG, PNG and WebP (by magic number) are accepted, and
 * the stored extension and the served {@code Content-Type} come from what is detected here.
 */
public final class ImageSniffer {

    /** A recognised, accepted image format. */
    public record Format(String extension, String contentType) {
    }

    private static final Format JPEG = new Format("jpg", "image/jpeg");
    private static final Format PNG = new Format("png", "image/png");
    private static final Format WEBP = new Format("webp", "image/webp");

    private ImageSniffer() {
    }

    public static Optional<Format> detect(byte[] bytes) {
        if (bytes == null || bytes.length < 12) {
            return Optional.empty();
        }
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return Optional.of(JPEG);
        }
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
            return Optional.of(PNG);
        }
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    /** The content type for an already-stored file, from its (server-generated) extension. */
    public static Optional<String> contentTypeOfExtension(String file) {
        if (file == null) {
            return Optional.empty();
        }
        if (file.endsWith(".jpg")) {
            return Optional.of(JPEG.contentType());
        }
        if (file.endsWith(".png")) {
            return Optional.of(PNG.contentType());
        }
        if (file.endsWith(".webp")) {
            return Optional.of(WEBP.contentType());
        }
        return Optional.empty();
    }
}
