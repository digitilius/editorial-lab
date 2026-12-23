// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.UsageRecord;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service("editlab_PromptVersionUsageService")
public class PromptVersionUsageService {

    private static final int ROW_LIMIT = 500;
    private static final int EXCERPT_MAX_LENGTH = 120;
    private static final String EXCERPT_ELLIPSIS = "…";

    private final DataManager dataManager;
    private final FetchPlans fetchPlans;

    public PromptVersionUsageService(DataManager dataManager, FetchPlans fetchPlans) {
        this.dataManager = dataManager;
        this.fetchPlans = fetchPlans;
    }

    public PromptVersionUsage loadUsage(UUID promptVersionId) {
        return new PromptVersionUsage(
                loadCheckRuns(promptVersionId),
                loadChatMessages(promptVersionId),
                loadTextVersions(promptVersionId));
    }

    private List<PromptVersionUsage.CheckRunUsageRow> loadCheckRuns(UUID promptVersionId) {
        FetchPlan fetchPlan = fetchPlans.builder(UsageRecord.class)
                .add("run", runBuilder -> runBuilder
                        .add("startedAt")
                        .add("checkType")
                        .add("status")
                        .add("error")
                        .add("article", articleBuilder -> articleBuilder
                                .add("number")
                                .add("title")
                                .add("office", officeBuilder -> officeBuilder.add("name"))))
                .build();

        List<UsageRecord> records = dataManager.load(UsageRecord.class)
                .query("""
                        select ur from editlab_UsageRecord ur
                        where ur.promptVersion.id = :pvId and ur.run is not null
                        order by ur.run.startedAt desc
                        """)
                .parameter("pvId", promptVersionId)
                .maxResults(ROW_LIMIT)
                .fetchPlan(fetchPlan)
                .list();

        Map<UUID, CheckRun> runsById = new LinkedHashMap<>();
        for (UsageRecord record : records) {
            CheckRun run = record.getRun();
            if (run != null && run.getId() != null) {
                runsById.putIfAbsent(run.getId(), run);
            }
        }

        List<PromptVersionUsage.CheckRunUsageRow> rows = new ArrayList<>(runsById.size());
        for (CheckRun run : runsById.values()) {
            rows.add(new PromptVersionUsage.CheckRunUsageRow(
                    run.getStartedAt(),
                    articleSummary(run.getArticle()),
                    run.getCheckType(),
                    run.getStatus(),
                    run.getError()));
        }
        return rows;
    }

    private List<PromptVersionUsage.ChatMessageUsageRow> loadChatMessages(UUID promptVersionId) {
        FetchPlan fetchPlan = fetchPlans.builder(ChatMessage.class)
                .add("at")
                .add("authorKind")
                .add("text")
                .add("article", articleBuilder -> articleBuilder
                        .add("number")
                        .add("title")
                        .add("office", officeBuilder -> officeBuilder.add("name")))
                .build();

        return dataManager.load(ChatMessage.class)
                .query("""
                        select m from editlab_ChatMessage m
                        where m.promptVersion.id = :pvId
                        order by m.at desc
                        """)
                .parameter("pvId", promptVersionId)
                .maxResults(ROW_LIMIT)
                .fetchPlan(fetchPlan)
                .list()
                .stream()
                .map(message -> new PromptVersionUsage.ChatMessageUsageRow(
                        message.getAt(),
                        articleSummary(message.getArticle()),
                        message.getAuthorKind(),
                        truncateExcerpt(message.getText())))
                .toList();
    }

    private List<PromptVersionUsage.TextVersionUsageRow> loadTextVersions(UUID promptVersionId) {
        FetchPlan fetchPlan = fetchPlans.builder(TextVersion.class)
                .add("number")
                .add("reason")
                .add("authorKind")
                .add("article", articleBuilder -> articleBuilder
                        .add("number")
                        .add("title")
                        .add("office", officeBuilder -> officeBuilder.add("name")))
                .build();

        return dataManager.load(TextVersion.class)
                .query("""
                        select tv from editlab_TextVersion tv
                        where tv.promptVersion.id = :pvId
                        order by tv.number desc
                        """)
                .parameter("pvId", promptVersionId)
                .maxResults(ROW_LIMIT)
                .fetchPlan(fetchPlan)
                .list()
                .stream()
                .map(version -> new PromptVersionUsage.TextVersionUsageRow(
                        version.getNumber(),
                        articleSummary(version.getArticle()),
                        version.getReason(),
                        version.getAuthorKind()))
                .toList();
    }

    static String articleSummary(Article article) {
        if (article == null) {
            return "";
        }
        EditorialOffice office = article.getOffice();
        String officeName = office != null ? office.getName() : "?";
        Long number = article.getNumber();
        String numberPart = number != null ? "#" + number : "#?";
        String title = article.getTitle() != null ? article.getTitle() : "";
        return officeName + " / " + numberPart + " " + title;
    }

    private static String truncateExcerpt(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String singleLine = text.replace('\r', ' ').replace('\n', ' ').trim();
        if (singleLine.length() <= EXCERPT_MAX_LENGTH) {
            return singleLine;
        }
        return singleLine.substring(0, EXCERPT_MAX_LENGTH) + EXCERPT_ELLIPSIS;
    }
}
