// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

/** One message in chat history passed to the gateway. */
public record ChatTurn(String role, String content) {}