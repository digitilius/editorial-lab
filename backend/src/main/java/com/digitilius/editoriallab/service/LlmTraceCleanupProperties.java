// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Retention and scheduling for {@link com.digitilius.editoriallab.entity.LlmTrace} cleanup.
 */
@ConfigurationProperties(prefix = "editorial.llm.trace")
public class LlmTraceCleanupProperties {

    private Duration retention = Duration.ofDays(14);

    private Duration cleanupInterval = Duration.ofHours(6);

    public Duration getRetention() {
        return retention;
    }

    public void setRetention(Duration retention) {
        this.retention = retention;
    }

    public Duration getCleanupInterval() {
        return cleanupInterval;
    }

    public void setCleanupInterval(Duration cleanupInterval) {
        this.cleanupInterval = cleanupInterval;
    }
}