// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum DictionaryEntryStatus implements EnumClass<String> {

    APPROVED("APPROVED"),
    PENDING_REVIEW("PENDING_REVIEW"),
    ARCHIVED("ARCHIVED");

    private final String id;

    DictionaryEntryStatus(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public static DictionaryEntryStatus fromId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (DictionaryEntryStatus status : DictionaryEntryStatus.values()) {
            if (status.getId().equals(id)) {
                return status;
            }
        }
        return null;
    }
}