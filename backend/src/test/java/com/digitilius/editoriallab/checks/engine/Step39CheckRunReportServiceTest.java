// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

class Step39CheckRunReportServiceTest {

    CheckRunReportService service;

    @BeforeEach
    void setUp() {
        service = new CheckRunReportService(new ObjectMapper());
    }

    @Test
    void newQueuedReportMarksBlocksPending() {
        String json = service.newQueuedReport(List.of("a", "b"));
        ObjectNode root = service.parseReport(json);
        assertThat(service.blockStatus(root, "a")).isEqualTo("pending");
        assertThat(service.blockStatus(root, "b")).isEqualTo("pending");
    }

    @Test
    void mergeAndTerminalDetection() {
        ObjectNode root = service.parseReport("{}");
        UUID id = UUID.randomUUID();
        String json = service.mergeBlockSuccess(
                root, "block-a", List.of(id), Map.of("droppedFindings", 0), Map.of("customKey", "v"));
        ObjectNode merged = service.parseReport(json);
        assertThat(service.blockStatus(merged, "block-a")).isEqualTo("ok");
        assertThat(service.findingIds(merged, "block-a")).containsExactly(id);
        assertThat(service.allTerminal(merged, List.of("block-a"))).isTrue();
        assertThat(service.anyOk(merged, List.of("block-a"))).isTrue();

        merged = service.parseReport(service.mergeBlockFailed(merged, "block-b", "boom", Map.of()));
        assertThat(service.allTerminal(merged, List.of("block-a", "block-b"))).isTrue();
        assertThat(service.anyOk(merged, List.of("block-a", "block-b"))).isTrue();
    }
}