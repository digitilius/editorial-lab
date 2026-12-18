// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.BlockReport;
import com.digitilius.editoriallab.checks.engine.CheckRunReportService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

class CheckRunApiMapperTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final CheckRunApiMapper mapper = new CheckRunApiMapper(
            new ArticleApiMapper(objectMapper),
            new CheckRunReportService(objectMapper),
            objectMapper);

    @Test
    void pendingBlockOmittedFromApiShape() {
        ObjectNode block = objectMapper.createObjectNode().put("status", "pending");
        assertThat(mapper.toBlockReport(block)).isNull();
    }

    @Test
    void okMapsToDoneWithoutInternalFields() {
        ObjectNode block = objectMapper.createObjectNode();
        block.put("status", "ok");
        block.putArray("findingIds").add("00000000-0000-0000-0000-000000000001");
        block.put("error", "ignored");
        block.put("custom", "value");

        BlockReport report = mapper.toBlockReport(block);
        assertThat(report).isNotNull();
        assertThat(report.getStatus()).isEqualTo(BlockReport.StatusEnum.DONE);
        assertThat(report.getMetrics()).isEmpty();
        assertThat(report.getData()).isInstanceOf(java.util.Map.class);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> data = (java.util.Map<String, Object>) report.getData();
        assertThat(data).containsEntry("custom", "value");
        assertThat(data).doesNotContainKeys("status", "findingIds", "error", "metrics");
    }

    @Test
    void failedBlockMapsWithMetrics() {
        ObjectNode block = objectMapper.createObjectNode();
        block.put("status", "failed");
        block.putObject("metrics").put("durationMs", 42);

        BlockReport report = mapper.toBlockReport(block);
        assertThat(report).isNotNull();
        assertThat(report.getStatus()).isEqualTo(BlockReport.StatusEnum.FAILED);
        assertThat(report.getMetrics()).containsEntry("durationMs", java.math.BigDecimal.valueOf(42));
    }
}