// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum SourceKind implements EnumClass<String> {

    WEB("web"),
    DICTIONARY("dictionary"),
    ARTICLE("article"),
    REGISTRY("registry");

    private final String id;

    SourceKind(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static SourceKind fromId(String id) {
        for (SourceKind at : SourceKind.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}