// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.scheduler;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for the scheduled office-process tick ({@code editorial.scheduled-process.*}).
 */
@ConfigurationProperties(prefix = "editorial.scheduled-process")
public class ScheduledProcessProperties {

    /** Fixed delay between db-scheduler ticks that evaluate SCHEDULED office processes. */
    private Duration tickInterval = Duration.ofMinutes(1);

    public Duration getTickInterval() {
        return tickInterval;
    }

    public void setTickInterval(Duration tickInterval) {
        this.tickInterval = tickInterval;
    }
}