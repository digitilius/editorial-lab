// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

/**
 * Kind of a work action; the ids are the API {@code WorkActionType} values.
 */
public enum WorkActionType implements EnumClass<String> {

    SELF_CHECK("self_check"),
    WRITE("write"),
    REVIEW("review"),
    CLOSE_MEANING("close_meaning"),
    RELEASE("release"),
    DIGEST_SELECT("digest_select"),
    PROOFREAD("proofread"),
    GLOSSARY_REVIEW("glossary_review");

    private final String id;

    WorkActionType(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static WorkActionType fromId(String id) {
        for (WorkActionType at : WorkActionType.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}
