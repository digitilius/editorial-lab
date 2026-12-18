// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

import com.digitilius.editoriallab.checks.exception.RetryableCheckBlockException;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CheckBlockRetryPolicy {

    private final CheckBlockWorkerProperties properties;

    public CheckBlockRetryPolicy(CheckBlockWorkerProperties properties) {
        this.properties = properties;
    }

    /**
     * @param consecutiveFailures value on the failed execution after db-scheduler incremented it
     */
    public Duration delayAfterFailure(int consecutiveFailures, RetryableCheckBlockException.RetryKind kind) {
        List<Duration> delays = properties.getTransientRetryDelays();
        if (delays.isEmpty()) {
            return Duration.ofSeconds(10);
        }
        if (kind == RetryableCheckBlockException.RetryKind.INVALID_OUTPUT) {
            return delays.getFirst();
        }
        int index = consecutiveFailures - 1;
        if (index < 0) {
            return delays.getFirst();
        }
        if (index >= delays.size()) {
            return delays.getLast();
        }
        return delays.get(index);
    }
}