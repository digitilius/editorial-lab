// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.llm.LlmGateway;
import java.time.Clock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DefaultBlockContext implements BlockContext {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultBlockContext.class);

    private final LlmGateway llm;
    private final Clock clock;
    private final Supplier<Boolean> cancelled;

    private DefaultBlockContext(LlmGateway llm, Clock clock, Supplier<Boolean> cancelled) {
        this.llm = llm;
        this.clock = clock;
        this.cancelled = cancelled;
    }

    public static DefaultBlockContext forRun(
            CheckRun run,
            BlockDescriptor descriptor,
            LlmGateway llm,
            Clock clock,
            Supplier<Boolean> cancelled) {
        return new DefaultBlockContext(llm, clock, cancelled);
    }

    @Override
    public LlmGateway llm() {
        return llm;
    }

    @Override
    public Clock clock() {
        return clock;
    }

    @Override
    public boolean cancelled() {
        return Boolean.TRUE.equals(cancelled.get());
    }

    @Override
    public Logger log() {
        return LOG;
    }
}