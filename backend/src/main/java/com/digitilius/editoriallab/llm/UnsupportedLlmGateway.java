// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.springframework.stereotype.Component;

/** Placeholder {@link LlmGateway} until track 4.3 implements model calls. */
@Component
public final class UnsupportedLlmGateway implements LlmGateway {

    private static final String NOT_IMPLEMENTED = "notImplemented";

    @Override
    public <T> LlmResult<T> call(CallContext ctx, LlmRequest<T> req) throws LlmException {
        throw new LlmException(NOT_IMPLEMENTED, "LLM gateway is not implemented until track 4.3");
    }

    @Override
    public LlmStream stream(CallContext ctx, LlmRequest<String> req) throws LlmException {
        throw new LlmException(NOT_IMPLEMENTED, "LLM gateway is not implemented until track 4.3");
    }
}