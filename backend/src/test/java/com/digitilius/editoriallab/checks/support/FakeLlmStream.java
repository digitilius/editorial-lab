// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.llm.LlmStream;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

public final class FakeLlmStream implements LlmStream {

    private final List<String> chunks;
    private final LlmResult<String> completion;
    private final boolean failOnSubscribe;
    private final boolean failMidStream;
    private final CountDownLatch gate;
    private final AtomicBoolean interruptedFlag = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final Sinks.Many<String> tokenSink = Sinks.many().unicast().onBackpressureBuffer();
    private final Sinks.One<LlmResult<String>> completionSink = Sinks.one();
    private volatile boolean started;

    private FakeLlmStream(
            List<String> chunks,
            LlmResult<String> completion,
            boolean failOnSubscribe,
            boolean failMidStream,
            CountDownLatch gate) {
        this.chunks = chunks == null ? List.of() : List.copyOf(chunks);
        this.completion = completion;
        this.failOnSubscribe = failOnSubscribe;
        this.failMidStream = failMidStream;
        this.gate = gate;
    }

    public static FakeLlmStream streaming(List<String> chunks, LlmResult<String> completion) {
        return new FakeLlmStream(chunks, completion, false, false, null);
    }

    public static FakeLlmStream gated(List<String> chunks, LlmResult<String> completion, CountDownLatch gate) {
        return new FakeLlmStream(chunks, completion, false, false, gate);
    }

    public static FakeLlmStream failMidStream(LlmResult<String> partialCompletion) {
        return new FakeLlmStream(List.of("partial"), partialCompletion, false, true, null);
    }

    public static FakeLlmStream failOnSubscribe() {
        return new FakeLlmStream(List.of(), defaultCompletion(""), true, false, null);
    }

    @Override
    public Flux<String> tokens() {
        if (!started) {
            started = true;
            Thread.ofVirtual().start(this::emit);
        }
        return tokenSink.asFlux();
    }

    @Override
    public Mono<LlmResult<String>> completion() {
        return completionSink.asMono();
    }

    @Override
    public void cancel() {
        cancelled.set(true);
        interruptedFlag.set(true);
    }

    @Override
    public boolean interrupted() {
        return interruptedFlag.get();
    }

    private void emit() {
        if (failOnSubscribe) {
            tokenSink.tryEmitError(new RuntimeException("stream start failed"));
            completionSink.tryEmitError(new RuntimeException("stream start failed"));
            return;
        }
        StringBuilder full = new StringBuilder();
        if (gate != null && !chunks.isEmpty()) {
            // Emit the first chunk, then hold the stream open until the gate opens or the stream is cancelled.
            full.append(chunks.getFirst());
            tokenSink.tryEmitNext(chunks.getFirst());
        }
        if (gate != null) {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            while (gate.getCount() > 0 && !cancelled.get() && System.nanoTime() < deadline) {
                try {
                    gate.await(20, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        for (String chunk : gate != null && !chunks.isEmpty() ? chunks.subList(1, chunks.size()) : chunks) {
            if (cancelled.get()) {
                break;
            }
            full.append(chunk);
            tokenSink.tryEmitNext(chunk);
            if (failMidStream) {
                tokenSink.tryEmitError(new RuntimeException("mid stream"));
                completionSink.tryEmitError(new RuntimeException("mid stream"));
                return;
            }
        }
        if (cancelled.get()) {
            tokenSink.tryEmitComplete();
        }
        String text = full.toString();
        if (!cancelled.get() && completion.value() != null) {
            text = completion.value();
        }
        LlmResult<String> done = new LlmResult<>(
                text,
                completion.promptVersionId(),
                completion.connectionId(),
                completion.model(),
                completion.inputTokens(),
                completion.outputTokens(),
                completion.fromCache(),
                completion.latency());
        completionSink.tryEmitValue(done);
        tokenSink.tryEmitComplete();
    }

    public static LlmResult<String> defaultCompletion(String text) {
        return new LlmResult<>(
                text,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "fake",
                1,
                1,
                false,
                Duration.ZERO);
    }
}