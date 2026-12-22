// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.api.generated.model.Outline;
import com.digitilius.editoriallab.checks.llm.PlatformWriterSchemaLoader;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.llm.JsonSchema;
import com.digitilius.editoriallab.outline.OutlineCodec;
import com.digitilius.editoriallab.service.OutlineState.StoredOutlineItem;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import io.jmix.core.DataManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service("editlab_OutlineService")
public class OutlineService {

    private static final SchemaRegistry SCHEMA_REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    private final DataManager dataManager;
    private final OutlineCodec codec;
    private final EventLog eventLog;
    private final PlatformWriterSchemaLoader writerSchemaLoader;

    public OutlineService(
            DataManager dataManager,
            OutlineCodec codec,
            EventLog eventLog,
            PlatformWriterSchemaLoader writerSchemaLoader) {
        this.dataManager = dataManager;
        this.codec = codec;
        this.eventLog = eventLog;
        this.writerSchemaLoader = writerSchemaLoader;
    }

    @Transactional(readOnly = true)
    public Optional<OutlineState> get(UUID articleId) {
        return loadParsed(articleId);
    }

    @Transactional(readOnly = true)
    public Optional<OutlineState> getForArticle(UUID articleId) {
        return loadParsed(articleId);
    }

    @Transactional
    public OutlineState saveFromApi(UUID articleId, int expectedRevision, Outline apiBody) {
        Article article = lockArticle(articleId);
        OutlineState previous = codec.parse(article.getOutline());
        assertRevision(previous.revision(), expectedRevision);

        List<StoredOutlineItem> items = new ArrayList<>(codec.fromApi(apiBody));
        Map<String, List<String>> refsById = codec.collectSourceRefsById(previous.items());
        codec.assignIds(items);
        codec.ensureUniqueIds(items);
        codec.mergeSourceRefs(items, refsById);

        OutlineState next = new OutlineState(
                previous.revision() + 1,
                apiBody.getThesis(),
                apiBody.getAngle(),
                items);
        codec.ensureSerializedSize(next);
        persist(article, next);
        return next;
    }

    @Transactional
    public OutlineState saveFromAgent(UUID articleId, int expectedRevision, JsonNode agentOutline) {
        validateAgentSchema(agentOutline);
        Article article = lockArticle(articleId);
        OutlineState previous = codec.parse(article.getOutline());
        assertRevision(previous.revision(), expectedRevision);

        List<StoredOutlineItem> items = new ArrayList<>(codec.fromAgentJson(agentOutline));
        codec.assignIds(items);
        codec.ensureUniqueIds(items);

        OutlineState next = new OutlineState(
                previous.revision() + 1,
                codec.thesisFromAgent(agentOutline),
                codec.angleFromAgent(agentOutline),
                items);
        codec.ensureSerializedSize(next);
        persist(article, next);
        return next;
    }

    private Optional<OutlineState> loadParsed(UUID articleId) {
        return dataManager.load(Article.class)
                .id(articleId)
                .optional()
                .map(article -> codec.parse(article.getOutline()));
    }

    private Article lockArticle(UUID articleId) {
        return dataManager.load(Article.class)
                .id(articleId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .optional()
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
    }

    private static void assertRevision(int storedRevision, int expectedRevision) {
        if (storedRevision != expectedRevision) {
            throw new OutlineConflictException(OutlineConflictException.Reason.STALE_REVISION);
        }
    }

    private void persist(Article article, OutlineState state) {
        article.setOutline(codec.serialize(state));
        dataManager.save(article);
        EditorialOffice office = article.getOffice();
        eventLog.append(
                EventType.ARTICLE_CHANGED,
                office,
                article,
                eventLog.resolveActor(office.getId()),
                null,
                null,
                Map.of("fields", List.of("outline")));
    }

    private void validateAgentSchema(JsonNode agentOutline) {
        JsonSchema schema = writerSchemaLoader.load("writer-outline");
        Schema validator = SCHEMA_REGISTRY.getSchema(schema.canonicalJson(), InputFormat.JSON);
        List<Error> errors = validator.validate(agentOutline);
        if (!errors.isEmpty()) {
            String message = errors.isEmpty() ? "invalid outline" : errors.get(0).getMessage();
            throw new IllegalArgumentException("outline validation failed: " + message);
        }
    }
}