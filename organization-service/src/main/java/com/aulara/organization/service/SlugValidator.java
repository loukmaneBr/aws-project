package com.aulara.organization.service;

import com.aulara.common.exception.BadRequestException;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * Organization slugs are DNS-safe identifiers used for branded login (Phase 04): lowercase
 * letters/digits/hyphens, 3–50 chars, not starting or ending with a hyphen, and not a reserved
 * infrastructure name.
 */
@Component
public class SlugValidator {

    private static final Pattern PATTERN = Pattern.compile("^[a-z0-9]([a-z0-9-]{1,48}[a-z0-9])$");

    private static final Set<String> RESERVED = Set.of(
            "www", "api", "admin", "platform", "app", "mail", "static", "assets", "cdn",
            "status", "help", "support", "docs", "blog", "auth", "login", "signup");

    public void validate(String slug) {
        if (slug == null || !PATTERN.matcher(slug).matches()) {
            throw new BadRequestException(
                    "slug must be 3-50 characters of lowercase letters, digits or hyphens, "
                            + "and may not start or end with a hyphen");
        }
        if (RESERVED.contains(slug)) {
            throw new BadRequestException("slug '" + slug + "' is reserved");
        }
    }
}
