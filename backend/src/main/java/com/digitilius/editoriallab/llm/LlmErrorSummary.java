// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.springframework.lang.Nullable;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Builds a single-line, redacted summary of an LLM call failure for logs (no secrets).
 */
public final class LlmErrorSummary {

    private static final int MAX_LENGTH = 240;

    private static final Pattern BEARER = Pattern.compile("Bearer\\s+\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern SK_KEY = Pattern.compile("sk-[A-Za-z0-9_-]+");
    private static final Pattern PZA_KEY = Pattern.compile("pza_[A-Za-z0-9_-]+");
    private static final Pattern NAMED_SECRET = Pattern.compile(
            "(api[_-]?key|token|key)\\s*[=:]\\s*\\S+", Pattern.CASE_INSENSITIVE);

    private LlmErrorSummary() {}

    public static String summarize(@Nullable Throwable failure) {
        if (failure == null) {
            return "";
        }
        RestClientResponseException http = firstRestClientResponse(failure);
        List<String> parts = new ArrayList<>();
        if (http != null) {
            parts.add("httpStatus=" + http.getStatusCode().value());
            String bodySnippet = responseBodySnippet(http);
            if (!bodySnippet.isEmpty()) {
                parts.add(bodySnippet);
            }
        }
        String causeSummary = deepestUsefulCause(failure);
        if (!causeSummary.isEmpty()) {
            parts.add(causeSummary);
        }
        if (parts.isEmpty()) {
            return "";
        }
        return truncate(redact(normalize(String.join(" ", parts))));
    }

    @Nullable
    private static RestClientResponseException firstRestClientResponse(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof RestClientResponseException rest) {
                return rest;
            }
        }
        return null;
    }

    private static String responseBodySnippet(RestClientResponseException http) {
        String body;
        try {
            body = http.getResponseBodyAsString();
        } catch (RuntimeException ignored) {
            return "";
        }
        if (body == null || body.isBlank()) {
            return "";
        }
        return normalize(body);
    }

    private static String deepestUsefulCause(Throwable failure) {
        Throwable deepest = failure;
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                deepest = current;
            }
        }
        String message = deepest.getMessage();
        if (message == null || message.isBlank()) {
            return deepest.getClass().getSimpleName();
        }
        return deepest.getClass().getSimpleName() + ": " + message.strip();
    }

    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }

    static String redact(String text) {
        if (text.isEmpty()) {
            return text;
        }
        String result = BEARER.matcher(text).replaceAll("Bearer [REDACTED]");
        result = SK_KEY.matcher(result).replaceAll("sk-[REDACTED]");
        result = PZA_KEY.matcher(result).replaceAll("pza_[REDACTED]");
        result = NAMED_SECRET.matcher(result).replaceAll("$1=[REDACTED]");
        return result;
    }

    private static String truncate(String text) {
        if (text.length() <= MAX_LENGTH) {
            return text;
        }
        return text.substring(0, MAX_LENGTH - 1) + "…";
    }
}