// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum FindingType implements EnumClass<String> {

    TYPOGRAPHY("typography"),
    STYLE("style"),
    GLOSSARY("glossary"),
    REQUIREMENT("requirement"),
    FACT("fact"),
    RISK("risk"),
    AI_SIGNAL("ai_signal"),
    GAP("gap"),
    COMMENT("comment");

    private final String id;

    FindingType(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static FindingType fromId(String id) {
        for (FindingType at : FindingType.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}