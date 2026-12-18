// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.scheduler;

import java.time.Instant;

/**
 * Thin façade for enqueueing application work on db-scheduler. Check engine workers and periodic jobs
 * (e.g. #95) should depend on this interface rather than on db-scheduler types directly.
 */
public interface ApplicationTaskEnqueue {

    /**
     * Schedules a one-off execution. {@code taskName} must match a registered db-scheduler {@code Task} bean;
     * {@code taskInstanceId} is the idempotency key (for checks: {@code runId} + block id).
     *
     * @throws IllegalStateException if db-scheduler is disabled ({@code db-scheduler.enabled=false})
     * @throws IllegalArgumentException if {@code taskName} is unknown or its data type is not {@code byte[]}
     */
    void scheduleOneTime(String taskName, String taskInstanceId, byte[] payload, Instant executeAt);
}