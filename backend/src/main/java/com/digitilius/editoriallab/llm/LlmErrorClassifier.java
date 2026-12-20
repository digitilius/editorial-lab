// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.LlmConnectionException;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;

@Component
class LlmErrorClassifier {

    static final String PLATFORM_KEY_FAILED = "platformKeyFailed";
    static final String CALL_FAILED = "callFailed";

    private static final Set<String> CONTEXT_LIMIT_MARKERS = Set.of(
            "context_length",
            "maximum context length",
            "context length exceeded",
            "token limit",
            "max_tokens",
            "too many tokens",
            "request too large");

    enum OutcomeKind {
        TRANSIENT,
        BYOK_AUTH,
        PLATFORM_AUTH,
        CONTEXT_TOO_LONG,
        FATAL
    }

    record Outcome(OutcomeKind kind, String errorCode, Duration retryAfter) {}

    Outcome classify(Throwable failure, boolean ownKey) {
        Throwable root = failure;
        RestClientResponseException http = null;
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof RestClientResponseException rest) {
                http = rest;
            }
            if (isTransientNetwork(current)) {
                Duration retryAfter = http != null ? readRetryAfter(http) : Duration.ZERO;
                return new Outcome(OutcomeKind.TRANSIENT, "transientFailure", retryAfter);
            }
        }
        if (http != null) {
            HttpStatusCode status = http.getStatusCode();
            int code = status.value();
            if (code == 429 || code >= 500) {
                return new Outcome(OutcomeKind.TRANSIENT, "transientHttp", readRetryAfter(http));
            }
            if (code == 401 || code == 403) {
                if (ownKey) {
                    return new Outcome(OutcomeKind.BYOK_AUTH, ByokKeyFailedException.CODE, Duration.ZERO);
                }
                return new Outcome(OutcomeKind.PLATFORM_AUTH, PLATFORM_KEY_FAILED, Duration.ZERO);
            }
            if (code == 400 && looksLikeContextLimit(failure)) {
                return new Outcome(OutcomeKind.CONTEXT_TOO_LONG, ContextTooLongException.CODE, Duration.ZERO);
            }
        }
        if (failure instanceof LlmConnectionException && looksLikeContextLimit(failure)) {
            return new Outcome(OutcomeKind.CONTEXT_TOO_LONG, ContextTooLongException.CODE, Duration.ZERO);
        }
        String code = failure instanceof LlmConnectionException llm ? llm.getCode() : CALL_FAILED;
        return new Outcome(OutcomeKind.FATAL, code, Duration.ZERO);
    }

    LlmException toException(Outcome outcome, Throwable cause) {
        return switch (outcome.kind()) {
            case BYOK_AUTH -> new ByokKeyFailedException("BYOK credentials were rejected", cause);
            case PLATFORM_AUTH -> new LlmException(PLATFORM_KEY_FAILED, "Platform model credentials were rejected", cause);
            case CONTEXT_TOO_LONG -> new ContextTooLongException("Request exceeded the model context limit", cause);
            case TRANSIENT, FATAL -> new LlmException(
                    outcome.errorCode() == null ? CALL_FAILED : outcome.errorCode(),
                    "Model call failed",
                    cause);
        };
    }

    private static boolean isTransientNetwork(Throwable current) {
        if (current instanceof ResourceAccessException) {
            return true;
        }
        if (current instanceof SocketTimeoutException) {
            return true;
        }
        String name = current.getClass().getSimpleName();
        return name.contains("Timeout") || name.contains("ConnectException");
    }

    private static Duration readRetryAfter(RestClientResponseException ex) {
        try {
            String header = ex.getResponseHeaders() != null
                    ? ex.getResponseHeaders().getFirst("Retry-After")
                    : null;
            if (header == null || header.isBlank()) {
                return Duration.ZERO;
            }
            long seconds = Long.parseLong(header.trim());
            if (seconds <= 0) {
                return Duration.ZERO;
            }
            return Duration.ofSeconds(seconds);
        } catch (NumberFormatException ignored) {
            return Duration.ZERO;
        }
    }

    private static boolean looksLikeContextLimit(Throwable failure) {
        StringBuilder text = new StringBuilder();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            appendLower(text, current.getMessage());
            if (current instanceof RestClientResponseException rest) {
                appendLower(text, rest.getResponseBodyAsString());
            }
        }
        String haystack = text.toString();
        for (String marker : CONTEXT_LIMIT_MARKERS) {
            if (haystack.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static void appendLower(StringBuilder target, String part) {
        if (part == null || part.isBlank()) {
            return;
        }
        if (!target.isEmpty()) {
            target.append(' ');
        }
        target.append(part.toLowerCase(Locale.ROOT));
    }
}