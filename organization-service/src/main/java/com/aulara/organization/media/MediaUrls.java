package com.aulara.organization.media;

import com.aulara.organization.config.MediaProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Builds the ABSOLUTE, browser-loadable URL of a school's stored image.
 *
 * <p>{@link com.aulara.organization.mapper.OrganizationMapper} is a static utility used from many call sites
 * (tenant, platform and public paths), so the configured public base URL is held statically here and set once at
 * startup — the mapper stays a pure function instead of growing an extra parameter through every caller.
 */
@Component
public class MediaUrls {

    private static volatile String baseUrl = "http://localhost:8080";

    public MediaUrls(MediaProperties.Values properties) {
        String configured = properties.getPublicBaseUrl();
        baseUrl = configured.endsWith("/") ? configured.substring(0, configured.length() - 1) : configured;
    }

    /** {@code <base>/api/public/media/schools/<slug>/<file>}, or {@code null} when there is no file. */
    public static String school(String slug, String file) {
        if (file == null || file.isBlank()) {
            return null;
        }
        return baseUrl + "/api/public/media/schools/" + slug + "/" + file;
    }

    public static List<String> school(String slug, List<String> files) {
        return files == null ? List.of() : files.stream().map(file -> school(slug, file)).toList();
    }
}
