package com.aulara.user.repository;

import com.aulara.user.domain.entity.UserCapability;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserCapabilityRepository extends JpaRepository<UserCapability, Long> {

    List<UserCapability> findByUserId(Long userId);

    void deleteByUserId(Long userId);
}
