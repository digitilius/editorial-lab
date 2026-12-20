// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.runtime.LlmStreamChunk;
import online.digitilius.llmconnection.runtime.LlmUsage;
import org.springframework.lang.Nullable;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

final class ScriptedModelInvoker implements ModelInvoker {

    private final Deque<Object> steps = new ArrayDeque<>();
    private final AtomicBoolean streamDisposed = new AtomicBoolean();
    private final AtomicReference<org.reactivestreams.Subscription> lastStreamSubscription = new AtomicReference<>();

    void thenReturn(String content, int promptTokens, int completionTokens) {
        steps.add(new ReturnStep(content, new LlmUsage(promptTokens, completionTokens, null), "gpt-test"));
    }

    void thenFail(RuntimeException failure) {
        steps.add(failure);
    }

    void thenStreamChunks(LlmStreamChunk... chunks) {
        steps.add(Flux.fromArray(chunks));
    }

    void thenStream(Flux<LlmStreamChunk> chunks) {
        steps.add(chunks);
    }

    void thenStreamFail(Throwable failure) {
        steps.add(new StreamFailStep(failure));
    }

    int remaining() {
        return steps.size();
    }

    void reset() {
        steps.clear();
        streamDisposed.set(false);
        lastStreamSubscription.set(null);
    }

    boolean streamSubscriptionDisposed() {
        return streamDisposed.get();
    }

    @Override
    public ModelInvocationResult invoke(
            LlmConnectionSnapshot snapshot, @Nullable String systemPrompt, String userPrompt) {
        Object step = steps.removeFirst();
        if (step instanceof RuntimeException failure) {
            throw failure;
        }
        ReturnStep returned = (ReturnStep) step;
        return new ModelInvocationResult(
                returned.content(), returned.usage(), returned.model(), Duration.ofMillis(5));
    }

    @Override
    public Flux<LlmStreamChunk> stream(
            LlmConnectionSnapshot snapshot, @Nullable String systemPrompt, String userPrompt) {
        Object step = steps.removeFirst();
        if (step instanceof RuntimeException failure) {
            throw failure;
        }
        if (step instanceof StreamFailStep streamFail) {
            return Flux.error(streamFail.failure());
        }
        Flux<LlmStreamChunk> flux = (Flux<LlmStreamChunk>) step;
        return flux.doOnSubscribe(subscription -> {
                    lastStreamSubscription.set(subscription);
                    streamDisposed.set(false);
                })
                .doFinally(signal -> streamDisposed.set(true));
    }

    private record ReturnStep(String content, LlmUsage usage, String model) {}

    private record StreamFailStep(Throwable failure) {}
}