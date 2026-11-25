package com.aulara.user.service.imports;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.security.Role;
import com.aulara.user.domain.entity.User;
import com.aulara.user.domain.enums.ImportRowStatus;
import com.aulara.user.dto.response.ImportRowResult;
import com.aulara.user.repository.StudentProfileRepository;
import com.aulara.user.repository.UserRepository;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates the parsed rows of a PARENT or STUDENT import — the school's families.
 *
 * <ul>
 *   <li><b>PARENT</b>: {@code name}, {@code email} (their login), optional {@code phone}. An email already used in the
 *       school, or repeated in the file, is a DUPLICATE.</li>
 *   <li><b>STUDENT</b>: {@code name}, {@code dateOfBirth} (ISO {@code 2014-03-09} or {@code 09/03/2014}), and either
 *       an {@code email} (an <b>adult</b> learner, 18 or over, who signs in) or at least one {@code guardianEmail}
 *       (a <b>minor</b>, who has no login and is reached through a parent already in the school — import the parents
 *       first). The student type comes from the age; a minor with an email, an adult without one, or a guardian who is
 *       not an active parent of this school makes the row INVALID. A minor is a DUPLICATE when a student of the same
 *       name and birth date already exists (there is no email to compare).</li>
 * </ul>
 *
 * <p>Like the staff import: a missing required <b>column</b> rejects the file; a bad <b>value</b> marks only its row.
 */
@Component
public class PeopleImportValidator {

    static final int ADULT_AGE = 18;
    static final String VALUE_GUARDIANS = "guardianEmails";

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final DateTimeFormatter DAY_FIRST = DateTimeFormatter.ofPattern("d/M/uuuu");

    private final UserRepository users;
    private final StudentProfileRepository studentProfiles;

    public PeopleImportValidator(UserRepository users, StudentProfileRepository studentProfiles) {
        this.users = users;
        this.studentProfiles = studentProfiles;
    }

    public List<ImportRowResult> validateParents(long orgId, SpreadsheetReader.ParsedSheet sheet) {
        requireColumns(sheet.headers(), "name, email (optional: phone)", "name", "email");
        Set<String> seenEmails = new HashSet<>();
        List<ImportRowResult> results = new ArrayList<>();
        for (SpreadsheetReader.ParsedRow row : sheet.rows()) {
            Map<String, String> in = row.values();
            List<String> errors = new ArrayList<>();
            String name = clean(in.get("name"));
            String email = clean(in.get("email")).toLowerCase();
            String phone = clean(in.get("phone"));
            if (name.isBlank()) {
                errors.add("name is required");
            }
            if (email.isBlank()) {
                errors.add("email is required");
            } else if (!EMAIL.matcher(email).matches()) {
                errors.add("email is not a valid address");
            }
            Map<String, String> values = new LinkedHashMap<>();
            values.put("name", name);
            values.put("email", email);
            values.put("role", Role.PARENT.name());
            if (!phone.isBlank()) {
                values.put("phone", phone);
            }
            results.add(verdict(orgId, row.rowNumber(), values, errors, email, seenEmails));
        }
        return results;
    }

    public List<ImportRowResult> validateStudents(long orgId, SpreadsheetReader.ParsedSheet sheet) {
        requireColumns(sheet.headers(), "name, dateOfBirth, and either email (adult) or guardianEmail (minor) "
                + "(optional: phone, guardianEmail2)", "name", "dateofbirth");
        Set<String> seenEmails = new HashSet<>();
        Set<String> seenMinors = new HashSet<>();
        List<ImportRowResult> results = new ArrayList<>();
        for (SpreadsheetReader.ParsedRow row : sheet.rows()) {
            Map<String, String> in = row.values();
            List<String> errors = new ArrayList<>();
            String name = clean(in.get("name"));
            String email = clean(in.get("email")).toLowerCase();
            String phone = clean(in.get("phone"));
            LocalDate birthDate = parseDate(clean(in.get("dateofbirth")));
            Set<String> guardianEmails = new LinkedHashSet<>();
            for (String column : new String[] {"guardianemail", "guardianemail2"}) {
                String guardian = clean(in.get(column)).toLowerCase();
                if (!guardian.isBlank()) {
                    guardianEmails.add(guardian);
                }
            }

            if (name.isBlank()) {
                errors.add("name is required");
            }
            if (birthDate == null) {
                errors.add(clean(in.get("dateofbirth")).isBlank()
                        ? "dateOfBirth is required" : "dateOfBirth must look like 2014-03-09 or 09/03/2014");
            } else if (birthDate.isAfter(LocalDate.now())) {
                errors.add("dateOfBirth is in the future");
            }
            boolean adult = birthDate != null && Period.between(birthDate, LocalDate.now()).getYears() >= ADULT_AGE;
            if (birthDate != null) {
                if (adult) {
                    if (email.isBlank()) {
                        errors.add("an adult learner needs an email to sign in");
                    } else if (!EMAIL.matcher(email).matches()) {
                        errors.add("email is not a valid address");
                    }
                    if (!guardianEmails.isEmpty()) {
                        errors.add("an adult learner has no guardians");
                    }
                } else {
                    if (!email.isBlank()) {
                        errors.add("a minor has no login: leave email empty");
                    }
                    if (guardianEmails.isEmpty()) {
                        errors.add("a minor needs at least one guardianEmail");
                    }
                    for (String guardian : guardianEmails) {
                        if (!isActiveParent(orgId, guardian)) {
                            errors.add("guardian " + guardian + " is not an active parent of this school "
                                    + "(import the parents first)");
                        }
                    }
                }
            }

            Map<String, String> values = new LinkedHashMap<>();
            values.put("name", name);
            values.put("role", Role.STUDENT.name());
            if (birthDate != null) {
                values.put("dateOfBirth", birthDate.toString());
                values.put("studentType", adult ? "ADULT" : "MINOR");
            }
            if (!email.isBlank()) {
                values.put("email", email);
            }
            if (!phone.isBlank()) {
                values.put("phone", phone);
            }
            if (!guardianEmails.isEmpty()) {
                values.put(VALUE_GUARDIANS, String.join(",", guardianEmails));
            }

            if (!errors.isEmpty()) {
                results.add(new ImportRowResult(row.rowNumber(), ImportRowStatus.INVALID, values, errors));
            } else if (adult) {
                results.add(verdict(orgId, row.rowNumber(), values, errors, email, seenEmails));
            } else {
                String twin = name.toLowerCase() + "|" + birthDate;
                if (!seenMinors.add(twin)) {
                    results.add(duplicate(row.rowNumber(), values, "duplicate of an earlier row in this file"));
                } else if (studentProfiles.existsByNameAndBirthDate(orgId, name, birthDate)) {
                    results.add(duplicate(row.rowNumber(), values, "a student with this name and birth date already exists"));
                } else {
                    results.add(new ImportRowResult(row.rowNumber(), ImportRowStatus.VALID, values, List.of()));
                }
            }
        }
        return results;
    }

    private ImportRowResult verdict(long orgId, int rowNumber, Map<String, String> values, List<String> errors,
                                    String email, Set<String> seenEmails) {
        if (!errors.isEmpty()) {
            return new ImportRowResult(rowNumber, ImportRowStatus.INVALID, values, errors);
        }
        if (!seenEmails.add(email)) {
            return duplicate(rowNumber, values, "duplicate of an earlier row in this file");
        }
        if (users.existsByOrganizationIdAndEmail(orgId, email)) {
            return duplicate(rowNumber, values, "a user with this email already exists");
        }
        return new ImportRowResult(rowNumber, ImportRowStatus.VALID, values, List.of());
    }

    private ImportRowResult duplicate(int rowNumber, Map<String, String> values, String why) {
        return new ImportRowResult(rowNumber, ImportRowStatus.DUPLICATE, values, List.of(why));
    }

    private boolean isActiveParent(long orgId, String email) {
        return users.findByOrganizationIdAndEmail(orgId, email)
                .filter(user -> user.getRole() == Role.PARENT && user.isActive())
                .map(User::getId).isPresent();
    }

    private static void requireColumns(List<String> headers, String expected, String... required) {
        for (String column : required) {
            if (!headers.contains(column)) {
                throw new BadRequestException("Missing required column '" + column + "'. Expected: " + expected);
            }
        }
    }

    private static LocalDate parseDate(String text) {
        if (text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException iso) {
            try {
                return LocalDate.parse(text, DAY_FIRST);
            } catch (DateTimeParseException dayFirst) {
                return null;
            }
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
