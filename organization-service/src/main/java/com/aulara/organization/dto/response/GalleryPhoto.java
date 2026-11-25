package com.aulara.organization.dto.response;

/**
 * One gallery photo: its absolute {@code url} and the stored {@code file} name (the handle for
 * {@code DELETE /api/organization/gallery/{file}}).
 */
public record GalleryPhoto(String file, String url) {
}
