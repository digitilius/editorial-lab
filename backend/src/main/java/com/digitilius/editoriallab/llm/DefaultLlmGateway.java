// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.service.ByokKeyFailedNotifier;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.runtime.LlmUsage;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Synchronous {@link LlmGateway} implementation. Conversation {@linkplain com.digitilius.editoriallab.llm.ChatTurn
 * history} is flattened into the user prompt because the add-on client supports only {@code system} + {@code user}
 * messages (see {@link ChatHistoryFormatter}). {@code maxOutputTokens} on {@link LlmRequest} is ignored in this track.
 *
 * <p>Production add-on tuning: {@code digitilius.llm.retry.max-attempts=1} and {@code digitilius.llm.timeout.read=120s}
 * in {@code application.properties} so only this gateway owns retry semantics.
 */
@Component
public class DefaultLlmGateway implements LlmGateway {

    static final String OUTPUT_SCHEMA_REQUIRED = "outputSchemaRequired";
    static final String QUOTA_DENIED = "quotaDenied";
    static final String STREAM_OUTPUT_UNSUPPORTED = "streamOutputUnsupported";
    static final String TRANSIENT_EXHAUSTED = "transientExhausted";

    private static final Logger LOG = LoggerFactory.getLogger(DefaultLlmGateway.class);

    private static final int MAX_TRANSIENT_ATTEMPTS = 3;

    private final PromptRegistry promptRegistry;
    private final ConnectionResolver connectionResolver;
    private final QuotaHook quotaHook;
    private final ModelSelector modelSelector;
    private final ModelInvoker modelInvoker;
    private final StructuredOutputPipeline structuredOutputPipeline;
    private final LlmErrorClassifier errorClassifier;
    private final TransientRetryPolicy retryPolicy;
    private final UsageRecordWriter usageRecordWriter;
    private final LlmAttemptLogger attemptLogger;
    private final Sleeper sleeper;
    private final Clock clock;
    private final LlmStreamProperties streamProperties;
    private final ByokKeyFailedNotifier byokKeyFailedNotifier;

    public DefaultLlmGateway(
            PromptRegistry promptRegistry,
            ConnectionResolver connectionResolver,
            QuotaHook quotaHook,
            ModelSelector modelSelector,
            ModelInvoker modelInvoker,
            StructuredOutputPipeline structuredOutputPipeline,
            LlmErrorClassifier errorClassifier,
            LlmRetryProperties retryProperties,
            UsageRecordWriter usageRecordWriter,
            LlmAttemptLogger attemptLogger,
            Sleeper sleeper,
            Clock clock,
            LlmStreamProperties streamProperties,
            ByokKeyFailedNotifier byokKeyFailedNotifier) {
        this.promptRegistry = promptRegistry;
        this.connectionResolver = connectionResolver;
        this.quotaHook = quotaHook;
        this.modelSelector = modelSelector;
        this.modelInvoker = modelInvoker;
        this.structuredOutputPipeline = structuredOutputPipeline;
        this.errorClassifier = errorClassifier;
        this.retryPolicy = new TransientRetryPolicy(retryProperties);
        this.usageRecordWriter = usageRecordWriter;
        this.attemptLogger = attemptLogger;
        this.sleeper = sleeper;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.streamProperties = streamProperties == null ? new LlmStreamProperties() : streamProperties;
        this.byokKeyFailedNotifier = byokKeyFailedNotifier;
    }

    @Override
    public <T> LlmResult<T> call(CallContext ctx, LlmRequest<T> req) throws LlmException {
        Objects.requireNonNull(ctx, "ctx");
        Objects.requireNonNull(req, "req");
        Instant callStart = clock.instant();
        validateRequest(req);
        PreparedLlmCall prepared = prepareInvocation(ctx, req);
        PromptVersion promptVersion = prepared.promptVersion();
        ResolvedConnection resolved = prepared.resolved();
        String effectiveModel = prepared.effectiveModel();
        LlmConnectionSnapshot snapshotForCall = prepared.snapshot();
        String systemPrompt = prepared.systemPrompt();
        String userPrompt = prepared.userPrompt();

        AtomicInteger nextAttempt = new AtomicInteger(1);
        SuccessfulInvocation primary = invokeWithTransientRetries(
                ctx,
                resolved,
                promptVersion,
                snapshotForCall,
                systemPrompt,
                userPrompt,
                effectiveModel,
                req.promptCode(),
                nextAttempt);
        if (req.outputType() == String.class) {
            @SuppressWarnings("unchecked")
            T value = (T) primary.result().content();
            return buildResult(ctx, promptVersion, resolved, primary, value, effectiveModel, callStart);
        }

        String rawPrimary = primary.result().content();
        var converted = structuredOutputPipeline.tryConvert(rawPrimary, req.outputSchema(), req.outputType());
        if (converted.isPresent()) {
            return buildResult(ctx, promptVersion, resolved, primary, converted.get(), effectiveModel, callStart);
        }

        SuccessfulInvocation repair = invokeRepair(
                ctx,
                resolved,
                promptVersion,
                snapshotForCall,
                req,
                systemPrompt,
                rawPrimary,
                effectiveModel,
                req.promptCode(),
                nextAttempt);
        String rawRepair = repair.result().content();
        var repaired = structuredOutputPipeline.tryConvert(rawRepair, req.outputSchema(), req.outputType());
        if (repaired.isPresent()) {
            return buildResult(ctx, promptVersion, resolved, repair, repaired.get(), effectiveModel, callStart);
        }
        throw new InvalidOutputException("Model output did not match the required JSON schema after repair");
    }

    @Override
    public LlmStream stream(CallContext ctx, LlmRequest<String> req) throws LlmException {
        Objects.requireNonNull(ctx, "ctx");
        Objects.requireNonNull(req, "req");
        validateRequest(req);
        if (req.outputType() != String.class) {
            throw new LlmException(STREAM_OUTPUT_UNSUPPORTED, "Streaming requires plain text output type");
        }
        PreparedLlmCall prepared = prepareInvocation(ctx, req);
        return new DefaultLlmStream(
                prepared,
                modelInvoker,
                usageRecordWriter,
                errorClassifier,
                attemptLogger,
                byokKeyFailedNotifier,
                clock,
                streamProperties.getTimeout());
    }

    private <T> PreparedLlmCall prepareInvocation(CallContext ctx, LlmRequest<T> req) throws LlmException {
        PromptVersion promptVersion = promptRegistry.approved(req.promptCode(), ctx.officeId());
        ResolvedConnection resolved =
                connectionResolver.resolve(ctx.officeId(), ctx.purpose(), req.modelHint());
        if (quotaHook.canSpend(ctx.officeId(), ctx.purpose(), resolved.ownKey()) == QuotaDecision.DENY) {
            throw new LlmException(QUOTA_DENIED, "Quota denied for model usage");
        }
        String effectiveModel = modelSelector.effectiveModel(
                req.modelHint(), promptVersion.getModel(), resolved.snapshot());
        LlmConnectionSnapshot snapshotForCall =
                SnapshotWithModel.apply(resolved.snapshot(), effectiveModel);
        String rendered = PromptTemplateRenderer.render(promptVersion.getText(), req.vars());
        String userPrompt = appendPromptSuffix(ChatHistoryFormatter.prependHistory(req.history(), rendered), req.promptSuffix());
        String systemPrompt = systemPrompt(req);
        return new PreparedLlmCall(
                ctx, resolved, promptVersion, snapshotForCall, systemPrompt, userPrompt, effectiveModel, req.promptCode());
    }

    private static <T> void validateRequest(LlmRequest<T> req) throws LlmException {
        if (req.outputType() != String.class && req.outputSchema() == null) {
            throw new LlmException(OUTPUT_SCHEMA_REQUIRED, "outputSchema is required for structured output");
        }
    }

    private static String appendPromptSuffix(String userPrompt, @Nullable String promptSuffix) {
        if (promptSuffix == null || promptSuffix.isBlank()) {
            return userPrompt;
        }
        return userPrompt + "\n\n" + promptSuffix.trim();
    }

    private static <T> @Nullable String systemPrompt(LlmRequest<T> req) {
        if (req.outputType() == String.class) {
            return null;
        }
        return "Respond with a single JSON object only, with no prose or markdown. "
                + "The JSON must match the schema below:\n"
                + req.outputSchema().canonicalJson();
    }

    private SuccessfulInvocation invokeRepair(
            CallContext ctx,
            ResolvedConnection resolved,
            PromptVersion promptVersion,
            LlmConnectionSnapshot snapshot,
            LlmRequest<?> req,
            String jsonSystemPrompt,
            String previousContent,
            String effectiveModel,
            String promptCode,
            AtomicInteger nextAttempt) throws LlmException {
        List<String> errors = structuredOutputPipeline.validationErrors(previousContent, req.outputSchema());
        String repairUser = buildRepairUserPrompt(previousContent, errors);
        return invokeOnce(
                ctx,
                resolved,
                promptVersion,
                snapshot,
                jsonSystemPrompt,
                repairUser,
                effectiveModel,
                promptCode,
                nextAttempt.getAndIncrement(),
                false);
    }

    private static String buildRepairUserPrompt(String previousContent, List<String> errors) {
        StringBuilder text = new StringBuilder();
        text.append("Fix the JSON response. Return only valid JSON matching the schema.\n\n");
        text.append("Previous assistant response:\n").append(previousContent).append("\n\nValidation errors:\n");
        for (String error : errors) {
            text.append("- ").append(error).append('\n');
        }
        return text.toString();
    }

    private SuccessfulInvocation invokeWithTransientRetries(
            CallContext ctx,
            ResolvedConnection resolved,
            PromptVersion promptVersion,
            LlmConnectionSnapshot snapshot,
            String systemPrompt,
            String userPrompt,
            String effectiveModel,
            String promptCode,
            AtomicInteger nextAttempt) throws LlmException {
        LlmException lastFailure = null;
        for (int transientTry = 1; transientTry <= MAX_TRANSIENT_ATTEMPTS; transientTry++) {
            int attempt = nextAttempt.getAndIncrement();
            try {
                return invokeOnce(
                        ctx,
                        resolved,
                        promptVersion,
                        snapshot,
                        systemPrompt,
                        userPrompt,
                        effectiveModel,
                        promptCode,
                        attempt,
                        true);
            } catch (LlmException failure) {
                lastFailure = failure;
                if (transientTry >= MAX_TRANSIENT_ATTEMPTS) {
                    break;
                }
                LlmErrorClassifier.Outcome outcome = errorClassifier.classify(failure, resolved.ownKey());
                if (outcome.kind() != LlmErrorClassifier.OutcomeKind.TRANSIENT) {
                    throw failure;
                }
                Duration sleep = retryPolicy.sleepAfterFailedAttempt(transientTry, outcome.retryAfter());
                try {
                    sleeper.sleep(sleep);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new TransientLlmException(
                            TRANSIENT_EXHAUSTED, "Interrupted while waiting to retry", interrupted);
                }
            }
        }
        throw new TransientLlmException(
                TRANSIENT_EXHAUSTED, "Transient model failures exhausted", lastFailure);
    }

    private SuccessfulInvocation invokeOnce(
            CallContext ctx,
            ResolvedConnection resolved,
            PromptVersion promptVersion,
            LlmConnectionSnapshot snapshot,
            String systemPrompt,
            String userPrompt,
            String effectiveModel,
            String promptCode,
            int attempt,
            boolean allowTransientRetries) throws LlmException {
        ModelInvocationResult invocation;
        try {
            invocation = modelInvoker.invoke(snapshot, systemPrompt, userPrompt);
        } catch (RuntimeException failure) {
            LlmErrorClassifier.Outcome outcome = errorClassifier.classify(failure, resolved.ownKey());
            String errorCode = LlmGatewaySupport.loggableErrorCode(outcome);
            Duration latency = Duration.ZERO;
            safeRecord(ctx, attempt, () -> usageRecordWriter.write(
                    ctx, resolved, promptVersion, attempt, null, false, errorCode, latency, false,
                    systemPrompt, userPrompt, null, effectiveModel));
            attemptLogger.logFailure(
                    ctx.correlationId(),
                    ctx.officeId(),
                    ctx.purpose(),
                    promptCode,
                    LlmAttemptLogger.promptVersionNumber(promptVersion),
                    effectiveModel,
                    0,
                    0,
                    latency,
                    attempt,
                    errorCode,
                    LlmErrorSummary.summarize(failure));
            LlmException mapped = mapOutcome(outcome, failure, allowTransientRetries);
            if (outcome.kind() == LlmErrorClassifier.OutcomeKind.BYOK_AUTH) {
                byokKeyFailedNotifier.onByokAuthFailure(ctx.officeId(), resolved);
            }
            throw mapped;
        }

        TokenAccounting tokens = tokensFrom(invocation, systemPrompt, userPrompt, invocation.content());
        safeRecord(ctx, attempt, () -> usageRecordWriter.write(
                ctx,
                resolved,
                promptVersion,
                attempt,
                invocation.usage(),
                true,
                null,
                invocation.callLatency(),
                tokens.estimated(),
                systemPrompt,
                userPrompt,
                invocation.content(),
                effectiveModel));
        attemptLogger.logSuccess(
                ctx.correlationId(),
                ctx.officeId(),
                ctx.purpose(),
                promptCode,
                LlmAttemptLogger.promptVersionNumber(promptVersion),
                modelName(invocation, effectiveModel),
                tokens.input(),
                tokens.output(),
                invocation.callLatency(),
                attempt);
        return new SuccessfulInvocation(invocation, attempt, tokens.input(), tokens.output(), tokens.estimated());
    }

    /** Accounting is best-effort: a failed UsageRecord write never fails the model call (ids and code only in the log). */
    private void safeRecord(CallContext ctx, int attempt, Runnable write) {
        try {
            write.run();
        } catch (RuntimeException writeFailure) {
            LOG.warn("event=usageRecordFailed correlationId={} officeId={} attempt={} errorCode=usageRecordWriteFailed",
                    ctx.correlationId(), ctx.officeId(), attempt);
        }
    }

    private LlmException mapOutcome(
            LlmErrorClassifier.Outcome outcome, Throwable cause, boolean allowTransientRetries) {
        if (outcome.kind() == LlmErrorClassifier.OutcomeKind.TRANSIENT) {
            if (allowTransientRetries) {
                return new TransientLlmException("transientFailure", "Transient model failure", cause);
            }
            return new TransientLlmException(TRANSIENT_EXHAUSTED, "Transient model failure during repair", cause);
        }
        return errorClassifier.toException(outcome, cause);
    }

    private static TokenAccounting tokensFrom(
            ModelInvocationResult invocation, String systemPrompt, String userPrompt, String content) {
        LlmTokenAccounting.TokenCounts counts =
                LlmTokenAccounting.fromUsage(invocation.usage(), systemPrompt, userPrompt, content);
        return new TokenAccounting(counts.input(), counts.output(), counts.estimated());
    }

    private static String modelName(ModelInvocationResult invocation, String fallback) {
        return invocation.model() != null && !invocation.model().isBlank() ? invocation.model() : fallback;
    }

    private <T> LlmResult<T> buildResult(
            CallContext ctx,
            PromptVersion promptVersion,
            ResolvedConnection resolved,
            SuccessfulInvocation success,
            T value,
            String effectiveModel,
            Instant callStart) {
        Duration latency = Duration.between(callStart, clock.instant());
        String model = modelName(success.result(), effectiveModel);
        return new LlmResult<>(
                value,
                promptVersion.getId(),
                resolved.modelConnection().getId(),
                model,
                success.inputTokens(),
                success.outputTokens(),
                false,
                latency);
    }

    private record SuccessfulInvocation(
            ModelInvocationResult result,
            int attempt,
            int inputTokens,
            int outputTokens,
            boolean estimated) {}

    private record TokenAccounting(int input, int output, boolean estimated) {}
}