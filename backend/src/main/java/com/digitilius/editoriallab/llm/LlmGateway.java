// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

/**
 * Single entry point to language models for checks, writer, and chat.
 */
public interface LlmGateway {

    <T> LlmResult<T> call(CallContext ctx, LlmRequest<T> req) throws LlmException;

    LlmStream stream(CallContext ctx, LlmRequest<String> req) throws LlmException;
}