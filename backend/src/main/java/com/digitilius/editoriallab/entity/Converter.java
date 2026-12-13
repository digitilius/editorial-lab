// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum Converter implements EnumClass<String> {

    PANDOC("pandoc"),
    DOCX4J("docx4j");

    private final String id;

    Converter(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static Converter fromId(String id) {
        for (Converter at : Converter.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}