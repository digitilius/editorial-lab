// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.service.ByokKeyFailedNotifier;
import online.digitilius.llmconnection.runtime.LlmStreamChunk;
import online.digitilius.llmconnection.runtime.LlmUsage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Gateway-owned streaming wrapper with eager upstream subscribe and unbounded replay of token strings for late
 * subscribers. Accounting and stream INFO logs run on {@link Schedulers#boundedElastic()} only.
 */
final class DefaultLlmStream implements LlmStream {

    static final String STREAM_TIMEOUT = "streamTimeout";

    private static final Logger LOG = LoggerFactory.getLogger(DefaultLlmStream.class);

    private enum TerminalState {
        RUNNING,
        COMPLETED,
        CANCELLED,
        FAILED,
        TIMED_OUT
    }

    private final PreparedLlmCall prepared;
    private final ModelInvoker modelInvoker;
    private final UsageRecordWriter usageRecordWriter;
    private final LlmErrorClassifier errorClassifier;
    private final LlmAttemptLogger attemptLogger;
    private final ByokKeyFailedNotifier byokKeyFailedNotifier;
    private final Clock clock;
    private final Duration streamTimeout;
    private final Instant streamStart;

    private final StringBuilder accumulated = new StringBuilder();
    private final AtomicReference<TerminalState> terminal = new AtomicReference<>(TerminalState.RUNNING);
    private final AtomicBoolean interruptedFlag = new AtomicBoolean(false);

    private final Sinks.Many<String> tokenSink = Sinks.many().replay().all();
    private final Sinks.One<LlmResult<String>> completionSink = Sinks.one();

    @Nullable
    private volatile LlmUsage lastUsage;
    @Nullable
    private volatile String lastModel;

    private volatile Disposable upstreamDisposable;
    private volatile Disposable deadlineDisposable;

    DefaultLlmStream(
            PreparedLlmCall prepared,
            ModelInvoker modelInvoker,
            UsageRecordWriter usageRecordWriter,
            LlmErrorClassifier errorClassifier,
            LlmAttemptLogger attemptLogger,
            ByokKeyFailedNotifier byokKeyFailedNotifier,
            Clock clock,
            Duration streamTimeout) {
        this.prepared = prepared;
        this.modelInvoker = modelInvoker;
        this.usageRecordWriter = usageRecordWriter;
        this.errorClassifier = errorClassifier;
        this.attemptLogger = attemptLogger;
        this.byokKeyFailedNotifier = byokKeyFailedNotifier;
        this.clock = clock;
        this.streamTimeout = streamTimeout;
        this.streamStart = clock.instant();
        scheduleDeadline();
        subscribeUpstream();
    }

    @Override
    public Flux<String> tokens() {
        return tokenSink.asFlux();
    }

    @Override
    public Mono<LlmResult<String>> completion() {
        return completionSink.asMono();
    }

    @Override
    public boolean interrupted() {
        return interruptedFlag.get();
    }

    @Override
    public void cancel() {
        if (!terminal.compareAndSet(TerminalState.RUNNING, TerminalState.CANCELLED)) {
            return;
        }
        interruptedFlag.set(true);
        disposeUpstream();
        cancelDeadline();
        Schedulers.boundedElastic().schedule(this::finalizeCancelled);
    }

    @Override
    public void close() {
        cancel();
    }

    private void subscribeUpstream() {
        Flux<LlmStreamChunk> upstream =
                modelInvoker.stream(prepared.snapshot(), prepared.systemPrompt(), prepared.userPrompt());
        upstreamDisposable = upstream.subscribe(this::onChunk, this::onUpstreamError, this::onUpstreamComplete);
    }

    private void scheduleDeadline() {
        deadlineDisposable = Mono.delay(streamTimeout, Schedulers.parallel()).subscribe(ignored -> onDeadline());
    }

    private void onDeadline() {
        if (!terminal.compareAndSet(TerminalState.RUNNING, TerminalState.TIMED_OUT)) {
            return;
        }
        interruptedFlag.set(false);
        disposeUpstream();
        cancelDeadline();
        Schedulers.boundedElastic().schedule(
                () -> finalizeFailure(new TransientLlmException(STREAM_TIMEOUT, "Stream exceeded time limit"), true));
    }

    private void onChunk(LlmStreamChunk chunk) {
        if (terminal.get() != TerminalState.RUNNING) {
            return;
        }
        String text = chunk.text();
        if (text != null && !text.isEmpty()) {
            accumulated.append(text);
            tokenSink.tryEmitNext(text);
        }
        if (chunk.usage() != null) {
            lastUsage = chunk.usage();
        }
        if (chunk.model() != null && !chunk.model().isBlank()) {
            lastModel = chunk.model();
        }
    }

    private void onUpstreamComplete() {
        if (!terminal.compareAndSet(TerminalState.RUNNING, TerminalState.COMPLETED)) {
            return;
        }
        cancelDeadline();
        Schedulers.boundedElastic().schedule(this::finalizeSuccess);
    }

    private void onUpstreamError(Throwable failure) {
        if (!terminal.compareAndSet(TerminalState.RUNNING, TerminalState.FAILED)) {
            return;
        }
        disposeUpstream();
        cancelDeadline();
        Schedulers.boundedElastic().schedule(() -> finalizeFailure(failure, false));
    }

    private void finalizeSuccess() {
        String text = accumulated.toString();
        LlmTokenAccounting.TokenCounts tokens = accountingTokens(text);
        Duration latency = Duration.between(streamStart, clock.instant());
        String model = resolvedModel();
        safeRecord(() -> usageRecordWriter.write(
                prepared.ctx(),
                prepared.resolved(),
                prepared.promptVersion(),
                1,
                lastUsage,
                true,
                null,
                latency,
                tokens.estimated(),
                prepared.systemPrompt(),
                prepared.userPrompt(),
                text,
                model));
        attemptLogger.logStreamSuccess(
                prepared.ctx().correlationId(),
                prepared.ctx().officeId(),
                prepared.ctx().purpose(),
                prepared.promptCode(),
                LlmAttemptLogger.promptVersionNumber(prepared.promptVersion()),
                model,
                tokens.input(),
                tokens.output(),
                latency,
                1,
                false);
        emitSuccessResult(text, model, tokens, latency);
        tokenSink.tryEmitComplete();
    }

    private void finalizeCancelled() {
        String text = accumulated.toString();
        LlmTokenAccounting.TokenCounts tokens = accountingTokens(text);
        Duration latency = Duration.between(streamStart, clock.instant());
        String model = resolvedModel();
        safeRecord(() -> usageRecordWriter.write(
                prepared.ctx(),
                prepared.resolved(),
                prepared.promptVersion(),
                1,
                lastUsage,
                true,
                null,
                latency,
                tokens.estimated(),
                prepared.systemPrompt(),
                prepared.userPrompt(),
                text,
                model));
        attemptLogger.logStreamCancelled(
                prepared.ctx().correlationId(),
                prepared.ctx().officeId(),
                prepared.ctx().purpose(),
                prepared.promptCode(),
                LlmAttemptLogger.promptVersionNumber(prepared.promptVersion()),
                model,
                tokens.input(),
                tokens.output(),
                latency,
                1);
        emitSuccessResult(text, model, tokens, latency);
        tokenSink.tryEmitComplete();
    }

    private void finalizeFailure(Throwable failure, boolean timeout) {
        boolean hasText = !accumulated.isEmpty();
        LlmErrorClassifier.Outcome outcome = errorClassifier.classify(failure, prepared.resolved().ownKey());
        String errorCode = timeout ? STREAM_TIMEOUT : LlmGatewaySupport.loggableErrorCode(outcome);
        Duration latency = Duration.between(streamStart, clock.instant());
        String model = resolvedModel();

        if (hasText) {
            String text = accumulated.toString();
            LlmTokenAccounting.TokenCounts tokens = accountingTokens(text);
            safeRecord(() -> usageRecordWriter.write(
                    prepared.ctx(),
                    prepared.resolved(),
                    prepared.promptVersion(),
                    1,
                    lastUsage,
                    true,
                    errorCode,
                    latency,
                    tokens.estimated(),
                    prepared.systemPrompt(),
                    prepared.userPrompt(),
                    text,
                    model));
            attemptLogger.logStreamFailure(
                    prepared.ctx().correlationId(),
                    prepared.ctx().officeId(),
                    prepared.ctx().purpose(),
                    prepared.promptCode(),
                    LlmAttemptLogger.promptVersionNumber(prepared.promptVersion()),
                    model,
                    tokens.input(),
                    tokens.output(),
                    latency,
                    1,
                    errorCode,
                    false);
        } else {
            safeRecord(() -> usageRecordWriter.write(
                    prepared.ctx(),
                    prepared.resolved(),
                    prepared.promptVersion(),
                    1,
                    null,
                    false,
                    errorCode,
                    latency,
                    false,
                    prepared.systemPrompt(),
                    prepared.userPrompt(),
                    null,
                    model));
            attemptLogger.logStreamFailure(
                    prepared.ctx().correlationId(),
                    prepared.ctx().officeId(),
                    prepared.ctx().purpose(),
                    prepared.promptCode(),
                    LlmAttemptLogger.promptVersionNumber(prepared.promptVersion()),
                    model,
                    0,
                    0,
                    latency,
                    1,
                    errorCode,
                    false);
        }

        if (!timeout && outcome.kind() == LlmErrorClassifier.OutcomeKind.BYOK_AUTH) {
            byokKeyFailedNotifier.onByokAuthFailure(prepared.ctx().officeId(), prepared.resolved());
        }
        LlmException mapped = timeout
                ? new TransientLlmException(STREAM_TIMEOUT, "Stream exceeded time limit", failure)
                : LlmGatewaySupport.mapStreamOutcome(outcome, failure);
        completionSink.tryEmitError(mapped);
        tokenSink.tryEmitError(mapped);
    }

    private LlmTokenAccounting.TokenCounts accountingTokens(String text) {
        return LlmTokenAccounting.fromUsage(lastUsage, prepared.systemPrompt(), prepared.userPrompt(), text);
    }

    private void emitSuccessResult(
            String text, String model, LlmTokenAccounting.TokenCounts tokens, Duration latency) {
        PromptVersion promptVersion = prepared.promptVersion();
        LlmResult<String> result = new LlmResult<>(
                text,
                promptVersion.getId(),
                prepared.resolved().modelConnection().getId(),
                model,
                tokens.input(),
                tokens.output(),
                false,
                latency);
        completionSink.tryEmitValue(result);
    }

    private String resolvedModel() {
        if (lastModel != null && !lastModel.isBlank()) {
            return lastModel;
        }
        return prepared.effectiveModel();
    }

    private void disposeUpstream() {
        Disposable disposable = upstreamDisposable;
        if (disposable != null) {
            disposable.dispose();
        }
    }

    private void cancelDeadline() {
        Disposable disposable = deadlineDisposable;
        if (disposable != null) {
            disposable.dispose();
        }
    }

    private void safeRecord(Runnable write) {
        try {
            write.run();
        } catch (RuntimeException writeFailure) {
            LOG.warn(
                    "event=usageRecordFailed correlationId={} officeId={} attempt={} errorCode=usageRecordWriteFailed",
                    prepared.ctx().correlationId(),
                    prepared.ctx().officeId(),
                    1);
        }
    }
}