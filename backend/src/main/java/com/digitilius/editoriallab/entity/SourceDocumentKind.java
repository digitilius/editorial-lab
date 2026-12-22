// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum SourceDocumentKind implements EnumClass<String> {

    URL("url"),
    FILE("file"),
    NOTE("note"),
    TRANSCRIPT("transcript");

    private final String id;

    SourceDocumentKind(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static SourceDocumentKind fromId(String id) {
        for (SourceDocumentKind at : SourceDocumentKind.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}