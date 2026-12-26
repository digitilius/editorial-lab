// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation.llm;

import com.digitilius.editoriallab.entity.PromptPurpose;
import java.util.List;
import java.util.Set;

public final class PlatformTranslationPromptCatalog {

    private static final Set<String> DRAFT_VARS =
            Set.of("assistantNote", "glossary", "mode", "original", "sourceLanguage", "style");

    private static final Set<String> REVISE_VARS = Set.of(
            "assistantNote",
            "discussions",
            "editorNote",
            "findings",
            "glossary",
            "mode",
            "original",
            "sourceLanguage",
            "style",
            "translation");

    public static final List<PlatformTranslationPromptDefinition> ALL = List.of(
            new PlatformTranslationPromptDefinition(
                    "translation.draft.full",
                    PromptPurpose.TRANSLATION,
                    "Full faithful Russian translation of the original article",
                    "translation/prompts/translation.draft.full.md",
                    DRAFT_VARS,
                    "translation-draft"),
            new PlatformTranslationPromptDefinition(
                    "translation.draft.summary",
                    PromptPurpose.TRANSLATION,
                    "Concise Russian summary of the original keeping key facts",
                    "translation/prompts/translation.draft.summary.md",
                    DRAFT_VARS,
                    "translation-draft"),
            new PlatformTranslationPromptDefinition(
                    "translation.revise",
                    PromptPurpose.TRANSLATION,
                    "Revise Russian translation using editor feedback",
                    "translation/prompts/translation.revise.md",
                    REVISE_VARS,
                    "translation-draft"));

    private PlatformTranslationPromptCatalog() {}
}