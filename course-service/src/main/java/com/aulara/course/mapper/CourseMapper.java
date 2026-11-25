package com.aulara.course.mapper;

import com.aulara.course.domain.entity.Course;
import com.aulara.course.domain.entity.Group;
import com.aulara.course.dto.response.CourseResponse;
import com.aulara.course.dto.response.GroupResponse;

public final class CourseMapper {

    private CourseMapper() {
    }

    public static CourseResponse toResponse(Course course, long enrolledCount) {
        return new CourseResponse(course.getId(), course.getName(), course.getBranchId(),
                course.getStatus().name(), enrolledCount);
    }

    public static GroupResponse toResponse(Group group, long enrolledCount) {
        return new GroupResponse(group.getId(), group.getCourseId(), group.getName(), group.getTeacherId(),
                group.getCapacity(), group.getBranchId(), group.getStatus().name(), enrolledCount);
    }
}
