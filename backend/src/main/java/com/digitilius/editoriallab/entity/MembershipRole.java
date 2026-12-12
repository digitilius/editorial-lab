// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum MembershipRole implements EnumClass<String> {

    EDITOR("editor"),
    AUTHOR("author"),
    AGENT("agent");

    private final String id;

    MembershipRole(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static MembershipRole fromId(String id) {
        for (MembershipRole at : MembershipRole.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}
