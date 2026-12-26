// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.adapter;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicationAdapterRegistryTest {

    @Test
    void rejectsDuplicateAdapterTypes() {
        assertThatThrownBy(() -> new PublicationAdapterRegistry(List.of(new StubAdapter("wordpress"), new StubAdapter("wordpress"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Duplicate");
    }

    @Test
    void findsRegisteredAdapter() {
        PublicationAdapterRegistry registry = new PublicationAdapterRegistry(List.of(new StubAdapter("wordpress")));
        assertThat(registry.find("wordpress")).isPresent();
        assertThat(registry.isKnownType("WordPress")).isTrue();
    }

    private static final class StubAdapter implements PublicationAdapter {
        private final String type;

        StubAdapter(String type) {
            this.type = type;
        }

        @Override
        public String adapterType() {
            return type;
        }

        @Override
        public PublicationResult publish(PublicationRequest request) {
            return new PublicationResult("1", "https://example.com/p");
        }
    }
}