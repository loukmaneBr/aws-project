package com.aulara.notification.repository;

import com.aulara.notification.domain.OrganizationRef;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface OrganizationRefRepository extends MongoRepository<OrganizationRef, Long> {
}
