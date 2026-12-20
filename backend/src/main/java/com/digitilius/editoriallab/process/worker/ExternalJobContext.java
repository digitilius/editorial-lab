// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.process.EngineExternalJob;
import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

/** Read-only view of an acquired external job for handlers. */
public interface ExternalJobContext {

    EngineExternalJob job();

    String jobId();

    String elementId();

    String processInstanceId();

    /** Engine tenant id; same string as process {@code officeId}. */
    @Nullable String tenantId();

    /** {@code UUID.fromString(tenantId())}; only call when {@link #tenantId()} is non-null. */
    UUID officeId();

    /** Process variable {@code articleId} (business key); missing/blank → {@link IllegalStateException}. */
    UUID articleId();

    Map<String, Object> variables();

    /**
     * Retries value from the acquired job, with {@link EngineWorkerProperties#getDefaultRetries()}
     * when the engine omits {@code retries}. See {@link ExternalJobRunner} for how this maps to {@code fail(retries)}.
     */
    int remainingRetries();
}