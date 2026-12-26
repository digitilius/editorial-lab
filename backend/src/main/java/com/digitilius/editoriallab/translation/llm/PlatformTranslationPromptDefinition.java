// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation.llm;

import com.digitilius.editoriallab.entity.PromptPurpose;
import java.util.Set;

public record PlatformTranslationPromptDefinition(
        String code,
        PromptPurpose purpose,
        String description,
        String resourcePath,
        Set<String> variableNames,
        String outputSchemaBaseName) {}