// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum Purpose implements EnumClass<String> {

    CHECK("check"),
    WRITING("writing"),
    CHAT("chat");

    private final String id;

    Purpose(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static Purpose fromId(String id) {
        for (Purpose at : Purpose.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}