// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Token stream for writer/chat; usage is reported on {@link #completion()}. */
public interface LlmStream extends AutoCloseable {

    Flux<String> tokens();

    Mono<LlmResult<String>> completion();

    void cancel();

    /** Whether the stream ended early due to {@link #cancel()} (user-initiated). */
    boolean interrupted();

    @Override
    default void close() {
        cancel();
    }
}