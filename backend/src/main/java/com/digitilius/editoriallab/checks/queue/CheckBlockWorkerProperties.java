// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "editorial-lab.checks.worker")
public class CheckBlockWorkerProperties {

    private final List<Duration> transientRetryDelays = new ArrayList<>(List.of(
            Duration.ofSeconds(10),
            Duration.ofMinutes(1),
            Duration.ofMinutes(5)));

    private int maxTransientRetries = 3;

    private int maxInvalidOutputRetries = 1;

    public List<Duration> getTransientRetryDelays() {
        return transientRetryDelays;
    }

    public void setTransientRetryDelays(List<Duration> delays) {
        transientRetryDelays.clear();
        if (delays != null) {
            transientRetryDelays.addAll(delays);
        }
    }

    public int getMaxTransientRetries() {
        return maxTransientRetries;
    }

    public void setMaxTransientRetries(int maxTransientRetries) {
        this.maxTransientRetries = maxTransientRetries;
    }

    public int getMaxInvalidOutputRetries() {
        return maxInvalidOutputRetries;
    }

    public void setMaxInvalidOutputRetries(int maxInvalidOutputRetries) {
        this.maxInvalidOutputRetries = maxInvalidOutputRetries;
    }
}