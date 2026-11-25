package com.aulara.organization.service;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.client.UserProvisioningClient;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.dto.request.ProvisionSchoolOwnerRequest;
import com.aulara.organization.dto.response.OwnerProvisionedResponse;
import com.aulara.organization.repository.OrganizationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The platform operator giving a school its first owner: who may receive one, and how failures surface. */
class PlatformOwnerServiceTest {

    private final OrganizationRepository organizations = mock(OrganizationRepository.class);
    private final UserProvisioningClient users = mock(UserProvisioningClient.class);
    private final PlatformOwnerService service = new PlatformOwnerService(organizations, users);

    private static final ProvisionSchoolOwnerRequest REQUEST =
            new ProvisionSchoolOwnerRequest("  Khaled Haddad ", " Khaled@Horizon.EDU ", "demo1234");

    private Organization live(OrganizationStatus status) {
        return new Organization("horizon-academy", "Horizon Academy", "Africa/Algiers", status);
    }

    @Test
    void provisionsAndActivatesTheOwnerWithANormalisedEmail() {
        when(organizations.findById(7L)).thenReturn(Optional.of(live(OrganizationStatus.TRIAL)));
        when(users.provisionOwner(7L, "Khaled Haddad", "khaled@horizon.edu", "demo1234")).thenReturn(42L);

        OwnerProvisionedResponse response = service.provisionOwner(7L, REQUEST);

        assertThat(response.userId()).isEqualTo(42L);
        assertThat(response.email()).isEqualTo("khaled@horizon.edu");
        assertThat(response.organizationSlug()).isEqualTo("horizon-academy");
        verify(users).activateOwner(7L, 42L); // able to log in immediately — the operator vouches, no email step
    }

    @Test
    void anUnknownSchoolIsANotFound() {
        when(organizations.findById(anyLong())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.provisionOwner(99L, REQUEST)).isInstanceOf(ResourceNotFoundException.class);
        verify(users, never()).provisionOwner(anyLong(), anyString(), anyString(), anyString());
    }

    @Test
    void anArchivedOrUnverifiedSchoolCannotReceiveAnOwner() {
        for (OrganizationStatus dead : new OrganizationStatus[]{OrganizationStatus.ARCHIVED, OrganizationStatus.PENDING_VERIFICATION}) {
            when(organizations.findById(7L)).thenReturn(Optional.of(live(dead)));
            assertThatThrownBy(() -> service.provisionOwner(7L, REQUEST)).isInstanceOf(ConflictException.class);
        }
        verify(users, never()).provisionOwner(anyLong(), anyString(), anyString(), anyString());
    }

    @Test
    void aDuplicateEmailIsAConflictAndNothingIsActivated() {
        when(organizations.findById(7L)).thenReturn(Optional.of(live(OrganizationStatus.ACTIVE)));
        when(users.provisionOwner(eq(7L), anyString(), anyString(), anyString()))
                .thenThrow(HttpClientErrorException.create(HttpStatus.CONFLICT, "Conflict", null, null, null));

        assertThatThrownBy(() -> service.provisionOwner(7L, REQUEST)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("khaled@horizon.edu");
        verify(users, never()).activateOwner(anyLong(), anyLong());
    }

    @Test
    void aRejectedAccountIsABadRequest() {
        when(organizations.findById(7L)).thenReturn(Optional.of(live(OrganizationStatus.ACTIVE)));
        when(users.provisionOwner(anyLong(), anyString(), anyString(), anyString()))
                .thenThrow(HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad", null, null, null));

        assertThatThrownBy(() -> service.provisionOwner(7L, REQUEST)).isInstanceOf(BadRequestException.class);
        verify(users, never()).activateOwner(anyLong(), anyLong());
    }
}
