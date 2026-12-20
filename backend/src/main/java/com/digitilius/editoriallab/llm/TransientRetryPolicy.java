// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import java.time.Duration;
import java.util.List;

final class TransientRetryPolicy {

    private final List<Duration> backoffs;
    private final Duration maxRetryAfter;

    TransientRetryPolicy(LlmRetryProperties properties) {
        this.backoffs = List.copyOf(properties.getBackoffs());
        this.maxRetryAfter = properties.getMaxRetryAfter();
    }

    Duration sleepAfterFailedAttempt(int failedAttemptNumber, Duration retryAfter) {
        Duration scheduled = scheduledBackoff(failedAttemptNumber);
        Duration cappedRetryAfter = capRetryAfter(retryAfter);
        if (scheduled == null) {
            return cappedRetryAfter == null ? Duration.ZERO : cappedRetryAfter;
        }
        if (cappedRetryAfter == null || cappedRetryAfter.isZero()) {
            return scheduled;
        }
        return scheduled.compareTo(cappedRetryAfter) >= 0 ? scheduled : cappedRetryAfter;
    }

    private Duration scheduledBackoff(int failedAttemptNumber) {
        if (backoffs.isEmpty() || failedAttemptNumber < 1) {
            return Duration.ZERO;
        }
        int index = Math.min(failedAttemptNumber - 1, backoffs.size() - 1);
        return backoffs.get(index);
    }

    private Duration capRetryAfter(Duration retryAfter) {
        if (retryAfter == null || retryAfter.isNegative() || retryAfter.isZero()) {
            return Duration.ZERO;
        }
        if (maxRetryAfter != null && retryAfter.compareTo(maxRetryAfter) > 0) {
            return maxRetryAfter;
        }
        return retryAfter;
    }
}