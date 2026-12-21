// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "editorial-lab.checks.style.stamps")
public class StyleStampsProperties {

    /** When false, the block bean is not registered (test profile). */
    private boolean enabled = true;

    private int maxBatchChars = 6000;

    /** Hard cap on LLM invocations per block run; exceeding fails the block. */
    private int maxLlmCallsPerRun = 32;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxBatchChars() {
        return maxBatchChars;
    }

    public void setMaxBatchChars(int maxBatchChars) {
        this.maxBatchChars = maxBatchChars;
    }

    public int getMaxLlmCallsPerRun() {
        return maxLlmCallsPerRun;
    }

    public void setMaxLlmCallsPerRun(int maxLlmCallsPerRun) {
        this.maxLlmCallsPerRun = maxLlmCallsPerRun;
    }
}