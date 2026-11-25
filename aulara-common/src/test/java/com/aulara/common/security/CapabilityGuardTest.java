package com.aulara.common.security;

import com.aulara.common.exception.ForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CapabilityGuardTest {

    private final CapabilityGuard off = new CapabilityGuard(false);
    private final CapabilityGuard on = new CapabilityGuard(true);

    @AfterEach
    void clear() {
        CurrentUserContext.clear();
    }

    private static void as(Role role, Capability... capabilities) {
        CurrentUserContext.set(new CurrentUser(7L, role, Set.of(), Set.of(capabilities)));
    }

    @Test
    void withTheFlagOffTheOperationalGateKeepsEveryStaffLevelRole() {
        for (Role role : new Role[]{Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF}) {
            as(role);
            assertThatCode(() -> off.requireStaffOr(Capability.VIEW_FINANCE)).as(role.name()).doesNotThrowAnyException();
            assertThat(off.isStaffWith(Capability.VIEW_FINANCE)).as(role.name()).isTrue();
        }
        for (Role role : new Role[]{Role.TEACHER, Role.PARENT, Role.STUDENT}) {
            as(role, Capability.VIEW_FINANCE); // a capability means nothing while the model is off
            assertThatThrownBy(() -> off.requireStaffOr(Capability.VIEW_FINANCE)).as(role.name()).isInstanceOf(ForbiddenException.class);
            assertThat(off.isStaffWith(Capability.VIEW_FINANCE)).as(role.name()).isFalse();
        }
    }

    @Test
    void withTheFlagOnTheOperationalGateNeedsTheCapability() {
        as(Role.STAFF); // a front-desk account that was granted nothing
        assertThatThrownBy(() -> on.requireStaffOr(Capability.VIEW_FINANCE)).isInstanceOf(ForbiddenException.class);
        assertThat(on.isStaffWith(Capability.VIEW_FINANCE)).isFalse();

        as(Role.STAFF, Capability.RECORD_PAYMENT);
        assertThatThrownBy(() -> on.requireStaffOr(Capability.VIEW_FINANCE)).isInstanceOf(ForbiddenException.class);
        assertThatCode(() -> on.requireStaffOr(Capability.RECORD_PAYMENT)).doesNotThrowAnyException();
        assertThat(on.isStaffWith(Capability.VIEW_FINANCE, Capability.RECORD_PAYMENT)).isTrue();

        as(Role.BRANCH_MANAGER, Capability.VIEW_FINANCE);
        assertThatCode(() -> on.requireStaffOr(Capability.VIEW_FINANCE)).doesNotThrowAnyException();

        as(Role.ORG_ADMIN); // admins hold every capability implicitly
        assertThatCode(() -> on.requireStaffOr(Capability.VIEW_FINANCE)).doesNotThrowAnyException();
        assertThat(on.isStaffWith(Capability.VIEW_FINANCE)).isTrue();
    }

    @Test
    void aFamilyMemberIsNeverStaffAndNoIdentityIsNeverAllowed() {
        as(Role.PARENT);
        assertThat(on.isStaffWith(Capability.VIEW_FINANCE)).isFalse();
        assertThat(off.isStaffWith(Capability.VIEW_FINANCE)).isFalse();
        CurrentUserContext.clear();
        assertThat(on.isStaffWith(Capability.VIEW_FINANCE)).isFalse();
    }
}
