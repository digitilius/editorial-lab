// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.Purpose;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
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
                model, inputTokens, outputTokens, attemptLatency, attempt, "", false, false, null);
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
        logFailure(correlationId, officeId, purpose, promptCode, promptVersionNumber, model, inputTokens, outputTokens,
                attemptLatency, attempt, errorCode, null);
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
            String errorCode,
            @Nullable String errorDetail) {
        logAttempt(correlationId, officeId, purpose, promptCode, promptVersionNumber,
                model, inputTokens, outputTokens, attemptLatency, attempt, errorCode, false, false, errorDetail);
    }

    void logStreamSuccess(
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
            boolean cancelled) {
        logAttempt(correlationId, officeId, purpose, promptCode, promptVersionNumber,
                model, inputTokens, outputTokens, attemptLatency, attempt, "", true, cancelled, null);
    }

    void logStreamCancelled(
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
                model, inputTokens, outputTokens, attemptLatency, attempt, "cancelled", true, true, null);
    }

    void logStreamFailure(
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
            String errorCode,
            boolean cancelled) {
        logAttempt(correlationId, officeId, purpose, promptCode, promptVersionNumber,
                model, inputTokens, outputTokens, attemptLatency, attempt, errorCode, true, cancelled, null);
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
            String errorCode,
            boolean stream,
            boolean cancelled,
            @Nullable String errorDetail) {
        long latencyMs = attemptLatency == null ? 0L : attemptLatency.toMillis();
        if (stream) {
            LOG.info(
                    "event=llmAttempt correlationId={} officeId={} purpose={} promptCode={} "
                            + "promptVersionNumber={} model={} inputTokens={} outputTokens={} latencyMs={} "
                            + "attempt={} errorCode={} stream=true cancelled={}",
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
                    safe(errorCode),
                    cancelled);
        } else if (errorDetail != null && !errorDetail.isBlank()) {
            LOG.info(
                    "event=llmAttempt correlationId={} officeId={} purpose={} promptCode={} "
                            + "promptVersionNumber={} model={} inputTokens={} outputTokens={} latencyMs={} "
                            + "attempt={} errorCode={} errorDetail={}",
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
                    safe(errorCode),
                    errorDetail);
        } else {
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
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    static int promptVersionNumber(PromptVersion version) {
        return version.getNumber() == null ? 0 : version.getNumber();
    }
}