// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum UserKind implements EnumClass<String> {

    AGENT("agent"),
    HUMAN("human");

    private final String id;

    UserKind(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static UserKind fromId(String id) {
        for (UserKind at : UserKind.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}
