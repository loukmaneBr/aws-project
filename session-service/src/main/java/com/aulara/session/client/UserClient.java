package com.aulara.session.client;

import com.aulara.session.client.dto.ChildDto;
import com.aulara.session.client.dto.RecipientsDto;
import com.aulara.session.client.dto.UserDto;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;

import java.util.List;
import java.util.Map;

/** Declarative HTTP interface to user-service. Business code goes through {@link DomainGateway}. */
public interface UserClient {

    @GetExchange("/api/users/{id}")
    UserDto getUser(@PathVariable("id") Long id);

    /** H2: display names for a set of user ids in one call (id -> name) — batched attendance rendering. */
    @GetExchange("/api/users/names")
    Map<Long, String> namesOf(@RequestParam("ids") List<Long> ids);

    @GetExchange("/api/users/students/{studentId}/parent")
    RecipientsDto getRecipients(@PathVariable("studentId") Long studentId);

    /** H2: notification recipients for a set of students in one call — batched announcement fan-out. */
    @GetExchange("/api/users/students/recipients")
    List<RecipientsDto> getRecipientsBatch(@RequestParam("ids") List<Long> ids);

    @GetExchange("/api/users/parents/{parentId}/children")
    List<ChildDto> getChildren(@PathVariable("parentId") Long parentId);
}
