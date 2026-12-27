// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class LlmErrorSummaryTest {

    @Test
    void nullFailureReturnsEmpty() {
        assertThat(LlmErrorSummary.summarize(null)).isEmpty();
    }

    @Test
    void includesHttpStatusAndBodySnippet() {
        RestClientResponseException http = new RestClientResponseException(
                "error",
                502,
                HttpStatus.BAD_GATEWAY.getReasonPhrase(),
                null,
                "{\"error\":\"upstream unavailable\"}".getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);
        RuntimeException wrapped = new RuntimeException("Model call failed", http);

        String summary = LlmErrorSummary.summarize(wrapped);

        assertThat(summary).startsWith("httpStatus=502");
        assertThat(summary).contains("upstream unavailable");
        assertThat(summary).contains("RestClientResponseException:");
    }

    @Test
    void redactsSecrets() {
        String raw = "Bearer eyJsecret token api_key=supersecret sk-abcd1234 pza_xyz token:abc";
        String redacted = LlmErrorSummary.redact(raw);

        assertThat(redacted).doesNotContain("eyJsecret");
        assertThat(redacted).doesNotContain("supersecret");
        assertThat(redacted).doesNotContain("sk-abcd1234");
        assertThat(redacted).doesNotContain("pza_xyz");
        assertThat(redacted).contains("[REDACTED]");
    }

    @Test
    void truncatesTo240Characters() {
        String longMessage = "x".repeat(300);
        RestClientResponseException http = new RestClientResponseException(
                "error",
                400,
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                null,
                longMessage.getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);

        String summary = LlmErrorSummary.summarize(http);

        assertThat(summary).hasSizeLessThanOrEqualTo(240);
        assertThat(summary).endsWith("…");
    }
}