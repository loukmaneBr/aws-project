package com.aulara.notification.repository;

import com.aulara.notification.domain.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface NotificationRepository extends MongoRepository<Notification, String> {

    // Tenant-scoped bell queries (Phase 09): every read predicate leads with the organization so a
    // caller only ever sees their own tenant's notifications, served by the org-led compound index.

    Page<Notification> findByOrganizationIdAndRecipientUserIdOrderByCreatedAtDesc(
            Long organizationId, Long recipientUserId, Pageable pageable);

    Page<Notification> findByOrganizationIdAndRecipientUserIdAndReadFalseOrderByCreatedAtDesc(
            Long organizationId, Long recipientUserId, Pageable pageable);

    List<Notification> findByOrganizationIdAndRecipientUserIdAndReadFalse(Long organizationId, Long recipientUserId);

    /**
     * Delta read (Phase 16): the caller's bell rows changed since their checkpoint, oldest change
     * first so a client can walk pages and advance the checkpoint safely.
     */
    Page<Notification> findByOrganizationIdAndRecipientUserIdAndUpdatedAtGreaterThanOrderByUpdatedAtAsc(
            Long organizationId, Long recipientUserId, java.time.LocalDateTime updatedAfter, Pageable pageable);

    long countByOrganizationIdAndRecipientUserIdAndReadFalse(Long organizationId, Long recipientUserId);

    // Cross-tenant (global) views — used by tests and any future platform-admin tooling only.

    List<Notification> findByRecipientUserIdAndReadFalse(Long recipientUserId);

    long countByRecipientUserIdAndReadFalse(Long recipientUserId);
}
