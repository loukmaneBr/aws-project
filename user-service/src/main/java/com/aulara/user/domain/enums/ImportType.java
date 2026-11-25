package com.aulara.user.domain.enums;

/**
 * What an uploaded file imports:
 * <ul>
 *   <li>{@code STAFF} — personnel with a login (roles TEACHER, STAFF, BRANCH_MANAGER);</li>
 *   <li>{@code PARENT} — guardians, each with a login;</li>
 *   <li>{@code STUDENT} — minors linked to guardians already in the school, and adult learners with a login.</li>
 * </ul>
 * A new type plugs in via a new validator without changing the upload/preview/confirm framework.
 */
public enum ImportType {
    STAFF,
    PARENT,
    STUDENT
}
