// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

/**
 * Outcome of correlating a BPMN message to a running process instance.
 */
public enum MessageCorrelationResult {
    DELIVERED,
    NO_WAITING_EXECUTION,
    NO_PROCESS_INSTANCE
}