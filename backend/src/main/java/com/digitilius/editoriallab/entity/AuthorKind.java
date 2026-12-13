// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum AuthorKind implements EnumClass<String> {

    HUMAN("human"),
    AGENT("agent");

    private final String id;

    AuthorKind(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static AuthorKind fromId(String id) {
        for (AuthorKind at : AuthorKind.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}