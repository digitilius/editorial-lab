// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

/** Executes one queued check-block job (db-scheduler task data is {@code byte[]}). */
public interface CheckBlockJobHandler {

    void execute(byte[] payload, int consecutiveFailures);
}