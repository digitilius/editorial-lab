// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.facts;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "editorial-lab.checks.facts.sources")
public class FactsSourcesProperties {

    /** When false, the block bean is not registered (test profile). */
    private boolean enabled = true;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}