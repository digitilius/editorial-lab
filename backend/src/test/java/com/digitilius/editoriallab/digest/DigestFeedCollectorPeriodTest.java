// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class DigestFeedCollectorPeriodTest {

    @Test
    void periodFilterKeepsUndatedAndInRange() {
        OffsetDateTime start = OffsetDateTime.parse("2024-12-01T00:00:00Z");
        OffsetDateTime end = OffsetDateTime.parse("2024-12-07T23:59:59Z");
        assertThat(DigestFeedCollector.withinPeriod(null, start, end)).isTrue();
        assertThat(DigestFeedCollector.withinPeriod(start.plusDays(1), start, end)).isTrue();
        assertThat(DigestFeedCollector.withinPeriod(start.minusSeconds(1), start, end)).isFalse();
        assertThat(DigestFeedCollector.withinPeriod(end.plusSeconds(1), start, end)).isFalse();
    }
}