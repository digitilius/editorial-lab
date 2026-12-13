// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum ArticleSource implements EnumClass<String> {

    UPLOAD("upload"),
    PASTE("paste"),
    WRITER("writer"),
    BRIEF("brief"),
    ORDER("order");

    private final String id;

    ArticleSource(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static ArticleSource fromId(String id) {
        for (ArticleSource at : ArticleSource.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}