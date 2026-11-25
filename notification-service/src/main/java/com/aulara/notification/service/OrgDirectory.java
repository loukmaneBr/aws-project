package com.aulara.notification.service;

import com.aulara.notification.domain.OrganizationRef;
import com.aulara.notification.repository.OrganizationRefRepository;
import org.springframework.stereotype.Component;

/** Resolves an organization's display name for outbound content, with a safe fallback. */
@Component
public class OrgDirectory {

    private final OrganizationRefRepository orgs;

    public OrgDirectory(OrganizationRefRepository orgs) {
        this.orgs = orgs;
    }

    /** The org's registered name, or {@code "Org {id}"} until its registry event has arrived. */
    public String nameOf(long orgId) {
        return orgs.findById(orgId)
                .map(OrganizationRef::getName)
                .filter(name -> name != null && !name.isBlank())
                .orElse("Org " + orgId);
    }
}
