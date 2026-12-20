// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.Purpose;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UnsupportedLlmGatewayTest {

    private final UnsupportedLlmGateway gateway = new UnsupportedLlmGateway();

    @Test
    void callThrowsNotImplemented() {
        CallContext ctx = new CallContext(UUID.randomUUID(), null, null, null, null, Purpose.CHECK, "c1");
        LlmRequest<String> req =
                new LlmRequest<>("check.test", Map.of(), List.of(), String.class, null, null, null);

        assertThatThrownBy(() -> gateway.call(ctx, req))
                .isInstanceOf(LlmException.class)
                .satisfies(ex -> {
                    LlmException llm = (LlmException) ex;
                    assertThat(llm.getCode()).isEqualTo("notImplemented");
                });
    }
}