package com.aulara.session.repository;

import com.aulara.session.domain.entity.SessionChangeRequest;
import com.aulara.session.domain.enums.ChangeRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SessionChangeRequestRepository extends JpaRepository<SessionChangeRequest, Long> {

    Optional<SessionChangeRequest> findByIdAndOrganizationId(Long id, Long organizationId);

    List<SessionChangeRequest> findByOrganizationIdAndStatusOrderByCreatedAtAsc(
            Long organizationId, ChangeRequestStatus status);

    List<SessionChangeRequest> findByOrganizationIdOrderByCreatedAtDesc(Long organizationId);

    long countByOrganizationIdAndStatus(Long organizationId, ChangeRequestStatus status);
}
