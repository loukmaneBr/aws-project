package com.aulara.user.dto.response;

import com.aulara.common.security.Capability;
import com.aulara.user.domain.enums.CapabilityPreset;

import java.util.Arrays;
import java.util.List;

/**
 * What an admin can delegate today: the capabilities the services actually enforce, and the house presets with what
 * each contains, so a screen never has to hard-code either. {@code MANAGE_USERS} is deliberately not offered: user
 * management is an owner/admin power and no service checks the capability, so a switch for it would do nothing.
 */
public record CapabilityCatalogResponse(List<Capability> capabilities, List<Preset> presets) {

    public record Preset(CapabilityPreset code, List<Capability> capabilities) {
    }

    public static CapabilityCatalogResponse current() {
        return new CapabilityCatalogResponse(
                Arrays.stream(Capability.values()).filter(capability -> capability != Capability.MANAGE_USERS).toList(),
                Arrays.stream(CapabilityPreset.values())
                        .map(preset -> new Preset(preset, preset.capabilities().stream().sorted().toList()))
                        .toList());
    }
}
