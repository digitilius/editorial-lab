// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum ImportFormat implements EnumClass<String> {

    DOCX("docx"),
    PASTE("paste");

    private final String id;

    ImportFormat(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static ImportFormat fromId(String id) {
        for (ImportFormat at : ImportFormat.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}