package com.aulara.session.client;

import com.aulara.session.client.dto.CourseDto;
import com.aulara.session.client.dto.GroupDto;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;

import java.util.List;

/** Declarative HTTP interface to course-service. Business code goes through {@link DomainGateway}. */
public interface CourseClient {

    @GetExchange("/api/courses/{id}")
    CourseDto getCourse(@PathVariable("id") Long id);

    @GetExchange("/api/groups/{id}")
    GroupDto getGroup(@PathVariable("id") Long id);

    @GetExchange("/api/groups/{id}/roster-ids")
    List<Long> getGroupRosterIds(@PathVariable("id") Long id);

    @GetExchange("/api/students/{studentId}/group-ids")
    List<Long> getGroupIdsOfStudent(@PathVariable("studentId") Long studentId);
}
