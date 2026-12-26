// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest.llm;

import com.digitilius.editoriallab.entity.PromptPurpose;
import java.util.List;
import java.util.Set;

public final class PlatformDigestPromptCatalog {

    public static final List<PlatformDigestPromptDefinition> ALL = List.of(
            new PlatformDigestPromptDefinition(
                    "digest.item_enrich",
                    PromptPurpose.WRITER,
                    "Summarize digest feed items and recommend inclusion for bpms.ru",
                    "digest/prompts/digest.item_enrich.md",
                    Set.of("items", "period"),
                    "digest-item-enrich-batch"));

    private PlatformDigestPromptCatalog() {}
}