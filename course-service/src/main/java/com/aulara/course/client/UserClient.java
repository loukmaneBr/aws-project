package com.aulara.course.client;

import com.aulara.course.client.dto.GuardianDto;
import com.aulara.course.client.dto.UserDto;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;

import java.util.List;
import java.util.Map;

/**
 * Declarative HTTP interface to user-service, resolved via Eureka + client-side load balancing
 * (base URL {@code http://user-service}). Never call this directly from business code — go through
 * {@link UserGateway}, which adds the circuit breaker and error translation.
 */
public interface UserClient {

    @GetExchange("/api/users/{id}")
    UserDto getUser(@PathVariable("id") Long id);

    /** H2: display names for a set of user ids in one call (id -> name) — batched roster rendering. */
    @GetExchange("/api/users/names")
    Map<Long, String> namesOf(@RequestParam("ids") List<Long> ids);

    @GetExchange("/api/users/students/{studentId}/guardians")
    List<GuardianDto> getGuardians(@PathVariable("studentId") Long studentId);
}
