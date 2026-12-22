// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import org.springframework.lang.Nullable;

import java.util.List;

public record OutlineState(
        int revision,
        @Nullable String thesis,
        @Nullable String angle,
        List<StoredOutlineItem> items
) {

    public record StoredOutlineItem(
            String id,
            String text,
            @Nullable List<String> sourceRefs,
            List<StoredOutlineItem> children
    ) {}
}