// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum MemoryDecision implements EnumClass<String> {

    DO_NOT_SHOW("do_not_show");

    private final String id;

    MemoryDecision(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static MemoryDecision fromId(String id) {
        for (MemoryDecision at : MemoryDecision.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}