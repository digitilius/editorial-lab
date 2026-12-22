// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import io.jmix.core.FileRef;

import java.io.InputStream;
import java.util.UUID;

/**
 * Binary storage for article files: images, export files and import sources.
 * <p>
 * Entities keep the returned {@link FileRef}. The current implementation delegates to the default
 * Jmix file storage (local disk); an S3 implementation can replace it without changing the callers.
 */
public interface ContentStorage {

    /**
     * Stores the content under a logical key built by {@link #mediaKey} or a similar helper
     * ({@code office-{id}/article-{id}/...}).
     */
    FileRef store(String key, InputStream content);

    InputStream open(FileRef file);

    void delete(FileRef file);

    static String mediaKey(UUID officeId, UUID articleId, UUID mediaId, String extension) {
        return "office-" + officeId + "/article-" + articleId + "/media/" + mediaId + "." + extension;
    }

    static String sourceKey(UUID officeId, UUID articleId, UUID sourceId, String extension) {
        return "office-" + officeId + "/article-" + articleId + "/sources/" + sourceId + "." + extension;
    }
}
