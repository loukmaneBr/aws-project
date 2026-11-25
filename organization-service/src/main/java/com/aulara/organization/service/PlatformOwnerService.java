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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

import java.util.Locale;

/**
 * Gives a platform-created school its first OWNER. Until now a school provisioned through
 * {@code POST /api/platform/organizations} had no way to get an admin short of the self-service signup funnel (which
 * verifies by email): the platform operator can now create the school AND its owner in two calls. Reuses the exact
 * user-service calls the signup funnel uses (provision, then activate); the operator vouches for the person, so there
 * is no verification step.
 */
@Service
public class PlatformOwnerService {

    private static final Logger log = LoggerFactory.getLogger(PlatformOwnerService.class);

    private final OrganizationRepository organizations;
    private final UserProvisioningClient userProvisioning;

    public PlatformOwnerService(OrganizationRepository organizations, UserProvisioningClient userProvisioning) {
        this.organizations = organizations;
        this.userProvisioning = userProvisioning;
    }

    public OwnerProvisionedResponse provisionOwner(long organizationId, ProvisionSchoolOwnerRequest request) {
        Organization org = organizations.findById(organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization", organizationId));
        if (org.getStatus() == OrganizationStatus.ARCHIVED || org.getStatus() == OrganizationStatus.PENDING_VERIFICATION) {
            throw new ConflictException("An owner can only be added to a live school (this one is " + org.getStatus() + ")");
        }
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        long userId;
        try {
            userId = userProvisioning.provisionOwner(organizationId, request.name().trim(), email, request.password());
        } catch (HttpClientErrorException.Conflict e) {
            throw new ConflictException("An account with the email " + email + " already exists in this school");
        } catch (HttpClientErrorException.BadRequest e) {
            throw new BadRequestException("The owner account was rejected: check the name, email and password");
        }
        userProvisioning.activateOwner(organizationId, userId);
        log.info("AUDIT platform provisioned owner {} for organization {} ({})", userId, organizationId, org.getSlug());
        return new OwnerProvisionedResponse(userId, email, org.getSlug());
    }
}
