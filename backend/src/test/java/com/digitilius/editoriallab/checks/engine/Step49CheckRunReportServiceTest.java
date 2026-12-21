// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

class Step49CheckRunReportServiceTest {

    CheckRunReportService service;

    @BeforeEach
    void setUp() {
        service = new CheckRunReportService(new ObjectMapper());
    }

    @Test
    void mergeBlockSkippedWritesStatusAndEmptyFindings() {
        ObjectNode root = service.parseReport("{}");
        String json = service.mergeBlockSkipped(
                root, "block-a", CheckRunReportService.SKIPPED_NO_PROMPT);
        ObjectNode merged = service.parseReport(json);
        assertThat(service.blockStatus(merged, "block-a")).isEqualTo(CheckRunReportService.SKIPPED_NO_PROMPT);
        assertThat(service.findingIds(merged, "block-a")).isEmpty();
        assertThat(merged.path("blocks").path("block-a").has("error")).isFalse();
    }

    @Test
    void mergeBlockSkippedRejectsUnknownStatus() {
        ObjectNode root = service.parseReport("{}");
        assertThatThrownBy(() -> service.mergeBlockSkipped(root, "x", "pending"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void allTerminalIncludesSkippedStatuses() {
        ObjectNode root = service.parseReport("{}");
        service.mergeBlockSkipped(root, "a", CheckRunReportService.SKIPPED_NO_INPUT);
        service.mergeBlockSkipped(root, "b", CheckRunReportService.SKIPPED_NO_PROMPT);
        assertThat(service.allTerminal(root, List.of("a", "b"))).isTrue();
        assertThat(service.anyOk(root, List.of("a", "b"))).isFalse();
        assertThat(service.anyFailed(root, List.of("a", "b"))).isFalse();
    }

    @Test
    void anyFailedDetectsFailedBlocksOnly() {
        ObjectNode root = service.parseReport("{}");
        root = service.parseReport(service.mergeBlockFailed(root, "fail", "err", null));
        service.mergeBlockSkipped(root, "skip", CheckRunReportService.SKIPPED_NO_INPUT);
        assertThat(service.anyFailed(root, List.of("fail", "skip"))).isTrue();
        assertThat(service.allTerminal(root, List.of("fail", "skip"))).isTrue();
    }
}