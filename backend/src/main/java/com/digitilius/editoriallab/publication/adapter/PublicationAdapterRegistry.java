// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.adapter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component("editlab_PublicationAdapterRegistry")
public class PublicationAdapterRegistry {

    private final Map<String, PublicationAdapter> byType;

    public PublicationAdapterRegistry(List<PublicationAdapter> adapters) {
        Map<String, PublicationAdapter> map = new HashMap<>();
        for (PublicationAdapter adapter : adapters) {
            String type = adapter.adapterType();
            if (type == null || type.isBlank()) {
                throw new IllegalStateException("PublicationAdapter returned blank adapterType");
            }
            String key = type.strip().toLowerCase();
            if (map.containsKey(key)) {
                throw new IllegalStateException("Duplicate PublicationAdapter for type: " + key);
            }
            map.put(key, adapter);
        }
        this.byType = Map.copyOf(map);
    }

    public boolean isKnownType(String adapterType) {
        return adapterType != null && byType.containsKey(adapterType.strip().toLowerCase());
    }

    public Optional<PublicationAdapter> find(String adapterType) {
        if (adapterType == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byType.get(adapterType.strip().toLowerCase()));
    }

    public List<String> registeredAdapterTypes() {
        return byType.keySet().stream().sorted().toList();
    }
}