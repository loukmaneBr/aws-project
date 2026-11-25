package com.aulara.user.service.imports;

import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.Role;
import com.aulara.user.domain.entity.ImportJob;
import com.aulara.user.domain.entity.User;
import com.aulara.user.domain.enums.ImportRowStatus;
import com.aulara.user.domain.enums.ImportStatus;
import com.aulara.user.domain.enums.StudentType;
import com.aulara.user.dto.request.AdminCreateUserRequest;
import com.aulara.user.dto.response.ImportResultResponse;
import com.aulara.user.dto.response.ImportRowResult;
import com.aulara.user.repository.ImportJobRepository;
import com.aulara.user.repository.UserRepository;
import com.aulara.user.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Performs — or records the roll-back of — an import commit, each in its own transaction. Deliberately a
 * separate bean from {@link ImportService}: {@code commit} and {@code markFailed} must be invoked across
 * the Spring proxy for their {@code @Transactional} boundaries to take effect, and the orchestrator calls
 * {@code markFailed} only after {@code commit}'s transaction has already rolled back.
 *
 * <p>{@code commit} creates every VALID row through {@link UserService#createUser} — reusing its
 * validation, tenant scoping, email-uniqueness and profile creation — inside ONE transaction, so any
 * failure rolls the whole import back with no partial writes (requirement 8). No password is ever read
 * from the file: each account gets a generated, unguessable one, never logged or stored (requirement 10).
 */
@Service
public class ImportCommitter {

    private static final Logger log = LoggerFactory.getLogger(ImportCommitter.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ImportJobRepository jobs;
    private final UserService userService;
    private final UserRepository users;
    private final ObjectMapper objectMapper;
    private final AuditRecorder audit;

    public ImportCommitter(ImportJobRepository jobs, UserService userService, UserRepository users,
                           ObjectMapper objectMapper, AuditRecorder audit) {
        this.jobs = jobs;
        this.userService = userService;
        this.users = users;
        this.objectMapper = objectMapper;
        this.audit = audit;
    }

    @Transactional
    public ImportResultResponse commit(long jobId, long orgId) {
        ImportJob job = jobs.findByIdAndOrganizationId(jobId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("ImportJob", jobId));
        if (job.getStatus() != ImportStatus.PREVIEWED) {
            throw new ConflictException("Import " + jobId + " has already been processed");
        }
        int created = 0;
        for (ImportRowResult row : readStaged(job.getStagedRows())) {
            if (row.status() != ImportRowStatus.VALID) {
                continue;
            }
            userService.createUser(toRequest(orgId, row.values())); // joins THIS transaction
            created++;
        }
        job.markCommitted(created);
        int skipped = job.getInvalidRows() + job.getDuplicateRows();
        audit.record("import.committed", "ImportJob", job.getId(),
                "committed " + job.getType() + " import: created " + created + " of " + job.getValidRows()
                        + " valid rows");
        return new ImportResultResponse(job.getId(), ImportStatus.COMMITTED.name(), created, skipped,
                "Created " + created + " record(s); skipped " + skipped + " (invalid or duplicate).");
    }

    /** Records a rolled-back commit — but only while still PREVIEWED, so it never clobbers a success. */
    @Transactional
    public void markFailed(long jobId, long orgId, String reason) {
        jobs.findByIdAndOrganizationId(jobId, orgId)
                .filter(job -> job.getStatus() == ImportStatus.PREVIEWED)
                .ifPresent(job -> {
                    job.markFailed(reason);
                    audit.record("import.failed", "ImportJob", job.getId(), "import rolled back: " + reason);
                });
    }

    private AdminCreateUserRequest toRequest(long orgId, Map<String, String> values) {
        Role role = Role.valueOf(values.get("role"));
        String studentType = values.get("studentType");
        boolean minor = "MINOR".equals(studentType);
        return new AdminCreateUserRequest(
                values.get("name"),
                values.get("email"),
                minor ? null : generatePassword(), // a minor has no login: no email, no password
                values.get("phone"),
                role,
                studentType == null ? null : StudentType.valueOf(studentType),
                values.get("dateOfBirth") == null ? null : LocalDate.parse(values.get("dateOfBirth")),
                values.get("subjectArea"),
                minor ? guardianIds(orgId, values.get(PeopleImportValidator.VALUE_GUARDIANS)) : null,
                null);  // branchIds — the admin assigns campuses afterwards
    }

    /**
     * The guardians named in the file, looked up again now: a parent deactivated or removed since the preview fails the
     * row, which rolls the whole import back (all-or-nothing), instead of leaving a child with no guardian.
     */
    private List<Long> guardianIds(long orgId, String emails) {
        List<Long> ids = new ArrayList<>();
        for (String email : emails == null ? new String[0] : emails.split(",")) {
            ids.add(users.findByOrganizationIdAndEmail(orgId, email.trim())
                    .filter(user -> user.getRole() == Role.PARENT && user.isActive())
                    .map(User::getId)
                    .orElseThrow(() -> new IllegalStateException("a guardian is no longer available")));
        }
        return ids;
    }

    /**
     * A generated, unguessable password so imported staff have a valid credential without one ever
     * appearing in the file. They set their own via the existing self-service password recovery.
     */
    private static String generatePassword() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private List<ImportRowResult> readStaged(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, ImportRowResult.class));
        } catch (RuntimeException e) {
            // Staged rows are our own serialized data — a failure here is a bug, not user input. Log the
            // exception type only, never the payload (it holds PII); the commit fails and is marked so.
            log.error("could not deserialize staged import rows: {}", e.getClass().getSimpleName());
            throw new IllegalStateException("staged import data could not be read");
        }
    }
}
