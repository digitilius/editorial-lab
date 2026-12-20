// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

/**
 * SPI for a BPMN external worker topic ({@code flowable:topic}).
 */
public interface ExternalJobHandler {

    /** Topic name matching BPMN {@code flowable:topic} (e.g. {@code checks.enqueue}). */
    String topic();

    /**
     * Run the acquired job. Normal return → runner calls {@code complete} with {@link ExternalJobResult#variables()}.
     * Any other {@link Exception} → retryable failure unless {@link ExternalJobPermanentFailureException}.
     */
    ExternalJobResult handle(ExternalJobContext context) throws Exception;

    /**
     * Called after the engine accepted {@code complete} for this job, still under system authentication.
     * Default no-op; wave completion (5.5) will use this after enqueue → complete job.
     */
    default void afterComplete(ExternalJobContext context) {
    }
}