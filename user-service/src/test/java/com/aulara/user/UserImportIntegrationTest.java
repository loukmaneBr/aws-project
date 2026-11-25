package com.aulara.user;

import com.aulara.common.security.Role;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.user.domain.enums.ImportRowStatus;
import com.aulara.user.domain.enums.ImportStatus;
import com.aulara.user.dto.request.AdminCreateUserRequest;
import com.aulara.user.dto.response.ImportPreviewResponse;
import com.aulara.user.dto.response.ImportResultResponse;
import com.aulara.user.dto.response.ImportRowResult;
import com.aulara.user.repository.ImportJobRepository;
import com.aulara.user.repository.UserRepository;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Excel/CSV admin bulk-import (V15) on real PostgreSQL + Redis + RabbitMQ (Testcontainers). Proves
 * requirement 11 end-to-end: admin-only authorization, tenant isolation, structural/field/duplicate
 * validation, the preview→confirm flow, ONE-transaction atomic rollback, and clean rejection of
 * malicious/invalid files — with no password ever surfaced.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.bootstrap.admin.email=boss@aulara.test",
                "aulara.bootstrap.admin.password=boss-secret-1",
                "aulara.auth.default-org-fallback=true"
        })
@Testcontainers
class UserImportIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
    }

    @Autowired
    private Environment environment;
    @Autowired
    private UserRepository users;
    @Autowired
    private ImportJobRepository importJobs;

    private static final long ORG = 1L;

    // ------------------------------------------------------------------ happy path (CSV + XLSX)

    @Test
    void previewThenConfirmCreatesStaffFromCsv() {
        String csv = """
                name,email,role,phone,subjectArea
                Alice Adams,alice@school.test,TEACHER,0600000001,Mathematics
                Bob Baker,bob@school.test,STAFF,,
                """;
        ImportPreviewResponse preview = uploadForPreview(csv.getBytes(StandardCharsets.UTF_8), "staff.csv");
        assertThat(preview.status()).isEqualTo("PREVIEWED");
        assertThat(preview.counts().total()).isEqualTo(2);
        assertThat(preview.counts().valid()).isEqualTo(2);
        // Nothing is created at preview time.
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "alice@school.test")).isFalse();

        ImportResultResponse result = confirm(preview.jobId());
        assertThat(result.status()).isEqualTo("COMMITTED");
        assertThat(result.created()).isEqualTo(2);
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "alice@school.test")).isTrue();
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "bob@school.test")).isTrue();

        // History records the committed job for this org.
        assertThat(importJobs.findByIdAndOrganizationId(preview.jobId(), ORG).orElseThrow().getStatus())
                .isEqualTo(ImportStatus.COMMITTED);
    }

    @Test
    void xlsxFilesAreAlsoSupported() {
        byte[] xlsx = xlsx(new String[]{"name", "email", "role"},
                new String[]{"Xavier Excel", "xavier@school.test", "STAFF"});
        ImportPreviewResponse preview = uploadForPreview(xlsx, "staff.xlsx");
        assertThat(preview.counts().valid()).isEqualTo(1);
        assertThat(confirm(preview.jobId()).created()).isEqualTo(1);
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "xavier@school.test")).isTrue();
    }

    // ------------------------------------------------------------------ authorization

    @Test
    void nonAdminsCannotUploadOrConfirm() {
        byte[] csv = "name,email,role\nT,teach@x.test,TEACHER\n".getBytes(StandardCharsets.UTF_8);
        assertThat(uploadStatus(csv, "s.csv", "TEACHER", null)).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(uploadStatus(csv, "s.csv", "STAFF", null)).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(uploadStatus(csv, "s.csv", "PARENT", null)).isEqualTo(HttpStatus.FORBIDDEN);

        long jobId = uploadForPreview(csv, "s.csv").jobId(); // admin creates a preview
        assertThat(confirmStatus(jobId, "STAFF", null)).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // ------------------------------------------------------------------ tenant isolation

    @Test
    @Tag("tenant-isolation")
    void anotherTenantCannotSeeOrConfirmAnImport() {
        byte[] csv = "name,email,role\nOwned,owned@iso.test,STAFF\n".getBytes(StandardCharsets.UTF_8);
        long jobId = uploadForPreview(csv, "s.csv").jobId(); // owned by org #1

        // Org #2's admin, scoped by its own X-Org-Id, gets a 404 — never a 403, never the data.
        assertThat(getStatus(jobId, "ORG_ADMIN", "2")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(confirmStatus(jobId, "ORG_ADMIN", "2")).isEqualTo(HttpStatus.NOT_FOUND);
        // And nothing was created in the meantime.
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "owned@iso.test")).isFalse();
    }

    // ------------------------------------------------------------------ validation

    @Test
    void aMissingRequiredColumnRejectsTheWholeFile() {
        byte[] csv = "name,role\nAlice,TEACHER\n".getBytes(StandardCharsets.UTF_8); // no email column
        assertThat(uploadStatus(csv, "s.csv", "ORG_ADMIN", null)).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void badRowsAreFlaggedInvalidWithReasonsAndSkippedOnConfirm() {
        String csv = """
                name,email,role,subjectArea
                Good Teacher,good@val.test,TEACHER,Physics
                ,noname@val.test,STAFF,
                Bad Email,not-an-email,STAFF,
                Bad Role,badrole@val.test,PRINCIPAL,
                Staff With Subject,staffsub@val.test,STAFF,Chemistry
                """;
        ImportPreviewResponse preview = uploadForPreview(csv.getBytes(StandardCharsets.UTF_8), "s.csv");
        assertThat(preview.counts().valid()).isEqualTo(1);
        assertThat(preview.counts().invalid()).isEqualTo(4);
        for (ImportRowResult row : preview.rows()) {
            if (row.status() == ImportRowStatus.INVALID) {
                assertThat(row.errors()).isNotEmpty();
            }
        }
        // Confirm creates only the single valid row; the four invalid rows never reach the database.
        assertThat(confirm(preview.jobId()).created()).isEqualTo(1);
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "not-an-email")).isFalse();
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "staffsub@val.test")).isFalse();
    }

    // ------------------------------------------------------------------ duplicate handling

    @Test
    void duplicatesInFileAndAgainstTheTenantAreDetectedAndSkipped() {
        createStaff("Alice Existing", "alice@dup.test"); // already in the tenant
        String csv = """
                name,email,role
                Carol New,carol@dup.test,STAFF
                Alice Clash,alice@dup.test,TEACHER
                Bob Once,bob@dup.test,STAFF
                Bob Twice,bob@dup.test,STAFF
                """;
        ImportPreviewResponse preview = uploadForPreview(csv.getBytes(StandardCharsets.UTF_8), "s.csv");
        assertThat(preview.counts().valid()).isEqualTo(2);     // Carol + first Bob
        assertThat(preview.counts().duplicate()).isEqualTo(2); // Alice (DB) + second Bob (in-file)

        ImportResultResponse result = confirm(preview.jobId());
        assertThat(result.created()).isEqualTo(2);
        assertThat(result.skipped()).isEqualTo(2);
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "carol@dup.test")).isTrue();
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "bob@dup.test")).isTrue();
    }

    // ------------------------------------------------------------------ transaction rollback

    @Test
    void anUnexpectedFailureMidCommitRollsBackTheWholeImport() {
        String csv = """
                name,email,role
                Dave First,dave@rb.test,STAFF
                Erin Second,erin@rb.test,STAFF
                """;
        long jobId = uploadForPreview(csv.getBytes(StandardCharsets.UTF_8), "s.csv").jobId(); // 2 valid

        // Race: Erin's email is created between preview and confirm, so committing Erin will throw.
        createStaff("Erin Elsewhere", "erin@rb.test");

        assertThat(confirmStatus(jobId, "ORG_ADMIN", null)).isEqualTo(HttpStatus.BAD_REQUEST);
        // Dave was created earlier in the same transaction — and rolled back with it. No partial import.
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "dave@rb.test")).isFalse();
        // The job is recorded FAILED and its staged rows dropped.
        var job = importJobs.findByIdAndOrganizationId(jobId, ORG).orElseThrow();
        assertThat(job.getStatus()).isEqualTo(ImportStatus.FAILED);
        assertThat(job.getStagedRows()).isNull();
    }

    // ------------------------------------------------------------------ malicious / invalid files

    @Test
    void maliciousOrInvalidFilesAreRejectedWith400NotAServerError() {
        byte[] tiny = "name,email,role\nA,a@x.test,STAFF\n".getBytes(StandardCharsets.UTF_8);
        // Wrong extension / type.
        assertThat(uploadStatus(tiny, "payload.txt", "ORG_ADMIN", null)).isEqualTo(HttpStatus.BAD_REQUEST);
        // Random bytes claiming to be xlsx — must fail to parse cleanly, not 500.
        assertThat(uploadStatus("not a real workbook".getBytes(StandardCharsets.UTF_8), "evil.xlsx",
                "ORG_ADMIN", null)).isEqualTo(HttpStatus.BAD_REQUEST);
        // Empty file.
        assertThat(uploadStatus(new byte[0], "empty.csv", "ORG_ADMIN", null)).isEqualTo(HttpStatus.BAD_REQUEST);
        // Too many rows (over the 2000 cap).
        StringBuilder huge = new StringBuilder("name,email,role\n");
        for (int i = 0; i < 2100; i++) {
            huge.append("User").append(i).append(",user").append(i).append("@big.test,STAFF\n");
        }
        assertThat(uploadStatus(huge.toString().getBytes(StandardCharsets.UTF_8), "big.csv", "ORG_ADMIN", null))
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    // ------------------------------------------------------------------ no sensitive data leakage

    @Test
    void noPasswordOrSecretIsEverReturnedInThePreview() {
        byte[] csv = "name,email,role\nSensa Tive,sensa@x.test,STAFF\n".getBytes(StandardCharsets.UTF_8);
        String body = uploadRawBody(csv, "s.csv");
        assertThat(body).doesNotContain("password").doesNotContain("secret");
        // The staged/echoed row values carry no password field.
        ImportPreviewResponse preview = uploadForPreview(csv, "s2.csv");
        assertThat(preview.rows().get(0).values()).doesNotContainKey("password");
    }

    // ------------------------------------------------------------------ helpers

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private static ByteArrayResource named(byte[] content, String filename) {
        return new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
    }

    private MultiValueMap<String, Object> filePart(byte[] content, String filename) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", named(content, filename));
        return form;
    }

    // ------------------------------------------------------------------ parents and students (guardian linkage)

    @Test
    void parentsThenStudentsAreImportedAndMinorsAreLinkedToTheirGuardiansAtomically() {
        ImportPreviewResponse parents = uploadForPreview("PARENT", """
                name,email,phone
                Pia Parent,pia@fam.test,0600000011
                Paul Parent,paul@fam.test,
                ,noname@fam.test,
                Bad Mail,not-an-email,
                """, "parents.csv");
        assertThat(parents.type()).isEqualTo("PARENT");
        assertThat(parents.counts().valid()).isEqualTo(2);
        assertThat(parents.counts().invalid()).isEqualTo(2);
        assertThat(confirm(parents.jobId()).created()).isEqualTo(2);
        Long pia = users.findByOrganizationIdAndEmail(ORG, "pia@fam.test").orElseThrow().getId();
        Long paul = users.findByOrganizationIdAndEmail(ORG, "paul@fam.test").orElseThrow().getId();

        // Minors (no login) with one or two guardians, adults (a login), and every way a row can be wrong.
        ImportPreviewResponse students = uploadForPreview("STUDENT", """
                name,dateOfBirth,email,guardianEmail,guardianEmail2
                Mia Minor,2015-04-02,,pia@fam.test,paul@fam.test
                Ghost Child,2014-05-05,,nobody@fam.test,
                Login Kid,2016-01-01,kid@fam.test,pia@fam.test,
                No Mail Adult,1990-01-01,,,
                Ada Adult,1995-06-15,ada@fam.test,,
                Mia Minor,02/04/2015,,pia@fam.test,
                Orphan Kid,2016-02-02,,,
                Future Kid,2999-01-01,,pia@fam.test,
                """, "students.csv");
        assertThat(students.counts().valid()).isEqualTo(2);      // Mia, Ada
        assertThat(students.counts().invalid()).isEqualTo(5);    // unknown guardian, minor with login, adult without email, no guardian, future
        assertThat(students.counts().duplicate()).isEqualTo(1);  // the second Mia (same name and birth date, written day-first)
        assertThat(students.rows().stream().filter(r -> r.status() == ImportRowStatus.INVALID)
                .flatMap(r -> r.errors().stream()).toList())
                .anyMatch(e -> e.contains("nobody@fam.test") && e.contains("import the parents first"))
                .anyMatch(e -> e.contains("a minor has no login"))
                .anyMatch(e -> e.contains("adult learner needs an email"))
                .anyMatch(e -> e.contains("at least one guardianEmail"))
                .anyMatch(e -> e.contains("in the future"));

        assertThat(confirm(students.jobId()).created()).isEqualTo(2);
        var mia = users.findAll().stream().filter(u -> "Mia Minor".equals(u.getName())).toList();
        assertThat(mia).hasSize(1);
        assertThat(mia.get(0).getEmail()).isNull(); // a minor never gets a login
        assertThat(mia.get(0).getPassword()).isNull();
        assertThat(users.existsByOrganizationIdAndEmail(ORG, "ada@fam.test")).isTrue();

        String pauls = rest().get().uri("/api/users/" + paul + "/detail")
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);
        assertThat(pauls).contains("Mia Minor"); // the child shows under each guardian
        String pias = rest().get().uri("/api/users/" + pia + "/detail")
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);
        assertThat(pias).contains("Mia Minor");

        // Importing the same students again creates nothing twice.
        ImportPreviewResponse again = uploadForPreview("STUDENT", """
                name,dateOfBirth,email,guardianEmail
                Mia Minor,2015-04-02,,pia@fam.test
                Ada Adult,1995-06-15,ada@fam.test,
                """, "again.csv");
        assertThat(again.counts().valid()).isZero();
        assertThat(again.counts().duplicate()).isEqualTo(2);
    }

    @Test
    void aGuardianWhoIsGoneByConfirmRollsTheWholeStudentImportBack() {
        confirm(uploadForPreview("PARENT", "name,email\nGone Guardian,gone@fam.test\n", "p.csv").jobId());
        ImportPreviewResponse preview = uploadForPreview("STUDENT", """
                name,dateOfBirth,guardianEmail
                Left Behind,2016-03-03,gone@fam.test
                """, "s.csv");
        assertThat(preview.counts().valid()).isEqualTo(1);

        Long guardian = users.findByOrganizationIdAndEmail(ORG, "gone@fam.test").orElseThrow().getId();
        rest().delete().uri("/api/users/" + guardian)
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().toBodilessEntity();

        assertThat(confirmStatus(preview.jobId(), "ORG_ADMIN", null)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(users.findAll().stream().anyMatch(u -> "Left Behind".equals(u.getName()))).isFalse();
        assertThat(importJobs.findByIdAndOrganizationId(preview.jobId(), ORG).orElseThrow().getStatus())
                .isEqualTo(ImportStatus.FAILED);
    }

    private ImportPreviewResponse uploadForPreview(byte[] content, String filename) {
        return rest().post().uri("/api/users/imports")
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.MULTIPART_FORM_DATA).body(filePart(content, filename))
                .retrieve().body(ImportPreviewResponse.class);
    }

    private ImportPreviewResponse uploadForPreview(String type, String csv, String filename) {
        return rest().post().uri("/api/users/imports?type=" + type)
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(filePart(csv.getBytes(StandardCharsets.UTF_8), filename))
                .retrieve().body(ImportPreviewResponse.class);
    }

    private String uploadRawBody(byte[] content, String filename) {
        return rest().post().uri("/api/users/imports")
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.MULTIPART_FORM_DATA).body(filePart(content, filename))
                .retrieve().body(String.class);
    }

    private HttpStatusCode uploadStatus(byte[] content, String filename, String role, String orgId) {
        RestClient.RequestBodySpec spec = rest().post().uri("/api/users/imports")
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, role);
        if (orgId != null) {
            spec = spec.header(SecurityHeaders.ORG_ID, orgId);
        }
        return spec.contentType(MediaType.MULTIPART_FORM_DATA).body(filePart(content, filename))
                .exchange((req, res) -> res.getStatusCode());
    }

    private ImportResultResponse confirm(long jobId) {
        return rest().post().uri("/api/users/imports/" + jobId + "/confirm")
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(ImportResultResponse.class);
    }

    private HttpStatusCode confirmStatus(long jobId, String role, String orgId) {
        RestClient.RequestBodySpec spec = rest().post().uri("/api/users/imports/" + jobId + "/confirm")
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, role);
        if (orgId != null) {
            spec = spec.header(SecurityHeaders.ORG_ID, orgId);
        }
        return spec.exchange((req, res) -> res.getStatusCode());
    }

    private HttpStatusCode getStatus(long jobId, String role, String orgId) {
        RestClient.RequestHeadersSpec<?> spec = rest().get().uri("/api/users/imports/" + jobId)
                .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.USER_ROLE, role);
        if (orgId != null) {
            spec = spec.header(SecurityHeaders.ORG_ID, orgId);
        }
        return spec.exchange((req, res) -> res.getStatusCode());
    }

    private void createStaff(String name, String email) {
        rest().post().uri("/api/users")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AdminCreateUserRequest(name, email, "secret123", null, Role.STAFF,
                        null, null, null, null, null))
                .retrieve().toBodilessEntity();
    }

    private byte[] xlsx(String[] headers, String[]... rows) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("staff");
            var header = sheet.createRow(0);
            for (int c = 0; c < headers.length; c++) {
                header.createCell(c).setCellValue(headers[c]);
            }
            for (int r = 0; r < rows.length; r++) {
                var row = sheet.createRow(r + 1);
                for (int c = 0; c < rows[r].length; c++) {
                    row.createCell(c).setCellValue(rows[r][c]);
                }
            }
            workbook.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("could not build test xlsx", e);
        }
    }
}
