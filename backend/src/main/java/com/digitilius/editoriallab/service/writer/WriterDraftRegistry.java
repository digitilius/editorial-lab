// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.writer;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component("editlab_WriterDraftRegistry")
public class WriterDraftRegistry {

    private final ConcurrentHashMap<UUID, ActiveWriterDraftJob> activeByArticle = new ConcurrentHashMap<>();

    public void reserve(UUID articleId, ActiveWriterDraftJob job) {
        ActiveWriterDraftJob previous = activeByArticle.putIfAbsent(articleId, job);
        if (previous != null) {
            throw new WriterDraftInProgressException(articleId);
        }
    }

    public Optional<ActiveWriterDraftJob> get(UUID articleId) {
        return Optional.ofNullable(activeByArticle.get(articleId));
    }

    public void remove(UUID articleId) {
        activeByArticle.remove(articleId);
    }
}