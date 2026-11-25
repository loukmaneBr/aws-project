package com.aulara.organization.dto.response;

import com.aulara.organization.domain.entity.Branch;

public record BranchResponse(Long id, String name, String address, boolean active) {

    public static BranchResponse of(Branch branch) {
        return new BranchResponse(branch.getId(), branch.getName(), branch.getAddress(), branch.isActive());
    }
}
