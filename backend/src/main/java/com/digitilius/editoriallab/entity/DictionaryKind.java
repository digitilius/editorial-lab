// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum DictionaryKind implements EnumClass<String> {

    STYLEGUIDE("styleguide"),
    GLOSSARY("glossary"),
    STOPWORDS("stopwords");

    private final String id;

    DictionaryKind(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static DictionaryKind fromId(String id) {
        for (DictionaryKind at : DictionaryKind.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}
