package com.aulara.course;

import com.aulara.common.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * RLS independence proof (BUILD_PLAN_V3 Phase 29) with the flag ON. The kernel RlsDataSource sets
 * {@code app.current_org} per connection from {@link TenantContext}; the FORCEd policies (V9 migration)
 * do the rest. This asserts the second lock is <b>independent</b> of the app-layer filter: queries here
 * carry <em>no</em> {@code WHERE organization_id} clause (the app filter deliberately sabotaged), yet a
 * tenant only ever sees its own rows — and connection reuse under concurrency never leaks across orgs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "spring.rabbitmq.listener.simple.auto-startup=false",
                "aulara.rls.enabled=true"})
@Testcontainers
class RlsIsolationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine")
            .withInitScript("rls-init.sql"); // creates the non-superuser owner role `aulara_app`

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        // Connect as the NON-SUPERUSER owner so FORCE RLS applies (Flyway + app both use it).
        registry.add("spring.datasource.username", () -> "aulara_app");
        registry.add("spring.datasource.password", () -> "aulara_app");
    }

    @Autowired
    private DataSource dataSource; // the RLS-wrapping datasource
    private JdbcTemplate jdbc;

    private void insertCourse(long org) {
        jdbc.update("INSERT INTO courses (name, organization_id, status) "
                + "VALUES (?, ?, 'ACTIVE')", "c" + org, org);
    }

    private long countCourses() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM courses", Long.class);
        return n == null ? -1 : n;
    }

    @BeforeEach
    void seed() {
        TenantContext.clear(); // no tenant in context -> maintenance bypass -> may seed any org
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM enrollments");
        jdbc.update("DELETE FROM courses");
        insertCourse(1L);
        insertCourse(1L);                 // org 1 -> 2 courses
        insertCourse(2L);
        insertCourse(2L);
        insertCourse(2L);                 // org 2 -> 3 courses
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    @Tag("tenant-isolation")
    void rlsAloneScopesReadsEvenWithTheAppFilterSabotaged() {
        // Each query below is `SELECT count(*) FROM courses` — NO org predicate. RLS must still scope.
        TenantContext.set(1L);
        assertThat(countCourses()).as("org 1 sees only its own rows").isEqualTo(2);

        TenantContext.set(2L);
        assertThat(countCourses()).as("org 2 sees only its own rows").isEqualTo(3);

        TenantContext.clear();
        assertThat(countCourses()).as("a no-tenant (maintenance) borrow sees all").isEqualTo(5);
    }

    @Test
    @Tag("tenant-isolation")
    void rlsScopesWritesToo() {
        TenantContext.set(1L);
        // WITH CHECK: under org 1, a row tagged org 2 violates the policy and is rejected.
        assertThatThrownBy(() -> jdbc.update("INSERT INTO courses "
                + "(name, organization_id, status) "
                + "VALUES ('x', 2, 'ACTIVE')"))
                .isInstanceOf(DataAccessException.class);
        // A row tagged with the caller's own org is fine.
        insertCourse(1L);
        assertThat(countCourses()).as("org 1 now has 3, org 2's rows untouched").isEqualTo(3);
    }

    @Test
    void concurrentBorrowsNeverLeakAcrossOrgs() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < 240; i++) {
                long org = (i % 2 == 0) ? 1L : 2L;
                long expected = (org == 1L) ? 2L : 3L;
                futures.add(pool.submit(() -> {
                    TenantContext.set(org);
                    try {
                        long seen = countCourses();
                        return seen == expected ? null : ("org " + org + " saw " + seen + " (expected " + expected + ")");
                    } finally {
                        TenantContext.clear();
                    }
                }));
            }
            List<String> leaks = new ArrayList<>();
            for (Future<String> f : futures) {
                String r = f.get(30, TimeUnit.SECONDS);
                if (r != null) {
                    leaks.add(r);
                }
            }
            assertThat(leaks).as("no cross-org leak across pooled-connection reuse under concurrency").isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }
}
