package com.aulara.notification.client;

import com.aulara.common.security.Role;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;

import java.util.List;

/**
 * Declarative HTTP interface to user-service — the ONE deliberate outbound dependency of this
 * service (plan v2 §0.3): resolving role audiences for admin-facing triggers and broadcasts, and
 * (Phase 24) a recipient's email address for outbound dispatch.
 */
public interface UserClient {

    @GetExchange("/api/users/ids")
    List<Long> idsByRole(@RequestParam("role") Role role);

    /** A single user's contact view — for resolving the email of a notification recipient. */
    @GetExchange("/api/users/{id}")
    UserContact getUser(@PathVariable("id") Long id);
}
