// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.TranslationMode;
import com.digitilius.editoriallab.llm.JsonSchema;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.service.OfficeStyleguideService;
import com.digitilius.editoriallab.translation.llm.PlatformTranslationSchemaLoader;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import java.util.HashMap;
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

@Component("editlab_TranslationDraftContextBuilder")
public class TranslationDraftContextBuilder {

    private static final Logger LOG = LoggerFactory.getLogger(TranslationDraftContextBuilder.class);

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final ObjectMapper objectMapper;
    private final TranslationGlossaryLoader glossaryLoader;
    private final OfficeStyleguideService officeStyleguideService;
    private final PlatformTranslationSchemaLoader schemaLoader;

    public TranslationDraftContextBuilder(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            ObjectMapper objectMapper,
            TranslationGlossaryLoader glossaryLoader,
            OfficeStyleguideService officeStyleguideService,
            PlatformTranslationSchemaLoader schemaLoader) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.objectMapper = objectMapper;
        this.glossaryLoader = glossaryLoader;
        this.officeStyleguideService = officeStyleguideService;
        this.schemaLoader = schemaLoader;
    }

    public LlmRequest<JsonNode> buildDraftRequest(
            UUID articleId, UUID officeId, TranslationOriginalTextService.ResolvedOriginal original) {
        Article article = systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("digestItem", FetchPlan.BASE))
                .optional()
                .orElseThrow(() -> new IllegalStateException("Article not found: " + articleId)));

        String promptCode = promptCodeForMode(article.getTranslationMode());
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
        vars.put("glossary", glossaryJson);
        vars.put("style", styleJson);
        vars.put("mode", modeVar(article.getTranslationMode()));
        vars.put("assistantNote", assistantNote(article.getDigestItem()));
        vars.put("sourceLanguage", sourceLanguage(article.getSourceLanguage()));

        JsonSchema schema = schemaLoader.load("translation-draft");
        return new LlmRequest<>(promptCode, vars, List.of(), JsonNode.class, schema, null, null);
    }

    static String promptCodeForMode(TranslationMode mode) {
        if (mode == TranslationMode.SUMMARY) {
            return "translation.draft.summary";
        }
        return "translation.draft.full";
    }

    static String modeVarStatic(TranslationMode mode) {
        return modeVar(mode);
    }

    static String assistantNoteStatic(DigestItem digestItem) {
        return assistantNote(digestItem);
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

    private static String modeVar(TranslationMode mode) {
        if (mode == TranslationMode.SUMMARY) {
            return "summary";
        }
        return "full";
    }

    private static String assistantNote(DigestItem digestItem) {
        if (digestItem == null || digestItem.getAssistantNote() == null) {
            return "";
        }
        return digestItem.getAssistantNote();
    }

    private static String sourceLanguage(String language) {
        return language == null ? "" : language;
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