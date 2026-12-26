// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.schedule;

import java.time.Instant;

/** Supplies {@link Instant#now()} for scheduled office-process ticks (overridable in tests). */
@FunctionalInterface
public interface ScheduledProcessClock {

    Instant instant();
}