// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineConflictException;
import com.digitilius.editoriallab.process.EngineException;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.process.EngineNotFoundException;
import com.digitilius.editoriallab.process.EngineProperties;
import com.digitilius.editoriallab.process.EngineUnavailableException;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Polls the engine for external worker jobs and dispatches them to {@link ExternalJobHandler} beans.
 *
 * <p>Scheduling uses Spring {@code @Scheduled} with property-driven {@code fixedDelay}, guarded by
 * {@link EngineWorkerProperties#isEnabled()} and {@link EngineProperties#isEnabled()}, mirroring
 * {@link com.digitilius.editoriallab.process.ProcessReconciler}. The check-block queue uses db-scheduler
 * ({@code CheckBlockSchedulerConfiguration}); db-scheduler adds no value for external-job polling and stays
 * {@code db-scheduler.enabled=false} in tests.
 *
 * <p>Acquire is the distributed lock ({@link EngineWorkerProperties#getLockDuration()} + resolved worker id);
 * only the locking worker may {@link EngineClient#complete} or {@link EngineClient#fail}.
 *
 * <p>On retryable handler failure, {@code fail} receives {@code retries} equal to the count <em>after</em> this
 * failure ({@code max(0, remainingRetries() - 1)} per the host REST API). Permanent failures and missing tenant
 * use {@code retries=0} (dead letter, no async retry).
 */
@Component
class ExternalJobRunner {

    static final String MISSING_TENANT_MESSAGE = "missing tenantId on external job";

    private static final Logger log = LoggerFactory.getLogger(ExternalJobRunner.class);

    private final EngineProperties engineProperties;
    private final EngineWorkerProperties workerProperties;
    private final EngineClient engineClient;
    private final ExternalJobHandlerRegistry registry;
    private final SystemAuthenticator systemAuthenticator;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile String resolvedWorkerId;

    ExternalJobRunner(EngineProperties engineProperties,
                      EngineWorkerProperties workerProperties,
                      EngineClient engineClient,
                      ExternalJobHandlerRegistry registry,
                      SystemAuthenticator systemAuthenticator) {
        this.engineProperties = engineProperties;
        this.workerProperties = workerProperties;
        this.engineClient = engineClient;
        this.registry = registry;
        this.systemAuthenticator = systemAuthenticator;
    }

    @EventListener(ApplicationReadyEvent.class)
    void logRegistration() {
        if (!engineProperties.isEnabled() || !workerProperties.isEnabled()) {
            return;
        }
        if (registry.isEmpty()) {
            log.info("External worker runner: no handlers registered");
        } else {
            log.info("External worker runner: registered topics {}", registry.topics());
        }
    }

    @Scheduled(
            fixedDelayString = "${editorial.engine.worker.poll-interval:PT5S}",
            initialDelayString = "${editorial.engine.worker.poll-interval:PT5S}")
    void poll() {
        if (engineProperties.isEnabled() && workerProperties.isEnabled() && !registry.isEmpty()) {
            pollOnce();
        }
    }

    /** One poll cycle; skipped when another cycle is still running. Package-private for tests. */
    void pollOnce() {
        if (!engineProperties.isEnabled() || !workerProperties.isEnabled() || registry.isEmpty()) {
            return;
        }
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            String workerId = workerId();
            for (String topic : registry.topics()) {
                List<EngineExternalJob> jobs;
                try {
                    jobs = engineClient.acquire(
                            topic,
                            workerProperties.getLockDuration(),
                            workerProperties.getBatchSize(),
                            workerId);
                } catch (EngineUnavailableException e) {
                    log.warn("External worker acquire aborted: {}", e.getMessage());
                    return;
                } catch (EngineException e) {
                    log.warn("External worker acquire failed for topic {}: {}", topic, e.getMessage());
                    continue;
                }
                ExternalJobHandler handler = registry.require(topic);
                for (EngineExternalJob job : jobs) {
                    processJob(topic, handler, job, workerId);
                }
            }
        } finally {
            running.set(false);
        }
    }

    private void processJob(String topic, ExternalJobHandler handler, EngineExternalJob job, String workerId) {
        String jobId = job.id();
        String elementId = job.elementId();
        String tenantId = job.tenantId();
        try {
            if (tenantId == null) {
                log.warn(
                        "External job topic={} jobId={} elementId={} tenantId={} outcome={}",
                        topic,
                        jobId,
                        elementId,
                        null,
                        "missing_tenant");
                failQuietly(jobId, workerId, MISSING_TENANT_MESSAGE, 0, null);
                return;
            }
            ExternalJobContextImpl context = new ExternalJobContextImpl(job, workerProperties);
            try {
                ExternalJobResult result;
                try {
                    result = systemAuthenticator.withSystem(() -> invoke(handler, context));
                } catch (HandlerFailure failure) {
                    throw failure.cause();
                }
                try {
                    engineClient.complete(jobId, workerId, result.variables());
                    log.info(
                            "External job topic={} jobId={} elementId={} tenantId={} outcome={}",
                            topic,
                            jobId,
                            elementId,
                            tenantId,
                            "completed");
                    invokeAfterComplete(handler, context, topic, jobId, elementId, tenantId);
                } catch (EngineConflictException e) {
                    log.warn(
                            "External job topic={} jobId={} elementId={} tenantId={} outcome={}",
                            topic,
                            jobId,
                            elementId,
                            tenantId,
                            "complete_conflict");
                } catch (EngineNotFoundException e) {
                    log.warn(
                            "External job topic={} jobId={} elementId={} tenantId={} outcome={}",
                            topic,
                            jobId,
                            elementId,
                            tenantId,
                            "complete_not_found");
                } catch (EngineException e) {
                    // The engine could not be reached to complete: do not burn a retry, the lock expires and the job is re-acquired.
                    log.warn(
                            "External job topic={} jobId={} elementId={} tenantId={} outcome={}: {}",
                            topic,
                            jobId,
                            elementId,
                            tenantId,
                            "complete_failed",
                            e.getMessage());
                }
            } catch (ExternalJobPermanentFailureException e) {
                log.info(
                        "External job topic={} jobId={} elementId={} tenantId={} outcome={}",
                        topic,
                        jobId,
                        elementId,
                        tenantId,
                        "failed_permanent");
                failQuietly(jobId, workerId, failureMessage(e), 0, null);
            } catch (Exception e) {
                String outcome = e instanceof IllegalStateException ? "handler_error" : "failed_retryable";
                log.info(
                        "External job topic={} jobId={} elementId={} tenantId={} outcome={}",
                        topic,
                        jobId,
                        elementId,
                        tenantId,
                        outcome);
                int retriesAfter = Math.max(0, context.remainingRetries() - 1);
                failQuietly(
                        jobId,
                        workerId,
                        failureMessage(e),
                        retriesAfter,
                        workerProperties.getRetryTimeout());
            }
        } catch (Exception e) {
            log.error(
                    "External job topic={} jobId={} elementId={} tenantId={} outcome={}",
                    topic,
                    jobId,
                    elementId,
                    tenantId,
                    "handler_error");
            int remaining = job.retries() != null ? job.retries() : workerProperties.getDefaultRetries();
            failQuietly(
                    jobId,
                    workerId,
                    failureMessage(e),
                    Math.max(0, remaining - 1),
                    workerProperties.getRetryTimeout());
        }
    }

    private static ExternalJobResult invoke(ExternalJobHandler handler, ExternalJobContext context) {
        try {
            return handler.handle(context);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new HandlerFailure(e);
        }
    }

    /** Carries a checked handler exception through {@code SystemAuthenticator.withSystem}. */
    private static final class HandlerFailure extends RuntimeException {

        HandlerFailure(Exception cause) {
            super(cause);
        }

        Exception cause() {
            return (Exception) getCause();
        }
    }

    private void invokeAfterComplete(
            ExternalJobHandler handler,
            ExternalJobContext context,
            String topic,
            String jobId,
            String elementId,
            String tenantId) {
        try {
            systemAuthenticator.withSystem(() -> {
                handler.afterComplete(context);
                return null;
            });
        } catch (Exception e) {
            log.warn(
                    "External job afterComplete failed topic={} jobId={} elementId={} tenantId={}: {}",
                    topic,
                    jobId,
                    elementId,
                    tenantId,
                    e.getMessage());
        }
    }

    private void failQuietly(
            String jobId,
            String workerId,
            String errorMessage,
            int retries,
            Duration retryTimeout) {
        try {
            engineClient.fail(jobId, workerId, errorMessage, retries, retryTimeout);
        } catch (EngineException e) {
            log.warn("External job fail rejected jobId={}: {}", jobId, e.getMessage());
        }
    }

    private static String failureMessage(Exception e) {
        String message = e.getMessage();
        if (message != null && !message.isBlank()) {
            return message;
        }
        return e.getClass().getSimpleName();
    }

    private String workerId() {
        String existing = resolvedWorkerId;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (resolvedWorkerId == null) {
                resolvedWorkerId = WorkerIdResolver.resolve(workerProperties.getWorkerId());
            }
            return resolvedWorkerId;
        }
    }
}