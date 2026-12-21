// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import com.digitilius.editoriallab.entity.CheckType;
import java.util.List;
import java.util.Set;

public final class PlatformCheckPromptCatalog {

    public static final List<PlatformCheckPromptDefinition> ALL = List.of(
            new PlatformCheckPromptDefinition(
                    "check.style_stamps",
                    CheckType.STYLE,
                    "Platform baseline for style.stamps LLM block",
                    "checks/prompts/check.style_stamps.md",
                    Set.of("blocks", "stamps")),
            new PlatformCheckPromptDefinition(
                    "check.requirements",
                    CheckType.REQUIREMENTS,
                    "Platform baseline for requirements.coverage LLM block",
                    "checks/prompts/check.requirements.md",
                    Set.of("requirements", "text")),
            new PlatformCheckPromptDefinition(
                    "check.facts_inventory",
                    CheckType.FACTS,
                    "Platform baseline for facts inventory (facts.sources step 1)",
                    "checks/prompts/check.facts_inventory.md",
                    Set.of("blocks")),
            new PlatformCheckPromptDefinition(
                    "check.facts_sources",
                    CheckType.FACTS,
                    "Platform baseline for facts source verification (facts.sources step 2)",
                    "checks/prompts/check.facts_sources.md",
                    Set.of("claims", "sources")));

    private PlatformCheckPromptCatalog() {}
}