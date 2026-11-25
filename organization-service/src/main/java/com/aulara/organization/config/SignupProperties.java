package com.aulara.organization.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Public-signup tuning (Phase 25). Token lifetime and the never-activated purge horizon are
 * operational dials; the disposable-domain list is the abuse hook (extended via config, not code).
 */
@ConfigurationProperties("aulara.signup")
public class SignupProperties {

    private int tokenTtlHours = 48;
    private String verifyLinkBase = "https://app.aulara.app/verify";
    private int purgeAfterDays = 7;

    /**
     * When true, a school whose owner verified their email waits for a platform decision (approve / reject) before it
     * goes live. Off by default: a verified signup activates immediately, exactly as before.
     */
    private boolean requireApproval = false;

    /** Where the approval email sends the owner to sign in. */
    private String loginLinkBase = "https://app.aulara.app/login";
    private List<String> disposableDomains = new ArrayList<>(List.of(
            "mailinator.com", "guerrillamail.com", "10minutemail.com", "tempmail.com",
            "trashmail.com", "yopmail.com", "getnada.com", "sharklasers.com"));

    public int getTokenTtlHours() {
        return tokenTtlHours;
    }

    public void setTokenTtlHours(int tokenTtlHours) {
        this.tokenTtlHours = tokenTtlHours;
    }

    public String getVerifyLinkBase() {
        return verifyLinkBase;
    }

    public void setVerifyLinkBase(String verifyLinkBase) {
        this.verifyLinkBase = verifyLinkBase;
    }

    public boolean isRequireApproval() {
        return requireApproval;
    }

    public void setRequireApproval(boolean requireApproval) {
        this.requireApproval = requireApproval;
    }

    public String getLoginLinkBase() {
        return loginLinkBase;
    }

    public void setLoginLinkBase(String loginLinkBase) {
        this.loginLinkBase = loginLinkBase;
    }

    public int getPurgeAfterDays() {
        return purgeAfterDays;
    }

    public void setPurgeAfterDays(int purgeAfterDays) {
        this.purgeAfterDays = purgeAfterDays;
    }

    public List<String> getDisposableDomains() {
        return disposableDomains;
    }

    public void setDisposableDomains(List<String> disposableDomains) {
        this.disposableDomains = disposableDomains;
    }
}
