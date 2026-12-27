// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.checks.model.Suggestion;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.Discussion;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.llm.JsonSchema;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.service.OfficeStyleguideService;
import com.digitilius.editoriallab.translation.llm.PlatformTranslationSchemaLoader;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import io.jmix.core.Sort;
import io.jmix.core.security.SystemAuthenticator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Component("editlab_TranslationReviseContextBuilder")
public class TranslationReviseContextBuilder {

    private static final Logger LOG = LoggerFactory.getLogger(TranslationReviseContextBuilder.class);

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final ObjectMapper objectMapper;
    private final TranslationGlossaryLoader glossaryLoader;
    private final OfficeStyleguideService officeStyleguideService;
    private final PlatformTranslationSchemaLoader schemaLoader;
    private final FetchPlan anchorFetchPlan;

    public TranslationReviseContextBuilder(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            ObjectMapper objectMapper,
            TranslationGlossaryLoader glossaryLoader,
            OfficeStyleguideService officeStyleguideService,
            PlatformTranslationSchemaLoader schemaLoader,
            FetchPlans fetchPlans) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.objectMapper = objectMapper;
        this.glossaryLoader = glossaryLoader;
        this.officeStyleguideService = officeStyleguideService;
        this.schemaLoader = schemaLoader;
        this.anchorFetchPlan = fetchPlans.builder(com.digitilius.editoriallab.entity.Anchor.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("textVersion", FetchPlan.INSTANCE_NAME)
                .build();
    }

    public LlmRequest<JsonNode> buildReviseRequest(
            UUID articleId,
            UUID officeId,
            TranslationOriginalTextService.ResolvedOriginal original) {
        return systemAuthenticator.withSystem(() -> {
            Article article = dataManager.load(Article.class)
                    .id(articleId)
                    .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                            .add("digestItem", FetchPlan.BASE)
                            .add("currentVersion", FetchPlan.BASE))
                    .optional()
                    .orElseThrow(() -> new IllegalStateException("Article not found: " + articleId));

            TextVersion current = article.getCurrentVersion();
            if (current == null) {
                throw new IllegalStateException("Article has no committed version: " + articleId);
            }

            String referenceText = nullToEmpty(original.title()) + "\n" + nullToEmpty(original.text());
            String glossaryJson = glossaryLoader.glossaryJson(officeId, referenceText);
            String styleJson = styleVar(officeId);
            LOG.info(
                    "Translation prompt sizes articleId={} originalChars={} glossaryChars={} styleChars={}",
                    articleId,
                    originalJson(original).length(),
                    glossaryJson.length(),
                    styleJson.length());
            Map<String, Object> vars = new HashMap<>();
            vars.put("original", originalJson(original));
            vars.put("translation", translationJson(current));
            vars.put("glossary", glossaryJson);
            vars.put("style", styleJson);
            vars.put("mode", TranslationDraftContextBuilder.modeVarStatic(article.getTranslationMode()));
            vars.put("assistantNote", TranslationDraftContextBuilder.assistantNoteStatic(article.getDigestItem()));
            vars.put(
                    "sourceLanguage",
                    article.getSourceLanguage() == null ? "" : article.getSourceLanguage());
            vars.put("findings", findingsJson(article, current));
            vars.put("discussions", discussionsJson(article));
            vars.put("editorNote", editorReturnNote(articleId));

            JsonSchema schema = schemaLoader.load("translation-draft");
            return new LlmRequest<>("translation.revise", vars, List.of(), JsonNode.class, schema, null, null);
        });
    }

    private String originalJson(TranslationOriginalTextService.ResolvedOriginal original) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("url", original.url());
            node.put("title", original.title());
            node.put("text", original.text());
            return objectMapper.writeValueAsString(node);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize original", e);
        }
    }

    private String translationJson(TextVersion current) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.set("document", objectMapper.readTree(current.getDocument()));
            if (current.getPlainText() != null) {
                node.put("plainText", current.getPlainText());
            }
            return objectMapper.writeValueAsString(node);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize translation", e);
        }
    }

    private String findingsJson(Article article, TextVersion currentVersion) {
        List<Finding> findings = dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.article.id = :articleId")
                .parameter("articleId", article.getId())
                .list();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Finding finding : findings) {
            if (finding.getStatus() == null || !finding.getStatus().isOpen()) {
                continue;
            }
            List<Map<String, String>> anchors = loadAnchors(finding.getId(), currentVersion.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", finding.getId().toString());
            row.put("type", finding.getType().getId());
            row.put("severity", ApiMapperSupport.severityToApi(finding.getSeverity()));
            row.put("title", finding.getTitle() == null ? "" : finding.getTitle());
            row.put("explanation", finding.getExplanation() == null ? "" : finding.getExplanation());
            row.put("suggestion", suggestionForPrompt(finding.getSuggestion()));
            row.put("anchors", anchors);
            rows.add(row);
        }
        return writeJson(rows);
    }

    private List<Map<String, String>> loadAnchors(UUID findingId, UUID textVersionId) {
        var anchors = dataManager.load(com.digitilius.editoriallab.entity.Anchor.class)
                .query("select a from editlab_Anchor a where a.finding.id = :findingId and a.textVersion.id = :versionId")
                .parameter("findingId", findingId)
                .parameter("versionId", textVersionId)
                .fetchPlan(anchorFetchPlan)
                .list();
        List<Map<String, String>> result = new ArrayList<>();
        for (var anchor : anchors) {
            Map<String, String> entry = new LinkedHashMap<>();
            entry.put("blockId", anchor.getBlockId());
            entry.put("quote", anchor.getQuote() == null ? "" : anchor.getQuote());
            result.add(entry);
        }
        return result;
    }

    private String discussionsJson(Article article) {
        List<Discussion> discussions = dataManager.load(Discussion.class)
                .query("select d from editlab_Discussion d where d.article.id = :articleId "
                        + "and (d.resolved is null or d.resolved = false) order by d.createdDate")
                .parameter("articleId", article.getId())
                .list();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Discussion discussion : discussions) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put(
                    "findingId",
                    discussion.getFinding() == null ? null : discussion.getFinding().getId().toString());
            row.put("text", discussion.getText());
            row.put("resolved", discussion.getResolved());
            rows.add(row);
        }
        return writeJson(rows);
    }

    private String editorReturnNote(UUID articleId) {
        List<TextVersion> versions = dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :articleId")
                .parameter("articleId", articleId)
                .sort(Sort.by(Sort.Direction.DESC, "number"))
                .list();

        for (TextVersion version : versions) {
            if (!hasHumanComment(version)) {
                continue;
            }
            if (version.getReason() == VersionReason.HANDOVER) {
                return version.getComment().strip();
            }
        }
        for (TextVersion version : versions) {
            if (hasHumanComment(version)) {
                return version.getComment().strip();
            }
        }
        return "";
    }

    private static boolean hasHumanComment(TextVersion version) {
        return version.getAuthorKind() == AuthorKind.HUMAN
                && version.getComment() != null
                && !version.getComment().isBlank();
    }

    private String suggestionForPrompt(String suggestionJson) {
        if (suggestionJson == null || suggestionJson.isBlank()) {
            return "";
        }
        try {
            Suggestion parsed = objectMapper.readValue(suggestionJson, Suggestion.class);
            return parsed.replace() == null ? "" : parsed.replace();
        } catch (JacksonException e) {
            return suggestionJson;
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize JSON", e);
        }
    }

    private String styleVar(UUID officeId) {
        if (officeId == null) {
            return "";
        }
        return officeStyleguideService.renderPromptBlock(officeId);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}