// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest.llm;

import com.digitilius.editoriallab.entity.PromptPurpose;
import java.util.Set;

/** Metadata for a platform digest LLM prompt seeded at application startup. */
public record PlatformDigestPromptDefinition(
        String code,
        PromptPurpose purpose,
        String description,
        String resourcePath,
        Set<String> variableNames,
        String outputSchemaBaseName) {}