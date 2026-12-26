// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum OfficeFeedSourceKind implements EnumClass<String> {

    RSS("RSS"),
    ATOM("ATOM"),
    HTML("HTML");

    private final String id;

    OfficeFeedSourceKind(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public static OfficeFeedSourceKind fromId(String id) {
        if (id == null) {
            return null;
        }
        for (OfficeFeedSourceKind kind : values()) {
            if (kind.id.equals(id)) {
                return kind;
            }
        }
        return null;
    }
}