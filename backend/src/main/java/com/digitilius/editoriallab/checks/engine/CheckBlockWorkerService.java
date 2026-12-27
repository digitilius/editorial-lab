// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.checks.exception.BlockSkipException;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.exception.InvalidOutputException;
import com.digitilius.editoriallab.checks.exception.QuotaExceededException;
import com.digitilius.editoriallab.checks.exception.RetryableCheckBlockException;
import com.digitilius.editoriallab.checks.exception.TransientCheckException;
import com.digitilius.editoriallab.checks.input.CheckInputService;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.PromptVersionRef;
import com.digitilius.editoriallab.checks.queue.CheckBlockWorkerProperties;
import com.digitilius.editoriallab.checks.registry.CheckBlockRegistry;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.llm.LlmErrorSummary;
import com.digitilius.editoriallab.llm.LlmGateway;
import io.jmix.core.security.SystemAuthenticator;
import com.digitilius.editoriallab.service.EventLog;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service("editlab_CheckBlockWorkerService")
public class CheckBlockWorkerService {

    private static final Logger log = LoggerFactory.getLogger(CheckBlockWorkerService.class);

    private final CheckRunLifecycle lifecycle;
    private final CheckBlockRegistry registry;
    private final CheckInputService checkInputService;
    private final BlockResultValidator validator;
    private final CheckBlockWorkerProperties workerProperties;
    private final LlmGateway llmGateway;
    private final EventLog eventLog;
    private final SystemAuthenticator systemAuthenticator;
    private final ExecutorService blockExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public CheckBlockWorkerService(
            CheckRunLifecycle lifecycle,
            CheckBlockRegistry registry,
            CheckInputService checkInputService,
            BlockResultValidator validator,
            CheckBlockWorkerProperties workerProperties,
            LlmGateway llmGateway,
            EventLog eventLog,
            SystemAuthenticator systemAuthenticator) {
        this.lifecycle = lifecycle;
        this.registry = registry;
        this.checkInputService = checkInputService;
        this.validator = validator;
        this.workerProperties = workerProperties;
        this.llmGateway = llmGateway;
        this.eventLog = eventLog;
        this.systemAuthenticator = systemAuthenticator;
    }

    public void executeBlock(UUID runId, String blockDescriptorId, int consecutiveFailures) {
        CheckRunLifecycle.PrepareResult prepared = lifecycle.prepareBlockExecution(runId, eventLog);
        if (prepared.outcome() == CheckRunLifecycle.PrepareOutcome.MISSING) {
            log.error("Check block job for missing CheckRun {}", runId);
            return;
        }
        if (prepared.outcome() == CheckRunLifecycle.PrepareOutcome.SKIP) {
            return;
        }

        CheckRun run = prepared.run();
        CheckType checkType = run.getCheckType();
        List<String> expectedBlockIds = CheckRunScheduling.scheduledBlockDescriptorIds(
                checkType, run.getScope(), CheckRunScheduling.changedBlockIds(run), registry);

        var blockOpt = registry.findById(blockDescriptorId);
        if (blockOpt.isEmpty()) {
            markBlockFailed(runId, blockDescriptorId, "Unknown block: " + blockDescriptorId, false, expectedBlockIds);
            return;
        }

        CheckBlock block = blockOpt.get();
        BlockDescriptor descriptor = block.descriptor();
        CheckInput base = checkInputService.build(runId);
        CheckInput input = base;
        if (!descriptor.promptCodes().isEmpty()) {
            Map<String, PromptVersionRef> prompts = systemAuthenticator.withSystem(
                    () -> checkInputService.tryResolvePrompts(descriptor.promptCodes(), base.officeId()));
            if (prompts == null) {
                lifecycle.completeBlockSkipped(
                        runId,
                        blockDescriptorId,
                        CheckRunReportService.SKIPPED_NO_PROMPT,
                        expectedBlockIds,
                        eventLog);
                return;
            }
            input = base.withPrompts(prompts);
        }

        try {
            BlockResult result = runWithTimeout(block, input, run, descriptor);
            BlockResultValidator.ValidatedBlockOutput output = validator.validate(result, input);
            lifecycle.completeBlockSuccess(runId, blockDescriptorId, output, expectedBlockIds, eventLog);
        } catch (TransientCheckException e) {
            handleRetryable(e, consecutiveFailures, workerProperties.getMaxTransientRetries(), runId, blockDescriptorId,
                    expectedBlockIds, RetryableCheckBlockException.RetryKind.TRANSIENT);
        } catch (InvalidOutputException e) {
            handleRetryable(e, consecutiveFailures, workerProperties.getMaxInvalidOutputRetries(), runId,
                    blockDescriptorId, expectedBlockIds, RetryableCheckBlockException.RetryKind.INVALID_OUTPUT);
        } catch (QuotaExceededException e) {
            markRunFailedQuota(runId, e.getMessage() == null ? "quota exceeded" : e.getMessage());
        } catch (BlockSkipException e) {
            lifecycle.completeBlockSkipped(
                    runId, blockDescriptorId, e.blockStatus(), expectedBlockIds, eventLog);
        } catch (CheckBlockException e) {
            logFailureDetail(runId, blockDescriptorId, e);
            markBlockFailed(runId, blockDescriptorId, e.getMessage(), true, expectedBlockIds);
        } catch (RuntimeException e) {
            logFailureDetail(runId, blockDescriptorId, e);
            markBlockFailed(runId, blockDescriptorId, e.getMessage(), true, expectedBlockIds);
        }
    }

    public void markBlockFailed(
            UUID runId, String blockDescriptorId, String error, boolean logStack, List<String> expectedBlockIds) {
        if (logStack && error != null) {
            log.warn("Check block {} failed for run {}: {}", blockDescriptorId, runId, error);
        }
        if (expectedBlockIds == null) {
            expectedBlockIds = expectedIds(runId);
        }
        lifecycle.completeBlockFailure(runId, blockDescriptorId, error, Map.of(), expectedBlockIds, eventLog);
    }

    public void markBlockFailed(UUID runId, String blockDescriptorId, String error, boolean logStack) {
        markBlockFailed(runId, blockDescriptorId, error, logStack, expectedIds(runId));
    }

    public void markRunFailedQuota(UUID runId, String message) {
        lifecycle.markRunFailedQuota(runId, message, eventLog);
    }

    private void handleRetryable(
            CheckBlockException cause,
            int consecutiveFailures,
            int maxRetries,
            UUID runId,
            String blockDescriptorId,
            List<String> expectedBlockIds,
            RetryableCheckBlockException.RetryKind kind)
            throws RetryableCheckBlockException {
        if (consecutiveFailures >= maxRetries) {
            markBlockFailed(runId, blockDescriptorId, cause.getMessage(), false, expectedBlockIds);
            return;
        }
        throw new RetryableCheckBlockException(cause, kind);
    }

    private BlockResult runWithTimeout(
            CheckBlock block, CheckInput input, CheckRun run, BlockDescriptor descriptor) throws CheckBlockException {
        var context = DefaultBlockContext.forRun(
                run,
                descriptor,
                llmGateway,
                Clock.systemUTC(),
                () -> {
                    CheckRunStatus status = lifecycle.currentStatus(run.getId());
                    return status == CheckRunStatus.FAILED
                            || status == CheckRunStatus.DONE
                            || status == CheckRunStatus.OUTDATED;
                });
        long timeoutMs = descriptor.timeout().toMillis();
        // The block runs on a virtual thread that does not inherit the caller's security context,
        // and ctx.cancelled() reads the run status through DataManager. Run the block as system.
        Future<BlockResult> future =
                blockExecutor.submit(() -> systemAuthenticator.withSystem(() -> {
                    try {
                        return block.run(input, context);
                    } catch (CheckBlockException e) {
                        throw new BlockExecutionRuntimeException(e);
                    }
                }));
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new TransientCheckException("Block timeout");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof CheckBlockException checkBlockException) {
                throw checkBlockException;
            }
            if (cause instanceof BlockExecutionRuntimeException wrapped) {
                throw wrapped.checked();
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new CheckBlockException(
                    cause == null ? "Block execution failed" : cause.getMessage(), cause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransientCheckException("Block interrupted", e);
        }
    }

    private List<String> expectedIds(UUID runId) {
        return lifecycle.expectedBlockDescriptorIds(runId, registry);
    }

    private void logFailureDetail(UUID runId, String blockDescriptorId, Throwable failure) {
        String errorDetail = LlmErrorSummary.summarize(failure);
        if (!errorDetail.isBlank()) {
            log.warn(
                    "Check block {} failed for run {} errorDetail={}",
                    blockDescriptorId,
                    runId,
                    errorDetail);
        }
    }

    /** Carries a checked {@link CheckBlockException} out of the system-authenticated block task. */
    private static final class BlockExecutionRuntimeException extends RuntimeException {

        private final CheckBlockException checked;

        private BlockExecutionRuntimeException(CheckBlockException checked) {
            super(checked);
            this.checked = checked;
        }

        private CheckBlockException checked() {
            return checked;
        }
    }
}
