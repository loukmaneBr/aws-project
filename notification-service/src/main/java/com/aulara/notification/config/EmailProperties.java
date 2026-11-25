package com.aulara.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Email dispatch configuration (Phase 24). {@code enabled=false} (the default) keeps the logging
 * stub — the retained dev/test log mode; turning it on activates the real provider pipeline. The
 * adapter is provider-neutral: {@code providerBaseUrl + sendPath} is the send endpoint, {@code apiKey}
 * the bearer credential (env → secret store at Phase 28), {@code fromAddress/fromName} the platform
 * sender identity.
 */
@ConfigurationProperties("aulara.email")
public class EmailProperties {

    private boolean enabled = false;
    private String providerBaseUrl = "";
    private String sendPath = "/emails";
    private String apiKey = "";
    private String fromAddress = "no-reply@aulara.app";
    private String fromName = "Aulara";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getProviderBaseUrl() {
        return providerBaseUrl;
    }

    public void setProviderBaseUrl(String providerBaseUrl) {
        this.providerBaseUrl = providerBaseUrl;
    }

    public String getSendPath() {
        return sendPath;
    }

    public void setSendPath(String sendPath) {
        this.sendPath = sendPath;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getFromAddress() {
        return fromAddress;
    }

    public void setFromAddress(String fromAddress) {
        this.fromAddress = fromAddress;
    }

    public String getFromName() {
        return fromName;
    }

    public void setFromName(String fromName) {
        this.fromName = fromName;
    }
}
