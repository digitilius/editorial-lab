// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum WorkSubjectType implements EnumClass<String> {

    ARTICLE("ARTICLE"),
    DIGEST("DIGEST"),
    GLOSSARY_ENTRY("GLOSSARY_ENTRY");

    private final String id;

    WorkSubjectType(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public static WorkSubjectType fromId(String id) {
        if (id == null) {
            return null;
        }
        for (WorkSubjectType type : values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        return null;
    }
}