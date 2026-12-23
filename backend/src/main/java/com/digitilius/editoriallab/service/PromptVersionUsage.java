// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.VersionReason;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Aggregated usage of a single prompt version across check runs, chat, and text versions.
 */
public record PromptVersionUsage(
        List<CheckRunUsageRow> checkRuns,
        List<ChatMessageUsageRow> chatMessages,
        List<TextVersionUsageRow> textVersions
) {

    public boolean isEmpty() {
        return checkRuns.isEmpty() && chatMessages.isEmpty() && textVersions.isEmpty();
    }

    public record CheckRunUsageRow(
            OffsetDateTime startedAt,
            String articleSummary,
            CheckType checkType,
            CheckRunStatus status,
            String error
    ) {
    }

    public record ChatMessageUsageRow(
            OffsetDateTime at,
            String articleSummary,
            AuthorKind authorKind,
            String textExcerpt
    ) {
    }

    public record TextVersionUsageRow(
            Integer number,
            String articleSummary,
            VersionReason reason,
            AuthorKind authorKind
    ) {
    }
}
