// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.Purpose;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

@Component
class LlmAttemptLogger {

    private static final Logger LOG = LoggerFactory.getLogger(LlmAttemptLogger.class);

    void logSuccess(
            String correlationId,
            UUID officeId,
            Purpose purpose,
            String promptCode,
            int promptVersionNumber,
            String model,
            int inputTokens,
            int outputTokens,
            Duration attemptLatency,
            int attempt) {
        logAttempt(correlationId, officeId, purpose, promptCode, promptVersionNumber,
                model, inputTokens, outputTokens, attemptLatency, attempt, "");
    }

    void logFailure(
            String correlationId,
            UUID officeId,
            Purpose purpose,
            String promptCode,
            int promptVersionNumber,
            String model,
            int inputTokens,
            int outputTokens,
            Duration attemptLatency,
            int attempt,
            String errorCode) {
        logAttempt(correlationId, officeId, purpose, promptCode, promptVersionNumber,
                model, inputTokens, outputTokens, attemptLatency, attempt, errorCode);
    }

    private void logAttempt(
            String correlationId,
            UUID officeId,
            Purpose purpose,
            String promptCode,
            int promptVersionNumber,
            String model,
            int inputTokens,
            int outputTokens,
            Duration attemptLatency,
            int attempt,
            String errorCode) {
        long latencyMs = attemptLatency == null ? 0L : attemptLatency.toMillis();
        LOG.info(
                "event=llmAttempt correlationId={} officeId={} purpose={} promptCode={} "
                        + "promptVersionNumber={} model={} inputTokens={} outputTokens={} latencyMs={} "
                        + "attempt={} errorCode={}",
                safe(correlationId),
                officeId,
                purpose,
                safe(promptCode),
                promptVersionNumber,
                safe(model),
                inputTokens,
                outputTokens,
                latencyMs,
                attempt,
                safe(errorCode));
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    static int promptVersionNumber(PromptVersion version) {
        return version.getNumber() == null ? 0 : version.getNumber();
    }
}