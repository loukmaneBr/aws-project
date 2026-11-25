package com.aulara.user.service.imports;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.security.Role;
import com.aulara.user.domain.enums.ImportRowStatus;
import com.aulara.user.dto.response.ImportRowResult;
import com.aulara.user.repository.UserRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates the parsed rows of a STAFF import — personnel with a login: roles TEACHER, STAFF,
 * BRANCH_MANAGER. A missing required <b>column</b> rejects the whole file (a structural error); a bad
 * <b>value</b> marks just that row INVALID; an email already used in the tenant, or repeated within the
 * file, marks the row DUPLICATE. Only VALID rows are eligible for the commit.
 *
 * <p>Email uniqueness is checked with {@link UserRepository#existsByOrganizationIdAndEmail} against the
 * caller's org — the same normalized (trim + lower-case) form the creation path uses — so isolation holds
 * and the preview matches what commit would do.
 */
@Component
public class StaffImportValidator {

    static final String COL_NAME = "name";
    static final String COL_EMAIL = "email";
    static final String COL_ROLE = "role";
    static final String COL_PHONE = "phone";
    static final String COL_SUBJECT = "subjectarea";

    private static final Set<Role> ALLOWED_ROLES = EnumSet.of(Role.TEACHER, Role.STAFF, Role.BRANCH_MANAGER);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final UserRepository users;

    public StaffImportValidator(UserRepository users) {
        this.users = users;
    }

    public List<ImportRowResult> validate(long orgId, SpreadsheetReader.ParsedSheet sheet) {
        requireColumns(sheet.headers(), COL_NAME, COL_EMAIL, COL_ROLE);
        Set<String> seenEmails = new HashSet<>();
        List<ImportRowResult> results = new ArrayList<>();
        for (SpreadsheetReader.ParsedRow row : sheet.rows()) {
            results.add(validateRow(orgId, row, seenEmails));
        }
        return results;
    }

    private void requireColumns(List<String> headers, String... required) {
        for (String column : required) {
            if (!headers.contains(column)) {
                throw new BadRequestException("Missing required column '" + column
                        + "'. Expected: name, email, role (optional: phone, subjectArea)");
            }
        }
    }

    private ImportRowResult validateRow(long orgId, SpreadsheetReader.ParsedRow row, Set<String> seenEmails) {
        Map<String, String> in = row.values();
        List<String> errors = new ArrayList<>();

        String name = trimOrEmpty(in.get(COL_NAME));
        String rawEmail = trimOrEmpty(in.get(COL_EMAIL));
        String email = rawEmail.toLowerCase();
        String roleText = trimOrEmpty(in.get(COL_ROLE));
        String phone = trimOrNull(in.get(COL_PHONE));
        String subjectArea = trimOrNull(in.get(COL_SUBJECT));

        if (name.isBlank()) {
            errors.add("name is required");
        }
        if (rawEmail.isBlank()) {
            errors.add("email is required");
        } else if (!EMAIL.matcher(rawEmail).matches()) {
            errors.add("email is not a valid address");
        }
        Role role = roleText.isBlank() ? null : parseRole(roleText);
        if (roleText.isBlank()) {
            errors.add("role is required");
        } else if (role == null) {
            errors.add("role must be one of TEACHER, STAFF, BRANCH_MANAGER");
        }
        if (subjectArea != null && role != Role.TEACHER) {
            errors.add("subjectArea applies only to TEACHER");
        }

        Map<String, String> values = new LinkedHashMap<>();
        values.put("name", name);
        values.put("email", email);
        values.put("role", role != null ? role.name() : roleText);
        if (phone != null) {
            values.put("phone", phone);
        }
        if (subjectArea != null) {
            values.put("subjectArea", subjectArea);
        }

        if (!errors.isEmpty()) {
            return new ImportRowResult(row.rowNumber(), ImportRowStatus.INVALID, values, errors);
        }
        if (!seenEmails.add(email)) {
            return duplicate(row.rowNumber(), values, "duplicate of an earlier row in this file");
        }
        if (users.existsByOrganizationIdAndEmail(orgId, email)) {
            return duplicate(row.rowNumber(), values, "a user with this email already exists");
        }
        return new ImportRowResult(row.rowNumber(), ImportRowStatus.VALID, values, List.of());
    }

    private ImportRowResult duplicate(int rowNumber, Map<String, String> values, String why) {
        return new ImportRowResult(rowNumber, ImportRowStatus.DUPLICATE, values, List.of(why));
    }

    private Role parseRole(String text) {
        try {
            Role role = Role.valueOf(text.trim().toUpperCase().replaceAll("[\\s-]", "_"));
            return ALLOWED_ROLES.contains(role) ? role : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String trimOrEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private static String trimOrNull(String value) {
        String trimmed = trimOrEmpty(value);
        return trimmed.isBlank() ? null : trimmed;
    }
}
