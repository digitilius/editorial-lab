// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum CheckType implements EnumClass<String> {

    TYPOGRAPHY("typography"),
    STYLE("style"),
    GLOSSARY("glossary"),
    REQUIREMENTS("requirements"),
    FACTS("facts"),
    RISKS("risks"),
    AI_SIGNAL("ai_signal");

    private final String id;

    CheckType(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static CheckType fromId(String id) {
        for (CheckType at : CheckType.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}
