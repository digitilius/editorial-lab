// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.registry;

import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckType;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Index of all {@link CheckBlock} beans by id and {@link CheckType}. */
@Component
public class CheckBlockRegistry {

    private final Map<String, CheckBlock> byId;
    private final List<CheckBlock> registrationOrder;

    public CheckBlockRegistry(List<CheckBlock> blocks) {
        List<CheckBlock> ordered = blocks == null ? List.of() : List.copyOf(blocks);
        Map<String, CheckBlock> map = new LinkedHashMap<>();
        for (CheckBlock block : ordered) {
            BlockDescriptor descriptor = block.descriptor();
            if (descriptor == null) {
                throw new IllegalStateException(
                        "CheckBlock returned null descriptor: " + block.getClass().getName());
            }
            String id = descriptor.id();
            if (id == null || id.isBlank()) {
                throw new IllegalStateException(
                        "CheckBlock descriptor id is null or blank: " + block.getClass().getName());
            }
            if (descriptor.checkType() == null) {
                throw new IllegalStateException(
                        "CheckBlock descriptor checkType is null for id '" + id + "': "
                                + block.getClass().getName());
            }
            CheckBlock existing = map.putIfAbsent(id, block);
            if (existing != null) {
                throw new IllegalStateException(
                        "Duplicate CheckBlock id '" + id + "': " + existing.getClass().getName() + " and "
                                + block.getClass().getName());
            }
        }
        this.byId = Collections.unmodifiableMap(map);
        this.registrationOrder = List.copyOf(ordered);
    }

    public Optional<CheckBlock> findById(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    public List<CheckBlock> byCheckType(CheckType checkType) {
        return registrationOrder.stream()
                .filter(block -> block.descriptor().checkType() == checkType)
                .toList();
    }

    public List<CheckBlock> all() {
        return registrationOrder;
    }
}