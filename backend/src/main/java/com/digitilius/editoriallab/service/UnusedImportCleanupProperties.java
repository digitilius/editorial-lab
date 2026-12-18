// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for periodic cleanup of unused imports ({@code editorial.imports.*}).
 */
@ConfigurationProperties(prefix = "editorial.imports")
public class UnusedImportCleanupProperties {

    /** Age after which an unused import ({@code article} unset) may be purged. */
    private Duration unusedRetention = Duration.ofDays(7);

    /** Fixed delay between db-scheduler cleanup runs. */
    private Duration cleanupInterval = Duration.ofHours(6);

    public Duration getUnusedRetention() {
        return unusedRetention;
    }

    public void setUnusedRetention(Duration unusedRetention) {
        this.unusedRetention = unusedRetention;
    }

    public Duration getCleanupInterval() {
        return cleanupInterval;
    }

    public void setCleanupInterval(Duration cleanupInterval) {
        this.cleanupInterval = cleanupInterval;
    }
}