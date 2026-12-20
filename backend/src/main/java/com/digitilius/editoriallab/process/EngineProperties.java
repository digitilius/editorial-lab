// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings of the flowable-engine REST client ({@code editorial.engine.*}).
 */
@ConfigurationProperties(prefix = "editorial.engine")
public class EngineProperties {

    /**
     * Whether the core talks to the engine. When false, no process definitions are deployed and no
     * processes are started; articles are still created.
     */
    private boolean enabled = true;

    /** Base URL of the engine service, without the {@code /process-api} suffix. */
    private String url = "http://localhost:8086";

    /** REST account of the application (the engine's APP role). */
    private String username = "app";

    /** Password of the REST account. Comes from the environment, never from the repository. */
    private String password = "";

    /**
     * Secret shared with the engine for webhook signatures (HMAC-SHA256). When empty, every webhook is
     * rejected and the core relies on polling.
     */
    private String webhookSecret = "";

    /** Whether the reconciliation job runs (at startup and every {@code poll-interval}). */
    private boolean pollingEnabled = true;

    /** TCP connect timeout of an engine call. */
    private Duration connectTimeout = Duration.ofSeconds(2);

    /** Read timeout of an engine call. */
    private Duration readTimeout = Duration.ofSeconds(10);

    /** ISO-8601 duration passed as {@code waveTimeout} when a process starts (wave-1 gateway timer). */
    private Duration waveTimeout = Duration.ofMinutes(15);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getWebhookSecret() {
        return webhookSecret;
    }

    public void setWebhookSecret(String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    public boolean isPollingEnabled() {
        return pollingEnabled;
    }

    public void setPollingEnabled(boolean pollingEnabled) {
        this.pollingEnabled = pollingEnabled;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }

    public Duration getWaveTimeout() {
        return waveTimeout;
    }

    public void setWaveTimeout(Duration waveTimeout) {
        this.waveTimeout = waveTimeout;
    }
}
