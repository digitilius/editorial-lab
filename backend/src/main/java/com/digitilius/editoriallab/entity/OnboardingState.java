// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum OnboardingState implements EnumClass<String> {

    PENDING("PENDING"),
    DONE("DONE"),
    SKIPPED("SKIPPED");

    private final String id;

    OnboardingState(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public static OnboardingState fromId(String id) {
        if (id == null) {
            return null;
        }
        for (OnboardingState state : values()) {
            if (state.id.equals(id)) {
                return state;
            }
        }
        return null;
    }
}