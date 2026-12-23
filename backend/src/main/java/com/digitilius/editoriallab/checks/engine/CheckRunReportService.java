// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@Component("editlab_CheckRunReportService")
public class CheckRunReportService {

    public static final String EMPTY_REPORT = "{}";
    public static final String SKIPPED_NO_PROMPT = "skipped_no_prompt";
    public static final String SKIPPED_NO_INPUT = "skipped_no_input";

    private final ObjectMapper objectMapper;

    public CheckRunReportService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String newQueuedReport(List<String> blockDescriptorIds) {
        if (blockDescriptorIds.isEmpty()) {
            return EMPTY_REPORT;
        }
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode blocks = root.putObject("blocks");
        for (String blockId : blockDescriptorIds) {
            blocks.putObject(blockId).put("status", "pending");
        }
        return write(root);
    }

    public ObjectNode parseReport(String reportJson) {
        if (reportJson == null || reportJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return (ObjectNode) objectMapper.readTree(reportJson);
        } catch (JacksonException e) {
            throw new IllegalStateException("Invalid CheckRun.report JSON", e);
        }
    }

    public String blockStatus(ObjectNode reportRoot, String blockDescriptorId) {
        ObjectNode block = blockNode(reportRoot, blockDescriptorId);
        if (block == null) {
            return null;
        }
        return block.has("status") ? block.get("status").asString() : null;
    }

    public List<UUID> findingIds(ObjectNode reportRoot, String blockDescriptorId) {
        ObjectNode block = blockNode(reportRoot, blockDescriptorId);
        if (block == null || !block.has("findingIds")) {
            return List.of();
        }
        List<UUID> ids = new ArrayList<>();
        for (var element : block.withArrayProperty("findingIds")) {
            ids.add(UUID.fromString(element.asString()));
        }
        return List.copyOf(ids);
    }

    public boolean isTerminalStatus(@org.springframework.lang.Nullable String status) {
        return "ok".equals(status)
                || "failed".equals(status)
                || SKIPPED_NO_PROMPT.equals(status)
                || SKIPPED_NO_INPUT.equals(status);
    }

    public boolean allTerminal(ObjectNode reportRoot, List<String> expectedBlockIds) {
        return expectedBlockIds.stream()
                .allMatch(id -> isTerminalStatus(blockStatus(reportRoot, id)));
    }

    public boolean anyOk(ObjectNode reportRoot, List<String> expectedBlockIds) {
        return expectedBlockIds.stream().anyMatch(id -> "ok".equals(blockStatus(reportRoot, id)));
    }

    public boolean anyFailed(ObjectNode reportRoot, List<String> expectedBlockIds) {
        return expectedBlockIds.stream().anyMatch(id -> "failed".equals(blockStatus(reportRoot, id)));
    }

    public String mergeBlockSuccess(
            ObjectNode reportRoot,
            String blockDescriptorId,
            List<UUID> findingIds,
            Map<String, Number> metrics,
            Map<String, Object> blockReport) {
        ObjectNode blocks = blocksObject(reportRoot);
        ObjectNode block = blocks.putObject(blockDescriptorId);
        block.put("status", "ok");
        ArrayNode idArray = block.putArray("findingIds");
        for (UUID id : findingIds) {
            idArray.add(id.toString());
        }
        if (metrics != null && !metrics.isEmpty()) {
            ObjectNode metricsNode = block.putObject("metrics");
            metrics.forEach((key, value) -> metricsNode.putPOJO(key, value));
        }
        if (blockReport != null && !blockReport.isEmpty()) {
            for (Map.Entry<String, Object> entry : blockReport.entrySet()) {
                String key = entry.getKey();
                if ("status".equals(key)
                        || "findingIds".equals(key)
                        || "metrics".equals(key)
                        || "error".equals(key)) {
                    continue;
                }
                block.putPOJO(key, entry.getValue());
            }
        }
        return write(reportRoot);
    }

    public String mergeBlockFailed(
            ObjectNode reportRoot,
            String blockDescriptorId,
            String error,
            Map<String, Number> metrics) {
        ObjectNode blocks = blocksObject(reportRoot);
        ObjectNode block = blocks.putObject(blockDescriptorId);
        block.put("status", "failed");
        block.putArray("findingIds");
        if (error != null && !error.isBlank()) {
            block.put("error", truncateError(error));
        }
        if (metrics != null && !metrics.isEmpty()) {
            ObjectNode metricsNode = block.putObject("metrics");
            metrics.forEach((key, value) -> metricsNode.putPOJO(key, value));
        }
        return write(reportRoot);
    }

    public void resetBlockToPending(ObjectNode reportRoot, String blockDescriptorId) {
        ObjectNode block = blockNode(reportRoot, blockDescriptorId);
        if (block == null) {
            return;
        }
        block.put("status", "pending");
        block.remove("error");
    }

    public String writeReport(ObjectNode reportRoot) {
        return write(reportRoot);
    }

    public String mergeBlockSkipped(ObjectNode reportRoot, String blockDescriptorId, String status) {
        if (!SKIPPED_NO_PROMPT.equals(status) && !SKIPPED_NO_INPUT.equals(status)) {
            throw new IllegalArgumentException("Invalid skipped block status: " + status);
        }
        ObjectNode blocks = blocksObject(reportRoot);
        ObjectNode block = blocks.putObject(blockDescriptorId);
        block.put("status", status);
        block.putArray("findingIds");
        return write(reportRoot);
    }

    private static String truncateError(String message) {
        int max = 500;
        if (message.length() <= max) {
            return message;
        }
        return message.substring(0, max - 1) + "…";
    }

    private ObjectNode blocksObject(ObjectNode reportRoot) {
        if (reportRoot.has("blocks") && reportRoot.get("blocks").isObject()) {
            return (ObjectNode) reportRoot.get("blocks");
        }
        return reportRoot.putObject("blocks");
    }

    private static ObjectNode blockNode(ObjectNode reportRoot, String blockDescriptorId) {
        if (!reportRoot.has("blocks") || !reportRoot.get("blocks").isObject()) {
            return null;
        }
        ObjectNode blocks = (ObjectNode) reportRoot.get("blocks");
        if (!blocks.has(blockDescriptorId) || !blocks.get(blockDescriptorId).isObject()) {
            return null;
        }
        return (ObjectNode) blocks.get(blockDescriptorId);
    }

    private String write(ObjectNode root) {
        try {
            return objectMapper.writeValueAsString(root);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize CheckRun.report", e);
        }
    }

    public static Map<String, Number> mergeMetrics(Map<String, Number> base, Map<String, Number> extra) {
        if (base.isEmpty() && (extra == null || extra.isEmpty())) {
            return Map.of();
        }
        Map<String, Number> merged = new LinkedHashMap<>();
        if (base != null) {
            merged.putAll(base);
        }
        if (extra != null) {
            merged.putAll(extra);
        }
        return Map.copyOf(merged);
    }
}