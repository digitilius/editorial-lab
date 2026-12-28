// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Replaces {@link ModelInvoker} with {@link ScriptedModelInvoker} for Track 10 quota acceptance
 * (real {@link DefaultLlmGateway} and {@link QuotaHook} stay active).
 */
@TestConfiguration
public class Track10QuotaAcceptanceTestConfig {

    public static final ScriptedModelInvoker MODEL_INVOKER = new ScriptedModelInvoker();

    public static void resetInvoker() {
        MODEL_INVOKER.reset();
    }

    public static void enqueueReturn(String content, int promptTokens, int completionTokens) {
        MODEL_INVOKER.thenReturn(content, promptTokens, completionTokens);
    }

    public static int invokerStepsRemaining() {
        return MODEL_INVOKER.remaining();
    }

    @Bean
    @Primary
    ModelInvoker track10QuotaModelInvoker() {
        return MODEL_INVOKER;
    }

    @Bean
    @Primary
    Sleeper track10QuotaSleeper() {
        return duration -> {};
    }
}