// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "editorial.llm.byok-failed-event")
public class ByokKeyFailedEventProperties {

    private Duration dedupeWindow = Duration.ofMinutes(10);

    public Duration getDedupeWindow() {
        return dedupeWindow;
    }

    public void setDedupeWindow(Duration dedupeWindow) {
        this.dedupeWindow = dedupeWindow == null ? Duration.ofMinutes(10) : dedupeWindow;
    }
}