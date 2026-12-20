// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum UsageKind implements EnumClass<String> {

    TOKENS("tokens"),
    SEARCH("search");

    private final String id;

    UsageKind(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static UsageKind fromId(String id) {
        for (UsageKind at : UsageKind.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}