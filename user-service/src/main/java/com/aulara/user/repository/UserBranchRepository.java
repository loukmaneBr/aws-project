package com.aulara.user.repository;

import com.aulara.user.domain.entity.UserBranch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserBranchRepository extends JpaRepository<UserBranch, Long> {

    List<UserBranch> findByUserId(Long userId);
}
