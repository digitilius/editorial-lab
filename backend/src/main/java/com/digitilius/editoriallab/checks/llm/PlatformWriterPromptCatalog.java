// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import com.digitilius.editoriallab.entity.PromptPurpose;
import java.util.List;
import java.util.Set;

public final class PlatformWriterPromptCatalog {

    public static final List<PlatformWriterPromptDefinition> ALL = List.of(
            new PlatformWriterPromptDefinition(
                    "writer.outline",
                    PromptPurpose.WRITER,
                    "Platform baseline for article outline from assignment and sources",
                    "writer/prompts/writer.outline.md",
                    Set.of("assignment", "sources", "style"),
                    "writer-outline"),
            new PlatformWriterPromptDefinition(
                    "writer.draft",
                    PromptPurpose.WRITER,
                    "Platform baseline for first full draft from outline and sources",
                    "writer/prompts/writer.draft.md",
                    Set.of("outline", "sources", "style"),
                    "writer-draft"),
            new PlatformWriterPromptDefinition(
                    "writer.destamp",
                    PromptPurpose.WRITER,
                    "Remove AI stamps and clichés before handoff",
                    "writer/prompts/writer.destamp.md",
                    Set.of("blocks", "style"),
                    "writer-block-edits"),
            new PlatformWriterPromptDefinition(
                    "writer.rewrite",
                    PromptPurpose.WRITER,
                    "Rewrite a selected fragment per author instruction",
                    "writer/prompts/writer.rewrite.md",
                    Set.of("blocks", "selection", "instruction"),
                    "writer-block-edits"),
            new PlatformWriterPromptDefinition(
                    "writer.fix_findings",
                    PromptPurpose.WRITER,
                    "Fix editor and check findings in place",
                    "writer/prompts/writer.fix_findings.md",
                    Set.of("blocks", "findings"),
                    "writer-block-edits"),
            new PlatformWriterPromptDefinition(
                    "chat",
                    PromptPurpose.CHAT,
                    "Ongoing article chat (plan, edits, Q&A)",
                    "writer/prompts/chat.md",
                    Set.of("context", "sources", "history"),
                    "chat-structured"));

    private PlatformWriterPromptCatalog() {}
}