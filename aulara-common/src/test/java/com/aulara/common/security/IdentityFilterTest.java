package com.aulara.common.security;

import com.aulara.common.exception.ForbiddenException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class IdentityFilterTest {

    private final IdentityFilter filter = new IdentityFilter();

    @AfterEach
    void cleanup() {
        CurrentUserContext.clear();
        TenantContext.clear();
    }

    @Test
    void populatesIdentityInsideChainAndClearsAfter() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityHeaders.USER_ID, "7");
        request.addHeader(SecurityHeaders.USER_ROLE, "org_admin"); // case-insensitive on purpose

        CurrentUser[] seenInsideChain = new CurrentUser[1];
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                seenInsideChain[0] = CurrentUserContext.get();
            }
        };

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(seenInsideChain[0]).isNotNull();
        assertThat(seenInsideChain[0].userId()).isEqualTo(7L);
        assertThat(seenInsideChain[0].role()).isEqualTo(Role.ORG_ADMIN);
        assertThat(CurrentUserContext.get()).isNull(); // cleared in finally
    }

    @Test
    void noHeadersLeavesNoIdentity() throws Exception {
        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), new MockFilterChain());
        assertThat(CurrentUserContext.get()).isNull();
        assertThat(TenantContext.orgIdOrNull()).isNull();
    }

    @Test
    void populatesTenantContextFromOrgHeaderAndClearsAfter() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityHeaders.USER_ID, "7");
        request.addHeader(SecurityHeaders.USER_ROLE, "admin");
        request.addHeader(SecurityHeaders.ORG_ID, "42");

        Long[] seenInsideChain = new Long[1];
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                seenInsideChain[0] = TenantContext.orgIdOrNull();
            }
        };

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(seenInsideChain[0]).isEqualTo(42L);
        assertThat(TenantContext.orgIdOrNull()).isNull(); // cleared in finally
    }

    @Test
    void malformedOrgHeaderLeavesNoTenantContext() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityHeaders.ORG_ID, "not-a-number");

        Long[] seenInsideChain = new Long[]{-1L};
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                seenInsideChain[0] = TenantContext.orgIdOrNull();
            }
        };

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(seenInsideChain[0]).isNull();
    }

    @Test
    void requireRoleRejectsWrongRole() {
        CurrentUserContext.set(new CurrentUser(1L, Role.PARENT));
        Throwable thrown = catchThrowable(() -> CurrentUserContext.requireRole(Role.ORG_ADMIN));
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void requireRoleAcceptsMatchingRole() {
        CurrentUserContext.set(new CurrentUser(1L, Role.ORG_ADMIN));
        CurrentUserContext.requireRole(Role.ORG_ADMIN, Role.TEACHER); // no throw
        assertThat(CurrentUserContext.get().role()).isEqualTo(Role.ORG_ADMIN);
    }

    @Test
    void parsesBranchesHeaderIntoCurrentUser() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityHeaders.USER_ID, "9");
        request.addHeader(SecurityHeaders.USER_ROLE, "BRANCH_MANAGER");
        request.addHeader(SecurityHeaders.USER_BRANCHES, "7, 8 ,,x"); // blanks / garbage tolerated

        CurrentUser[] seen = new CurrentUser[1];
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                seen[0] = CurrentUserContext.get();
            }
        };
        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(seen[0].branches()).containsExactlyInAnyOrder(7L, 8L);
    }

    @Test
    void branchScopeIsEmptyForAdminAndPresentForStaff() {
        CurrentUserContext.set(new CurrentUser(1L, Role.ORG_ADMIN, java.util.Set.of(7L)));
        assertThat(CurrentUserContext.branchScope()).isEmpty(); // OWNER/ORG_ADMIN unrestricted

        CurrentUserContext.set(new CurrentUser(2L, Role.BRANCH_MANAGER, java.util.Set.of(7L)));
        assertThat(CurrentUserContext.branchScope()).contains(java.util.Set.of(7L));
    }

    @Test
    void parsesCapabilitiesHeaderIntoCurrentUser() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityHeaders.USER_ID, "9");
        request.addHeader(SecurityHeaders.USER_ROLE, "STAFF");
        // blanks / case / garbage tolerated
        request.addHeader(SecurityHeaders.USER_CAPABILITIES, "RECORD_PAYMENT, mark_attendance ,,BOGUS");

        CurrentUser[] seen = new CurrentUser[1];
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                seen[0] = CurrentUserContext.get();
            }
        };
        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(seen[0].capabilities())
                .containsExactlyInAnyOrder(Capability.RECORD_PAYMENT, Capability.MARK_ATTENDANCE);
    }

    // ---- H6b: gateway/internal trust gate (enforce-when-configured) --------------------------------

    private static CurrentUser identitySeenBy(IdentityFilter filter, MockHttpServletRequest request) throws Exception {
        CurrentUser[] seen = new CurrentUser[1];
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                seen[0] = CurrentUserContext.get();
            }
        };
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        return seen[0];
    }

    private static MockHttpServletRequest apiRequestWithIdentity() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/courses/1");
        request.setRequestURI("/api/courses/1");
        request.addHeader(SecurityHeaders.USER_ID, "7");
        request.addHeader(SecurityHeaders.USER_ROLE, "ORG_ADMIN");
        request.addHeader(SecurityHeaders.ORG_ID, "42");
        return request;
    }

    @Test
    void withGatewaySecretConfigured_trustsIdentityOnlyWithAValidGatewayKey() throws Exception {
        IdentityFilter filter = new IdentityFilter("gw-secret", "int-secret");

        MockHttpServletRequest withKey = apiRequestWithIdentity();
        withKey.addHeader(SecurityHeaders.GATEWAY_KEY, "gw-secret");
        assertThat(identitySeenBy(filter, withKey)).isNotNull();

        MockHttpServletRequest withInternalKey = apiRequestWithIdentity();
        withInternalKey.addHeader(SecurityHeaders.INTERNAL_KEY, "int-secret");
        assertThat(identitySeenBy(filter, withInternalKey)).as("a sibling-service call is trusted too").isNotNull();
    }

    @Test
    void withGatewaySecretConfigured_ignoresIdentityWhenTheKeyIsMissingOrWrong() throws Exception {
        IdentityFilter filter = new IdentityFilter("gw-secret", "int-secret");

        assertThat(identitySeenBy(filter, apiRequestWithIdentity())).as("no key -> untrusted").isNull();

        MockHttpServletRequest wrong = apiRequestWithIdentity();
        wrong.addHeader(SecurityHeaders.GATEWAY_KEY, "not-the-secret");
        assertThat(identitySeenBy(filter, wrong)).as("wrong key -> untrusted").isNull();
    }

    @Test
    void withNoGatewaySecret_trustsIdentityUnconditionally() throws Exception {
        // Default (all tests / dev): behaves exactly as before — no key needed.
        assertThat(identitySeenBy(new IdentityFilter(), apiRequestWithIdentity())).isNotNull();
    }

    @Test
    void internalPathsAreNotGatedByTheGatewayKey() throws Exception {
        IdentityFilter filter = new IdentityFilter("gw-secret", "int-secret");
        MockHttpServletRequest internal = new MockHttpServletRequest("DELETE", "/internal/purge");
        internal.setRequestURI("/internal/purge");
        internal.addHeader(SecurityHeaders.USER_ID, "7");
        internal.addHeader(SecurityHeaders.USER_ROLE, "ORG_ADMIN");
        assertThat(identitySeenBy(filter, internal)).as("/internal is guarded by InternalAuthFilter, not here").isNotNull();
    }

    @Test
    void requireCapabilityAllowsAdminAndHolderButRejectsOthers() {
        // OWNER/ORG_ADMIN hold every capability implicitly.
        CurrentUserContext.set(new CurrentUser(1L, Role.ORG_ADMIN));
        CurrentUserContext.requireCapability(Capability.RECORD_PAYMENT); // no throw

        // A staff member with the capability passes; without it, denied.
        CurrentUserContext.set(new CurrentUser(2L, Role.STAFF, java.util.Set.of(),
                java.util.Set.of(Capability.RECORD_PAYMENT)));
        CurrentUserContext.requireCapability(Capability.RECORD_PAYMENT); // no throw
        assertThat(catchThrowable(() -> CurrentUserContext.requireCapability(Capability.MARK_ATTENDANCE)))
                .isInstanceOf(ForbiddenException.class);
    }
}
