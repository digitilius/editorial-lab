// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.llm.LlmResult;
import org.springframework.lang.Nullable;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

public record ChatPostStepContext(
        Article article,
        EditorialOffice office,
        UUID initiatorUserId,
        UUID membershipId,
        ChatMessage humanMessage,
        ChatMessage agentMessage,
        String streamedText,
        @Nullable LlmResult<String> llmResult,
        boolean interrupted,
        boolean streamError,
        boolean cancelled,
        @Nullable JsonNode parsedStructuredResponse) {}