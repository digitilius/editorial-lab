// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

public enum CheckRunAdminOperationResult {
    SUCCESS,
    RUN_NOT_FAILED,
    RUN_NOT_FOUND,
    QUEUE_JOB_NOT_FOUND,
    QUEUE_JOB_PICKED,
    QUEUE_JOB_NOT_RETRYABLE,
    SCHEDULER_DISABLED,
    NOTHING_TO_RETRY
}
