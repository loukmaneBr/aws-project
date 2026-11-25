package com.aulara.organization.service;

import com.aulara.organization.config.SignupProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * The disposable-domain abuse hook (Phase 25): rejects signup emails whose domain is a known
 * throwaway provider. Config-driven (not code) so the list grows without a deploy — the deliberate
 * "hook" the plan calls for, not an exhaustive filter.
 */
@Component
public class DisposableEmailDenylist {

    private final Set<String> domains;

    public DisposableEmailDenylist(SignupProperties properties) {
        this.domains = Set.copyOf(properties.getDisposableDomains().stream()
                .map(d -> d.toLowerCase(Locale.ROOT).trim())
                .toList());
    }

    public boolean isDisposable(String email) {
        if (email == null) {
            return false;
        }
        int at = email.lastIndexOf('@');
        if (at < 0 || at == email.length() - 1) {
            return false;
        }
        return domains.contains(email.substring(at + 1).toLowerCase(Locale.ROOT).trim());
    }
}
