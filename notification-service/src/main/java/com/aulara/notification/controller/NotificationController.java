package com.aulara.notification.controller;

import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.notification.dto.request.BroadcastRequest;
import com.aulara.notification.dto.request.UpdatePreferencesRequest;
import com.aulara.notification.dto.response.NotificationResponse;
import com.aulara.notification.dto.response.PageResponse;
import com.aulara.notification.dto.response.PreferencesResponse;
import com.aulara.notification.service.NotificationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Everything here is self-scoped to the authenticated caller (spec §2), except the admin broadcast. */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<NotificationResponse> list(@RequestParam(defaultValue = "false") boolean unread,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size,
                                                   @RequestParam(required = false)
                                                   @org.springframework.format.annotation.DateTimeFormat(
                                                           iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
                                                   java.time.LocalDateTime updatedAfter) {
        CurrentUser me = CurrentUserContext.require();
        return service.list(me.userId(), unread, page, size, updatedAfter, staffVisible(me.role()));
    }

    /** Delivery status is a staff/ops view — parents and students never see it (§921). */
    private static boolean staffVisible(Role role) {
        return role != Role.PARENT && role != Role.STUDENT;
    }

    /** The bell badge. */
    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount() {
        CurrentUser me = CurrentUserContext.require();
        return Map.of("unread", service.unreadCount(me.userId()));
    }

    @PostMapping("/{id}/read")
    public Map<String, Boolean> markRead(@PathVariable String id) {
        CurrentUser me = CurrentUserContext.require();
        service.markRead(me.userId(), id);
        return Map.of("read", true);
    }

    @PostMapping("/read-all")
    public Map<String, Long> markAllRead() {
        CurrentUser me = CurrentUserContext.require();
        return Map.of("updated", service.markAllRead(me.userId()));
    }

    /** Admin composer (plan v2 decision 4): audience = all | roles | explicit userIds. */
    @PostMapping("/broadcast")
    public Map<String, Long> broadcast(@Valid @RequestBody BroadcastRequest request) {
        CurrentUserContext.requireAdmin();
        return Map.of("recipients", service.broadcast(request));
    }

    @GetMapping("/preferences")
    public PreferencesResponse preferences() {
        CurrentUser me = CurrentUserContext.require();
        return PreferencesResponse.of(service.preferencesOf(me.userId()));
    }

    @PutMapping("/preferences")
    public PreferencesResponse updatePreferences(@RequestBody UpdatePreferencesRequest request) {
        CurrentUser me = CurrentUserContext.require();
        return PreferencesResponse.of(service.updatePreferences(me.userId(), request.inAppEnabled(),
                request.pushEnabled(), request.emailEnabled(), request.attendanceReminders()));
    }
}
