// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

import com.digitilius.editoriallab.checks.engine.CheckBlockWorkerService;
import com.digitilius.editoriallab.checks.exception.RetryableCheckBlockException;
import com.github.kagkarlsson.scheduler.task.ExecutionComplete;
import com.github.kagkarlsson.scheduler.task.ExecutionOperations;
import com.github.kagkarlsson.scheduler.task.FailureHandler;
import io.jmix.core.security.SystemAuthenticator;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class CheckBlockFailureHandler implements FailureHandler<byte[]> {

    private static final Logger log = LoggerFactory.getLogger(CheckBlockFailureHandler.class);

    private final CheckBlockJobPayloadCodec codec;
    private final CheckBlockWorkerService workerService;
    private final CheckBlockRetryPolicy retryPolicy;
    private final CheckBlockWorkerProperties properties;
    private final SystemAuthenticator systemAuthenticator;

    public CheckBlockFailureHandler(
            CheckBlockJobPayloadCodec codec,
            CheckBlockWorkerService workerService,
            CheckBlockRetryPolicy retryPolicy,
            CheckBlockWorkerProperties properties,
            SystemAuthenticator systemAuthenticator) {
        this.codec = codec;
        this.workerService = workerService;
        this.retryPolicy = retryPolicy;
        this.properties = properties;
        this.systemAuthenticator = systemAuthenticator;
    }

    @Override
    public void onFailure(ExecutionComplete executionComplete, ExecutionOperations<byte[]> executionOperations) {
        Throwable cause =
                executionComplete.getCause().orElse(null);
        Object rawPayload = executionComplete.getExecution().taskInstance.getData();
        byte[] payload = rawPayload instanceof byte[] bytes ? bytes : new byte[0];
        CheckBlockJobPayload job = codec.decode(payload);
        int consecutiveFailures = executionComplete.getExecution().consecutiveFailures;

        if (cause instanceof RetryableCheckBlockException retryable) {
            int max = maxRetries(retryable.kind());
            if (consecutiveFailures <= max) {
                Instant nextRun = Instant.now()
                        .plus(retryPolicy.delayAfterFailure(consecutiveFailures, retryable.kind()));
                executionOperations.reschedule(executionComplete, nextRun);
                return;
            }
        }

        executionOperations.stop();
        String message = cause == null ? "Check block job failed" : cause.getMessage();
        log.warn(
                "Check block job exhausted retries runId={}, blockId={}, failures={}: {}",
                job.checkRunId(),
                job.blockDescriptorId(),
                consecutiveFailures,
                message);
        systemAuthenticator.withSystem(() -> {
            workerService.markBlockFailed(
                    job.checkRunId(), job.blockDescriptorId(), message, true);
            return null;
        });
    }

    private int maxRetries(RetryableCheckBlockException.RetryKind kind) {
        return kind == RetryableCheckBlockException.RetryKind.TRANSIENT
                ? properties.getMaxTransientRetries()
                : properties.getMaxInvalidOutputRetries();
    }
}