// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum ArticleState implements EnumClass<Integer> {

    ASSIGNMENT(10),
    DRAFT(20),
    REVIEW(30),
    MEANING_CLOSED(40),
    VERIFIED(50),
    AGREED(60),
    READY_TO_RELEASE(70),
    PUBLISHED(80),
    CORRECTED(90),
    REJECTED(100);

    private final Integer id;

    ArticleState(Integer id) {
        this.id = id;
    }

    public Integer getId() {
        return id;
    }

    @Nullable
    public static ArticleState fromId(Integer id) {
        for (ArticleState at : ArticleState.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}