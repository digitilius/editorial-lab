// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum FactVerdict implements EnumClass<Integer> {

    FALSE(10),
    DISPUTED(20),
    NOT_FOUND(30),
    CONFIRMED(40);

    private final Integer id;

    FactVerdict(Integer id) {
        this.id = id;
    }

    public Integer getId() {
        return id;
    }

    @Nullable
    public static FactVerdict fromId(Integer id) {
        for (FactVerdict at : FactVerdict.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}