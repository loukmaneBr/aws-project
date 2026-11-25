package com.aulara.session.service;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.session.domain.entity.Room;
import com.aulara.session.dto.request.CreateRoomRequest;
import com.aulara.session.dto.request.UpdateRoomRequest;
import com.aulara.session.dto.response.RoomResponse;
import com.aulara.session.mapper.RoomMapper;
import com.aulara.session.repository.BranchRefRepository;
import com.aulara.session.repository.RoomRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Branch-scoped rooms (Phase 21). A room lives in a branch of the caller's org; its name is unique there.
 * Phase E: a branch-scoped caller (BRANCH_MANAGER/STAFF/TEACHER) sees and manages only their branch(es)'
 * rooms — an out-of-scope room reads as not-found, and creating in an unmanaged branch is forbidden.
 * OWNER/ORG_ADMIN are unrestricted.
 */
@Service
public class RoomService {

    private final RoomRepository rooms;
    private final BranchRefRepository branches;
    private final TenantResolver tenant;

    public RoomService(RoomRepository rooms, BranchRefRepository branches, TenantResolver tenant) {
        this.rooms = rooms;
        this.branches = branches;
        this.tenant = tenant;
    }

    @Transactional
    public RoomResponse create(CreateRoomRequest request) {
        long orgId = tenant.orgId();
        if (outOfScope(request.branchId())) {
            throw new ForbiddenException("Cannot manage rooms outside your branch");
        }
        branches.findByIdAndOrganizationId(request.branchId(), orgId)
                .orElseThrow(() -> new BadRequestException("Unknown branch " + request.branchId()));
        if (rooms.existsByBranchIdAndName(request.branchId(), request.name())) {
            throw new ConflictException("A room named '" + request.name()
                    + "' already exists in branch " + request.branchId());
        }
        return RoomMapper.toResponse(rooms.save(new Room(orgId, request.branchId(), request.name())));
    }

    @Transactional(readOnly = true)
    public List<RoomResponse> list(Long branchId) {
        long orgId = tenant.orgId();
        List<Room> found = branchId != null
                ? rooms.findByOrganizationIdAndBranchIdOrderByNameAsc(orgId, branchId)
                : rooms.findByOrganizationIdOrderByBranchIdAscNameAsc(orgId);
        Optional<Set<Long>> scope = CurrentUserContext.branchScope();
        return found.stream()
                .filter(r -> scope.isEmpty() || scope.get().contains(r.getBranchId()))
                .map(RoomMapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public RoomResponse get(Long id) {
        Room room = rooms.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Room", id));
        if (outOfScope(room.getBranchId())) {
            throw new ResourceNotFoundException("Room", id); // out-of-scope reads as not-found
        }
        return RoomMapper.toResponse(room);
    }

    @Transactional
    public RoomResponse update(Long id, UpdateRoomRequest request) {
        Room room = rooms.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Room", id));
        if (outOfScope(room.getBranchId())) {
            throw new ResourceNotFoundException("Room", id);
        }
        if (!room.getName().equals(request.name()) && rooms.existsByBranchIdAndName(room.getBranchId(), request.name())) {
            throw new ConflictException("A room named '" + request.name()
                    + "' already exists in branch " + room.getBranchId());
        }
        room.update(request.name(), request.active());
        return RoomMapper.toResponse(rooms.save(room));
    }

    /** True when the caller is branch-scoped and the given branch is not one of theirs (Phase E). */
    private boolean outOfScope(Long branchId) {
        Optional<Set<Long>> scope = CurrentUserContext.branchScope();
        return scope.isPresent() && !scope.get().contains(branchId);
    }
}
