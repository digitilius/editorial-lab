// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ArticleDto(
        UUID id,
        Long number,
        OfficeRefDto office,
        String title,
        String state,
        String source,
        MemberRefDto author,
        MemberRefDto currentAssignee,
        String requirementsText,
        LocalDate deadline,
        TextVersionSummaryDto currentVersion,
        boolean workingDraftDirty,
        boolean canEdit,
        OffsetDateTime publishedAt,
        String publishedUrl,
        String rejectReason
) {}