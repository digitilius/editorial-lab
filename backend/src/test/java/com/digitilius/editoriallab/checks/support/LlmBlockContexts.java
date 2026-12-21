// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmGateway;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.helpers.NOPLogger;

public final class LlmBlockContexts {

    private LlmBlockContexts() {}

    public static BlockContext create(FakeLlmGateway llm, CallContext callContext, AtomicBoolean cancelled) {
        return new BlockContext() {
            @Override
            public LlmGateway llm() {
                return llm;
            }

            @Override
            public Clock clock() {
                return Clock.systemUTC();
            }

            @Override
            public boolean cancelled() {
                return cancelled.get();
            }

            @Override
            public Logger log() {
                return NOPLogger.NOP_LOGGER;
            }

            @Override
            public CallContext callContext() {
                return callContext;
            }
        };
    }
}