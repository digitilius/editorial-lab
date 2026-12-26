// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.adapter;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record PublicationRequest(
        String idempotencyKey,
        UUID articleId,
        String title,
        String htmlBody,
        String slug,
        List<String> categories,
        List<String> tags,
        URI endpoint,
        Map<String, String> credentials,
        @Nullable String editorNote,
        @Nullable String attribution,
        boolean aiDisclosure,
        @Nullable String originalUrl,
        @Nullable String bylineHtml) {}