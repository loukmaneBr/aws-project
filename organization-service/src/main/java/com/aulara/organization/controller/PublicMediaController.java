package com.aulara.organization.controller;

import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.media.SchoolMediaService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Serves a school's stored images to the world: {@code GET /api/public/media/schools/{slug}/{file}}. It sits under
 * {@code /api/public/**}, which the gateway admits without a token for GET, so plain {@code <img src>} works.
 *
 * <p>Branding images are public by nature (they appear on the school's public page and branded login). Only the
 * files a live school CURRENTLY references are served — anything else, including a private-looking or made-up
 * name, is an indistinguishable 404. File names are content-addressed, so a URL never changes meaning and is cached
 * for a year ({@code immutable}); replacing a photo yields a new URL.
 */
@RestController
@RequestMapping("/api/public/media")
public class PublicMediaController {

    private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();

    private final SchoolMediaService media;

    public PublicMediaController(SchoolMediaService media) {
        this.media = media;
    }

    @GetMapping("/schools/{slug}/{file:.+}")
    public ResponseEntity<Resource> school(@PathVariable String slug, @PathVariable String file,
                                           @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        SchoolMediaService.MediaFile found = media.open(slug, file)
                .orElseThrow(() -> new ResourceNotFoundException("Media", file));
        String etag = "\"" + file + "\"";
        if (etag.equals(ifNoneMatch)) {
            return ResponseEntity.status(304).eTag(etag).cacheControl(CACHE).build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(found.contentType()))
                .contentLength(found.size())
                .eTag(etag)
                .cacheControl(CACHE)
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(found.path()));
    }
}
