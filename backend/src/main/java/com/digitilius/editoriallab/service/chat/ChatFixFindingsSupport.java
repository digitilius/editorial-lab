// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.checks.model.Suggestion;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.TextVersion;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component("editlab_ChatFixFindingsSupport")
public class ChatFixFindingsSupport {

    private final DataManager dataManager;
    private final ObjectMapper objectMapper;
    private final FetchPlan anchorFetchPlan;

    public ChatFixFindingsSupport(DataManager dataManager, ObjectMapper objectMapper, FetchPlans fetchPlans) {
        this.dataManager = dataManager;
        this.objectMapper = objectMapper;
        this.anchorFetchPlan = fetchPlans.builder(com.digitilius.editoriallab.entity.Anchor.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("textVersion", FetchPlan.INSTANCE_NAME)
                .add("finding", FetchPlan.INSTANCE_NAME)
                .build();
    }

    public Optional<FixFindingsBundle> resolveForPostStep(Article article, List<UUID> requestedIds) {
        if (requestedIds == null || requestedIds.isEmpty()) {
            return Optional.empty();
        }
        TextVersion currentVersion = article.getCurrentVersion();
        if (currentVersion == null || currentVersion.getId() == null) {
            return Optional.empty();
        }

        List<UUID> orderedIds = dedupePreserveOrder(requestedIds);
        List<Finding> loaded = dataManager.load(Finding.class)
                .query("select f from editlab_Finding f "
                        + "where f.article.id = :articleId and f.id in :ids")
                .parameter("articleId", article.getId())
                .parameter("ids", orderedIds)
                .list();
        Map<UUID, Finding> byId = loaded.stream().collect(Collectors.toMap(Finding::getId, Function.identity()));

        List<Finding> openInOrder = new ArrayList<>();
        for (UUID id : orderedIds) {
            Finding finding = byId.get(id);
            if (finding != null && finding.getStatus().isOpen()) {
                openInOrder.add(finding);
            }
        }
        if (openInOrder.isEmpty()) {
            return Optional.empty();
        }

        List<UUID> findingIds = openInOrder.stream().map(Finding::getId).toList();
        Map<UUID, List<com.digitilius.editoriallab.entity.Anchor>> anchorsByFinding =
                loadAnchorsOnCurrentVersion(findingIds, currentVersion.getId());

        Set<String> anchorBlockIds = new LinkedHashSet<>();
        List<FindingRow> rows = new ArrayList<>();
        for (Finding finding : openInOrder) {
            List<com.digitilius.editoriallab.entity.Anchor> anchors =
                    anchorsByFinding.getOrDefault(finding.getId(), List.of());
            List<AnchorPrompt> anchorPrompts = new ArrayList<>();
            for (com.digitilius.editoriallab.entity.Anchor anchor : anchors) {
                anchorBlockIds.add(anchor.getBlockId());
                anchorPrompts.add(new AnchorPrompt(anchor.getBlockId(), anchor.getQuote()));
            }
            rows.add(new FindingRow(
                    finding.getId(),
                    finding.getType().getId(),
                    severityForPrompt(finding),
                    finding.getTitle() == null ? "" : finding.getTitle(),
                    finding.getExplanation() == null ? "" : finding.getExplanation(),
                    suggestionForPrompt(finding.getSuggestion()),
                    anchorPrompts));
        }

        if (anchorBlockIds.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new FixFindingsBundle(rows, anchorBlockIds));
    }

    public String findingsJson(FixFindingsBundle bundle) {
        List<Map<String, Object>> payload = new ArrayList<>();
        for (FindingRow row : bundle.findings()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.id().toString());
            item.put("type", row.type());
            item.put("severity", row.severity());
            item.put("title", row.title());
            item.put("explanation", row.explanation());
            item.put("suggestion", row.suggestion());
            List<Map<String, String>> anchors = new ArrayList<>();
            for (AnchorPrompt anchor : row.anchors()) {
                Map<String, String> entry = new LinkedHashMap<>();
                entry.put("blockId", anchor.blockId());
                entry.put("quote", anchor.quote() == null ? "" : anchor.quote());
                anchors.add(entry);
            }
            item.put("anchors", anchors);
            payload.add(item);
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            return "[]";
        }
    }

    private static List<UUID> dedupePreserveOrder(List<UUID> requestedIds) {
        return new ArrayList<>(new LinkedHashSet<>(requestedIds));
    }

    private Map<UUID, List<com.digitilius.editoriallab.entity.Anchor>> loadAnchorsOnCurrentVersion(
            List<UUID> findingIds, UUID targetVersionId) {
        if (findingIds.isEmpty()) {
            return Map.of();
        }
        List<com.digitilius.editoriallab.entity.Anchor> anchors = dataManager
                .load(com.digitilius.editoriallab.entity.Anchor.class)
                .query("select a from editlab_Anchor a "
                        + "where a.finding.id in :findingIds and a.textVersion.id = :targetVersionId")
                .parameter("findingIds", findingIds)
                .parameter("targetVersionId", targetVersionId)
                .fetchPlan(anchorFetchPlan)
                .list();
        Map<UUID, List<com.digitilius.editoriallab.entity.Anchor>> grouped = new LinkedHashMap<>();
        for (com.digitilius.editoriallab.entity.Anchor anchor : anchors) {
            grouped.computeIfAbsent(anchor.getFinding().getId(), ignored -> new ArrayList<>()).add(anchor);
        }
        return grouped;
    }

    @Nullable
    private String severityForPrompt(Finding finding) {
        return ApiMapperSupport.severityToApi(finding.getSeverity());
    }

    private String suggestionForPrompt(@Nullable String suggestionJson) {
        if (suggestionJson == null) {
            return "";
        }
        if (suggestionJson.isBlank()) {
            return "";
        }
        try {
            Suggestion parsed = objectMapper.readValue(suggestionJson, Suggestion.class);
            return parsed.replace() == null ? "" : parsed.replace();
        } catch (JacksonException e) {
            return suggestionJson;
        }
    }

    public record FixFindingsBundle(List<FindingRow> findings, Set<String> anchorBlockIds) {}

    public record FindingRow(
            UUID id,
            String type,
            @Nullable String severity,
            String title,
            String explanation,
            String suggestion,
            List<AnchorPrompt> anchors) {}

    public record AnchorPrompt(String blockId, @Nullable String quote) {}
}