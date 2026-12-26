// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum DigestStatus implements EnumClass<String> {

    COLLECTING("COLLECTING"),
    SELECTION("SELECTION"),
    COMPLETED("COMPLETED");

    private final String id;

    DigestStatus(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public static DigestStatus fromId(String id) {
        if (id == null) {
            return null;
        }
        for (DigestStatus status : values()) {
            if (status.id.equals(id)) {
                return status;
            }
        }
        return null;
    }
}