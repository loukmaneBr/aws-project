package com.aulara.organization.dto.response;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * A stable, explicit page envelope for the public directory — chosen over serializing Spring Data's
 * {@code Page} directly so the JSON contract the Flutter client depends on cannot drift with a Spring
 * upgrade. {@code page} is zero-based.
 */
public record PublicSchoolPage(
        List<PublicSchoolSummary> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static PublicSchoolPage of(Page<PublicSchoolSummary> page) {
        return new PublicSchoolPage(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
