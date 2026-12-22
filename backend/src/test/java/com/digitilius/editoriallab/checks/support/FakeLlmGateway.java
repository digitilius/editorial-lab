// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmGateway;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.llm.LlmStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CountDownLatch;

public final class FakeLlmGateway implements LlmGateway {

    public record RecordedCall(CallContext callContext, LlmRequest<?> request) {}

    private sealed interface Queued permits QueuedSuccess, QueuedGatedSuccess, QueuedFailure, QueuedStream {}

    private record QueuedSuccess(Object value, LlmResult<?> template) implements Queued {}

    private record QueuedGatedSuccess(Object value, LlmResult<?> template, CountDownLatch gate) implements Queued {}

    private record QueuedFailure(LlmException failure) implements Queued {}

    private record QueuedStream(FakeLlmStream stream) implements Queued {}

    private final Map<String, Deque<Queued>> queues = new LinkedHashMap<>();
    private final List<RecordedCall> recorded = new ArrayList<>();

    public <T> void enqueueSuccess(String promptCode, T value) {
        enqueueSuccess(promptCode, value, defaultTemplate());
    }

    public <T> void enqueueSuccess(String promptCode, T value, LlmResult<T> template) {
        queues.computeIfAbsent(promptCode, ignored -> new ConcurrentLinkedDeque<>())
                .addLast(new QueuedSuccess(value, template));
    }

    public void enqueueFailure(String promptCode, LlmException failure) {
        queues.computeIfAbsent(promptCode, ignored -> new ConcurrentLinkedDeque<>())
                .addLast(new QueuedFailure(failure));
    }

    public <T> void enqueueGatedSuccess(
            String promptCode, T value, LlmResult<T> template, CountDownLatch gate) {
        queues.computeIfAbsent(promptCode, ignored -> new ConcurrentLinkedDeque<>())
                .addLast(new QueuedGatedSuccess(value, template, gate));
    }

    public void enqueueStream(String promptCode, List<String> chunks, LlmResult<String> completionTemplate) {
        FakeLlmStream stream = FakeLlmStream.streaming(chunks, completionTemplate);
        queues.computeIfAbsent(promptCode, ignored -> new ConcurrentLinkedDeque<>())
                .addLast(new QueuedStream(stream));
    }

    public void enqueueGatedStream(
            String promptCode, List<String> chunks, LlmResult<String> completionTemplate, CountDownLatch gate) {
        FakeLlmStream stream = FakeLlmStream.gated(chunks, completionTemplate, gate);
        queues.computeIfAbsent(promptCode, ignored -> new ConcurrentLinkedDeque<>())
                .addLast(new QueuedStream(stream));
    }

    public void enqueueStreamStartFailure(String promptCode, LlmException failure) {
        enqueueFailure(promptCode, failure);
    }

    public void enqueueMidStreamFailure(String promptCode, LlmResult<String> partialTemplate) {
        FakeLlmStream stream = FakeLlmStream.failMidStream(partialTemplate);
        queues.computeIfAbsent(promptCode, ignored -> new ConcurrentLinkedDeque<>())
                .addLast(new QueuedStream(stream));
    }

    public List<RecordedCall> recordedCalls() {
        return List.copyOf(recorded);
    }

    public void reset() {
        queues.clear();
        recorded.clear();
    }

    public Optional<LlmRequest<?>> lastRequest() {
        if (recorded.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(recorded.getLast().request());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> LlmResult<T> call(CallContext ctx, LlmRequest<T> req) throws LlmException {
        recorded.add(new RecordedCall(ctx, req));
        Deque<Queued> queue = queues.get(req.promptCode());
        if (queue == null || queue.isEmpty()) {
            throw new IllegalStateException("No queued LLM response for prompt code: " + req.promptCode());
        }
        Queued next = queue.removeFirst();
        if (next instanceof QueuedFailure failure) {
            throw failure.failure();
        }
        if (next instanceof QueuedStream) {
            throw new IllegalStateException("Next queued item is a stream, not a call result");
        }
        Object value;
        LlmResult<?> template;
        if (next instanceof QueuedGatedSuccess gated) {
            await(gated.gate());
            value = gated.value();
            template = gated.template();
        } else {
            QueuedSuccess success = (QueuedSuccess) next;
            value = success.value();
            template = success.template();
        }
        return new LlmResult<>(
                (T) value,
                template.promptVersionId(),
                template.connectionId(),
                template.model(),
                template.inputTokens(),
                template.outputTokens(),
                template.fromCache(),
                template.latency());
    }

    @Override
    public LlmStream stream(CallContext ctx, LlmRequest<String> req) throws LlmException {
        recorded.add(new RecordedCall(ctx, req));
        Deque<Queued> queue = queues.get(req.promptCode());
        if (queue == null || queue.isEmpty()) {
            throw new LlmException("streamUnsupported", "No queued stream for prompt code: " + req.promptCode());
        }
        Queued next = queue.removeFirst();
        if (next instanceof QueuedFailure failure) {
            throw failure.failure();
        }
        if (next instanceof QueuedStream stream) {
            return stream.stream();
        }
        throw new LlmException("streamUnsupported", "Next queued item is not a stream");
    }

    private static void await(CountDownLatch gate) {
        try {
            gate.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting on LLM gate", e);
        }
    }

    private static <T> LlmResult<T> defaultTemplate() {
        return new LlmResult<>(
                null,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "fake",
                1,
                1,
                false,
                Duration.ZERO);
    }
}