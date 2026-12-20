// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum PromptStatus implements EnumClass<Integer> {

    DRAFT(10),
    ON_REVIEW(20),
    APPROVED(30),
    RETIRED(40);

    private final Integer id;

    PromptStatus(Integer id) {
        this.id = id;
    }

    public Integer getId() {
        return id;
    }

    @Nullable
    public static PromptStatus fromId(Integer id) {
        for (PromptStatus at : PromptStatus.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}