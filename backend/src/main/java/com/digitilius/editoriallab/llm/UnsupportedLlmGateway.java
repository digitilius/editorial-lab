// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.springframework.stereotype.Component;

/** Placeholder {@link LlmGateway} until the LLM track implements the SPI. */
@Component
public final class UnsupportedLlmGateway implements LlmGateway {}