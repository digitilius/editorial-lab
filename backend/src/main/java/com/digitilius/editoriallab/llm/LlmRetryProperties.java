// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "editorial.llm.retry")
public class LlmRetryProperties {

    private List<Duration> backoffs = new ArrayList<>(List.of(Duration.ofSeconds(2), Duration.ofSeconds(8)));
    private Duration maxRetryAfter = Duration.ofSeconds(30);

    public List<Duration> getBackoffs() {
        return backoffs;
    }

    public void setBackoffs(List<Duration> backoffs) {
        this.backoffs = backoffs == null ? new ArrayList<>() : new ArrayList<>(backoffs);
    }

    public Duration getMaxRetryAfter() {
        return maxRetryAfter;
    }

    public void setMaxRetryAfter(Duration maxRetryAfter) {
        this.maxRetryAfter = maxRetryAfter == null ? Duration.ofSeconds(30) : maxRetryAfter;
    }
}