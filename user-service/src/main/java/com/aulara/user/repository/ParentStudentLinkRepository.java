package com.aulara.user.repository;

import com.aulara.user.domain.entity.ParentStudentLink;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ParentStudentLinkRepository extends JpaRepository<ParentStudentLink, Long> {

    List<ParentStudentLink> findByParentUserId(Long parentUserId);

    List<ParentStudentLink> findByStudentUserId(Long studentUserId);

    /** Links for a set of students in one query (H2: batched guardian resolution). */
    List<ParentStudentLink> findByStudentUserIdIn(java.util.Collection<Long> studentUserIds);

    boolean existsByParentUserIdAndStudentUserId(Long parentUserId, Long studentUserId);
}
