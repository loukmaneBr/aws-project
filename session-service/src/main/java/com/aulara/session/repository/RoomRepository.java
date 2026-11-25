package com.aulara.session.repository;

import com.aulara.session.domain.entity.Room;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RoomRepository extends JpaRepository<Room, Long> {

    Optional<Room> findByIdAndOrganizationId(Long id, Long organizationId);

    List<Room> findByOrganizationIdOrderByBranchIdAscNameAsc(Long organizationId);

    List<Room> findByOrganizationIdAndBranchIdOrderByNameAsc(Long organizationId, Long branchId);

    boolean existsByBranchIdAndName(Long branchId, String name);
}
