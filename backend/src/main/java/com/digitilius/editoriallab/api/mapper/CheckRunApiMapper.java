// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.BlockReport;
import com.digitilius.editoriallab.api.generated.model.CheckRunReport;
import com.digitilius.editoriallab.api.generated.model.CheckType;
import com.digitilius.editoriallab.api.generated.model.RunScope;
import com.digitilius.editoriallab.checks.engine.CheckRunReportService;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component("editlab_CheckRunApiMapper")
public class CheckRunApiMapper {

    private static final Map<String, BlockReport.StatusEnum> TERMINAL_BLOCK_STATUS = Map.of(
            "ok", BlockReport.StatusEnum.DONE,
            "failed", BlockReport.StatusEnum.FAILED,
            "skipped_no_prompt", BlockReport.StatusEnum.SKIPPED_NO_PROMPT,
            "skipped_no_input", BlockReport.StatusEnum.SKIPPED_NO_INPUT);

    private final ArticleApiMapper articleApiMapper;
    private final CheckRunReportService checkRunReportService;
    private final ObjectMapper objectMapper;

    public CheckRunApiMapper(
            ArticleApiMapper articleApiMapper,
            CheckRunReportService checkRunReportService,
            ObjectMapper objectMapper) {
        this.articleApiMapper = articleApiMapper;
        this.checkRunReportService = checkRunReportService;
        this.objectMapper = objectMapper;
    }

    public List<com.digitilius.editoriallab.api.generated.model.CheckRun> toCheckRuns(
            List<CheckRun> entities,
            Map<UUID, Map<String, Integer>> findingCountsByRun) {
        return entities.stream()
                .map(entity -> toCheckRun(entity, findingCountsByRun.getOrDefault(entity.getId(), Map.of())))
                .toList();
    }

    public com.digitilius.editoriallab.api.generated.model.CheckRun toCheckRun(
            CheckRun entity,
            Map<String, Integer> findingCounts) {
        com.digitilius.editoriallab.entity.CheckType entityCheckType = entity.getCheckType();
        CheckType apiCheckType = CheckType.fromValue(entityCheckType.getId());
        com.digitilius.editoriallab.api.generated.model.CheckRun model =
                new com.digitilius.editoriallab.api.generated.model.CheckRun(
                        entity.getId(),
                        entity.getArticle().getId(),
                        articleApiMapper.toVersionSummary(entity.getTextVersion()),
                        apiCheckType,
                        toApiStatus(entity.getStatus()));

        com.digitilius.editoriallab.entity.RunScope entityScope = entity.getScope();
        if (entityScope != null && entityScope.getId() != null) {
            model.setScope(RunScope.fromValue(entityScope.getId()));
        }
        model.setSelfCheck(entity.getSelfCheck());
        model.setInitiator(articleApiMapper.toMemberRef(entity.getInitiator()));

        if (entity.getStartedAt() != null) {
            model.setStartedAt(JsonNullable.of(entity.getStartedAt()));
        }
        if (entity.getFinishedAt() != null) {
            model.setFinishedAt(JsonNullable.of(entity.getFinishedAt()));
        }
        if (entity.getError() != null) {
            model.setError(JsonNullable.of(entity.getError()));
        }

        CheckRunReport report = buildReport(entity.getReport());
        if (report != null) {
            model.setReport(report);
        }

        if (!findingCounts.isEmpty()) {
            model.setFindingCounts(new HashMap<>(findingCounts));
        }
        return model;
    }

    @Nullable
    private CheckRunReport buildReport(@Nullable String reportJson) {
        if (reportJson == null || reportJson.isBlank() || "{}".equals(reportJson.trim())) {
            return null;
        }
        ObjectNode root = checkRunReportService.parseReport(reportJson);
        if (!root.has("blocks") || !root.get("blocks").isObject()) {
            return null;
        }
        ObjectNode blocks = (ObjectNode) root.get("blocks");
        Map<String, BlockReport> apiBlocks = new HashMap<>();
        Iterator<Map.Entry<String, tools.jackson.databind.JsonNode>> fields = blocks.properties().iterator();
        while (fields.hasNext()) {
            Map.Entry<String, tools.jackson.databind.JsonNode> entry = fields.next();
            if (!entry.getValue().isObject()) {
                continue;
            }
            BlockReport blockReport = toBlockReport((ObjectNode) entry.getValue());
            if (blockReport != null) {
                apiBlocks.put(entry.getKey(), blockReport);
            }
        }
        if (apiBlocks.isEmpty()) {
            return null;
        }
        return new CheckRunReport().blocks(apiBlocks);
    }

    @Nullable
    BlockReport toBlockReport(ObjectNode block) {
        String internalStatus = block.has("status") ? block.get("status").asString() : null;
        if (internalStatus == null || "pending".equals(internalStatus)) {
            return null;
        }
        BlockReport.StatusEnum apiStatus = TERMINAL_BLOCK_STATUS.get(internalStatus);
        if (apiStatus == null) {
            return null;
        }
        BlockReport report = new BlockReport(apiStatus);

        if (block.has("metrics") && block.get("metrics").isObject()) {
            Map<String, BigDecimal> metrics = new HashMap<>();
            block.get("metrics").properties().forEach(metric -> {
                if (metric.getValue().isNumber()) {
                    metrics.put(metric.getKey(), metric.getValue().decimalValue());
                }
            });
            if (!metrics.isEmpty()) {
                report.setMetrics(metrics);
            }
        }

        Map<String, Object> data = new HashMap<>();
        block.properties().forEach(field -> {
            String key = field.getKey();
            if ("status".equals(key)
                    || "findingIds".equals(key)
                    || "error".equals(key)
                    || "metrics".equals(key)) {
                return;
            }
            data.put(key, objectMapper.convertValue(field.getValue(), Object.class));
        });
        if (!data.isEmpty()) {
            report.setData(data);
        }
        return report;
    }

    private static com.digitilius.editoriallab.api.generated.model.CheckRunStatus toApiStatus(
            @Nullable CheckRunStatus status) {
        if (status == null) {
            throw new IllegalStateException("CheckRun status is required");
        }
        return com.digitilius.editoriallab.api.generated.model.CheckRunStatus.fromValue(
                switch (status) {
                    case QUEUED -> "queued";
                    case RUNNING -> "running";
                    case DONE -> "done";
                    case FAILED -> "failed";
                    case OUTDATED -> "outdated";
                });
    }
}