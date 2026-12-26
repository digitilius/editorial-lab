// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum PromptPurpose implements EnumClass<String> {

    CHECK("check"),
    WRITER("writer"),
    CHAT("chat"),
    TRANSLATION("translation");

    private final String id;

    PromptPurpose(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static PromptPurpose fromId(String id) {
        for (PromptPurpose at : PromptPurpose.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}