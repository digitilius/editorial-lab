// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

import com.digitilius.editoriallab.checks.exception.RetryableCheckBlockException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class Step39CheckBlockRetryPolicyTest {

    @Test
    void transientDelaysFollowConsecutiveFailures() {
        CheckBlockWorkerProperties properties = new CheckBlockWorkerProperties();
        properties.setTransientRetryDelays(List.of(
                Duration.ofSeconds(10),
                Duration.ofMinutes(1),
                Duration.ofMinutes(5)));
        CheckBlockRetryPolicy policy = new CheckBlockRetryPolicy(properties);

        assertThat(policy.delayAfterFailure(1, RetryableCheckBlockException.RetryKind.TRANSIENT))
                .isEqualTo(Duration.ofSeconds(10));
        assertThat(policy.delayAfterFailure(2, RetryableCheckBlockException.RetryKind.TRANSIENT))
                .isEqualTo(Duration.ofMinutes(1));
        assertThat(policy.delayAfterFailure(3, RetryableCheckBlockException.RetryKind.TRANSIENT))
                .isEqualTo(Duration.ofMinutes(5));
    }
}