// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import com.digitilius.editoriallab.entity.CheckType;
import java.util.Set;

/**
 * Metadata for a platform (office-neutral) LLM check prompt seeded at application startup.
 */
public record PlatformCheckPromptDefinition(
        String code,
        CheckType checkType,
        String description,
        String resourcePath,
        Set<String> variableNames) {}