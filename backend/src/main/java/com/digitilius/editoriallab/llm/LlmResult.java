// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import java.time.Duration;
import java.util.UUID;

/** Result of a synchronous gateway call (constructed by the implementation in track 4.3). */
public record LlmResult<T>(
        T value,
        UUID promptVersionId,
        UUID connectionId,
        String model,
        int inputTokens,
        int outputTokens,
        boolean fromCache,
        Duration latency) {}