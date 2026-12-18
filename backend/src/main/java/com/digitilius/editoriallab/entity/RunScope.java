// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum RunScope implements EnumClass<String> {

    FULL("full"),
    CHANGED_BLOCKS("changed_blocks");

    private final String id;

    RunScope(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static RunScope fromId(String id) {
        for (RunScope at : RunScope.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}