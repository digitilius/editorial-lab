// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import java.util.Optional;

/**
 * Kind of a file served through a signed URL. The path segment is the first segment after
 * {@code /files/} in the URL.
 */
public enum FileKind {
    MEDIA("media"),
    EXPORT("export"),
    SOURCE("source");

    private final String pathSegment;

    FileKind(String pathSegment) {
        this.pathSegment = pathSegment;
    }

    public String pathSegment() {
        return pathSegment;
    }

    public static Optional<FileKind> fromPathSegment(String value) {
        for (FileKind kind : values()) {
            if (kind.pathSegment.equals(value)) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
    }
}
