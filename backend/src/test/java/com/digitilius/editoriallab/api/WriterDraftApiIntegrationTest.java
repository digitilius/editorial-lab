// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.FakeLlmStream;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineTask;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.service.writer.WriterDraftRegistry;
import com.digitilius.editoriallab.test_support.Await;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Import(ChatApiFakes.class)
class WriterDraftApiIntegrationTest extends FindingsApiIntegrationTest {

    private static final Pattern BLOCK_ID = Pattern.compile("^b_[0-9a-z]{10}$");
    private static final String PROCESS_INSTANCE_ID = "pi-writer-draft-api";
    private static final String WRITER_TASK_ID = "writer-task-draft-api";
    private static final String DRAFT_TASK_ID = "draft-task-draft-api";

    @Autowired
    FakeLlmGateway fakeLlmGateway;

    @Autowired
    DataManager dataManager;

    @Autowired
    WriterDraftRegistry writerDraftRegistry;

    @Autowired
    AgentIdentityService agentIdentityService;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @MockitoBean
    EngineClient engineClient;

    @AfterEach
    @Override
    protected void tearDown() {
        fakeLlmGateway.reset();
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        articleIds.forEach(this::removeChatMessagesForDraft);
        articleIds.forEach(this::removeSourceDocumentsForDraft);
        try {
            super.tearDown();
        } catch (RuntimeException ignoredUntilAgentCleanup) {
            // Expected while the office agent membership still exists; removed right below.
        }
        // Writer articles create the office agent membership (6.2/6.7).
        TestEventCleanup.deleteLeftoverOfficeMemberships(dataManager, offices);
        removeSeededPrompts();
        offices.forEach(office -> dataManager.load(com.digitilius.editoriallab.entity.EditorialOffice.class)
                .id(office.getId())
                .optional()
                .ifPresent(o -> dataManager.save(new io.jmix.core.SaveContext()
                        .removing(o)
                        .setHint(io.jmix.data.PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
    }

    private void removeChatMessagesForDraft(UUID articleId) {
        systemAuthenticator.runWithSystem(() -> dataManager
                .load(com.digitilius.editoriallab.entity.ChatMessage.class)
                .query("select m from editlab_ChatMessage m where m.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(m -> dataManager.save(new io.jmix.core.SaveContext()
                        .removing(m)
                        .setHint(io.jmix.data.PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
    }

    private void removeSourceDocumentsForDraft(UUID articleId) {
        systemAuthenticator.runWithSystem(() -> dataManager
                .load(com.digitilius.editoriallab.entity.SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(sd -> dataManager.save(new io.jmix.core.SaveContext()
                        .removing(sd)
                        .setHint(io.jmix.data.PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
    }

    @Test
    void happyPathCommitsAgentVersionOne() throws Exception {
        fakeLlmGateway.reset();
        UUID promptVersionId = seedPromptVersionRow();
        LlmResult<JsonNode> draftTemplate = llmTemplate(promptVersionId, "writer-model");
        JsonNode draftPayload = draftDocumentWithBlock("b_p1a0000002", "В тексте KRaft упомянут.");
        fakeLlmGateway.enqueueSuccess("writer.draft", draftPayload, draftTemplate);
        ObjectNode destamp = objectMapper.createObjectNode();
        destamp.putArray("changes")
                .addObject()
                .put("blockId", "b_p1a0000002")
                .put("quote", "KRaft")
                .put("replacement", "CRAFT");
        fakeLlmGateway.enqueueSuccess("writer.destamp", destamp, draftTemplate);

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);
        stubWriterThenDraftTasks();

        String path = "/articles/" + articleId + "/writer/draft";
        HttpResponse<String> post = client.postJson("/api/v1" + path, token, "{}");
        assertThat(post.statusCode()).isEqualTo(202);
        OpenApiResponseValidator.assertValidPost(path, post);
        assertThat(objectMapper.readTree(post.body()).path("status").asString()).isEqualTo("accepted");

        awaitJobFinished(articleId);

        HttpResponse<String> versions =
                client.get("/api/v1/articles/" + articleId + "/versions", token);
        assertThat(versions.statusCode()).isEqualTo(200);
        JsonNode versionList = objectMapper.readTree(versions.body());
        assertThat(versionList).hasSize(1);
        assertThat(versionList.get(0).path("authorKind").asString()).isEqualTo("agent");
        assertThat(versionList.get(0).path("model").asString()).isEqualTo("writer-model");

        TextVersion stored = dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :id")
                .parameter("id", articleId)
                .one();
        assertThat(stored.getPromptVersion()).isNotNull();
        assertThat(stored.getPromptVersion().getId()).isEqualTo(promptVersionId);
        assertThat(stored.getPlainText()).contains("CRAFT");

        HttpResponse<String> draft = client.get("/api/v1/articles/" + articleId + "/draft", token);
        assertThat(draft.statusCode()).isEqualTo(200);
        JsonNode draftBody = objectMapper.readTree(draft.body());
        assertThat(draftBody.path("dirty").asBoolean()).isFalse();
        assertThat(draftBody.path("revision").asInt()).isEqualTo(0);

        Article reloaded = dataManager.load(Article.class).id(articleId).one();
        assertThat(reloaded.getState()).isEqualTo(ArticleState.DRAFT);

        List<FakeLlmGateway.RecordedCall> calls = fakeLlmGateway.recordedCalls();
        assertThat(calls).hasSize(2);
        assertThat(calls.get(0).request().promptCode()).isEqualTo("writer.draft");
        assertThat(calls.get(1).request().promptCode()).isEqualTo("writer.destamp");
        assertThat(calls.get(0).callContext().purpose()).isEqualTo(Purpose.WRITING);

        verify(engineClient).complete(eq(WRITER_TASK_ID), eq(Map.of()));
    }

    @Test
    void draftAndDestampVarsIncludeAttachedMarkdownStyleguide() throws Exception {
        fakeLlmGateway.reset();
        systemAuthenticator.runWithSystem(() -> {
            Styleguide guide = dataManager.create(Styleguide.class);
            guide.setName("Api guide");
            guide.setContent("API_STYLE_MARKER_BODY");
            guide = dataManager.save(guide);

            OfficeSettings settings = dataManager.load(OfficeSettings.class)
                    .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                    .parameter("officeId", memberOffice.getId())
                    .optional()
                    .orElseGet(() -> {
                        OfficeSettings created = dataManager.create(OfficeSettings.class);
                        created.setOffice(memberOffice);
                        return created;
                    });
            settings.setStyleguides(new java.util.ArrayList<>(java.util.List.of(guide)));
            dataManager.save(settings);
        });

        UUID promptVersionId = seedPromptVersionRow();
        LlmResult<JsonNode> draftTemplate = llmTemplate(promptVersionId, "writer-model");
        fakeLlmGateway.enqueueSuccess(
                "writer.draft",
                draftDocumentWithBlock("b_p1a0000002", "Текст."),
                draftTemplate);
        fakeLlmGateway.enqueueSuccess(
                "writer.destamp",
                objectMapper.readTree("{\"changes\":[]}"),
                draftTemplate);

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);
        stubWriterThenDraftTasks();

        assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(202);
        awaitJobFinished(articleId);

        List<FakeLlmGateway.RecordedCall> calls = fakeLlmGateway.recordedCalls();
        assertThat(calls.get(0).request().vars().get("style")).asString().contains("API_STYLE_MARKER_BODY");
        assertThat(calls.get(1).request().vars().get("style")).asString().contains("API_STYLE_MARKER_BODY");
    }

    @Test
    void draftWithoutBlockIdsGetsValidBlockIds() throws Exception {
        fakeLlmGateway.reset();
        String innerDoc = """
                {"type":"doc","attrs":{"schemaVersion":1},"content":[{
                  "type":"paragraph",
                  "content":[{"type":"text","text":"Абзац без id"}]
                }]}
                """;
        ObjectNode payload = objectMapper.createObjectNode();
        payload.set("document", objectMapper.readTree(innerDoc));
        fakeLlmGateway.enqueueSuccess("writer.draft", payload, llmTemplate(UUID.randomUUID(), "m"));
        fakeLlmGateway.enqueueSuccess("writer.destamp", objectMapper.readTree("{\"changes\":[]}"), llmTemplate(UUID.randomUUID(), "m"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);
        stubWriterThenDraftTasks();

        assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(202);
        awaitJobFinished(articleId);

        TextVersion version = dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :id")
                .parameter("id", articleId)
                .one();
        JsonNode doc = objectMapper.readTree(version.getDocument());
        String blockId = doc.path("content").get(0).path("attrs").path("blockId").asString();
        assertThat(blockId).matches(BLOCK_ID);
    }

    @Test
    void destampLlmFailureStillCommits() throws Exception {
        fakeLlmGateway.reset();
        JsonNode draftPayload = draftDocumentWithBlock("b_p1a0000002", "Только черновик.");
        fakeLlmGateway.enqueueSuccess("writer.draft", draftPayload, llmTemplate(UUID.randomUUID(), "m"));
        fakeLlmGateway.enqueueFailure("writer.destamp", new LlmException("failed", "destamp down"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);
        stubWriterThenDraftTasks();

        assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(202);
        awaitJobFinished(articleId);

        TextVersion version = dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :id")
                .parameter("id", articleId)
                .one();
        assertThat(version.getPlainText()).contains("Только черновик");
    }

    @Test
    void concurrentPostReturns409() throws Exception {
        fakeLlmGateway.reset();
        CountDownLatch gate = new CountDownLatch(1);
        JsonNode draftPayload = draftDocumentWithBlock("b_p1a0000002", "Slow");
        fakeLlmGateway.enqueueGatedSuccess(
                "writer.draft", draftPayload, llmTemplate(UUID.randomUUID(), "m"), gate);
        fakeLlmGateway.enqueueSuccess("writer.destamp", objectMapper.readTree("{\"changes\":[]}"), llmTemplate(UUID.randomUUID(), "m"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);

        assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(202);
        HttpResponse<String> second = client.postJson(draftPath(articleId), token, "{}");
        assertThat(second.statusCode()).isEqualTo(409);
        gate.countDown();
        awaitJobFinished(articleId);
    }

    @Test
    void alreadyHasVersionReturns409() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);
        systemAuthenticator.runWithSystem(() -> {
            Article article = dataManager.load(Article.class).id(articleId).one();
            TextVersion version = dataManager.create(TextVersion.class);
            version.setArticle(article);
            version.setOffice(article.getOffice());
            version.setNumber(1);
            version.setDocument("{\"type\":\"doc\",\"attrs\":{\"schemaVersion\":1},\"content\":[]}");
            version.setPlainText("x");
            version.setHash("a".repeat(64));
            version.setReason(com.digitilius.editoriallab.entity.VersionReason.MANUAL);
            version.setCommittedBy(article.getAuthor());
            version.setAuthorKind(AuthorKind.AGENT);
            version = dataManager.save(version);
            article.setCurrentVersion(version);
            dataManager.save(article);
        });

        HttpResponse<String> response = client.postJson(draftPath(articleId), token, "{}");
        assertThat(response.statusCode()).isEqualTo(409);
    }

    @Test
    void wrongStateReturns409() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);
        systemAuthenticator.runWithSystem(() -> {
            Article article = dataManager.load(Article.class).id(articleId).one();
            article.setState(ArticleState.DRAFT);
            dataManager.save(article);
        });

        assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(409);
    }

    @Test
    void noOutlineItemsReturns422() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token, false, true);
        assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(422);
    }

    @Test
    void noSourcesReturns422() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token, true, false);
        assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(422);
    }

    @Test
    void invalidDraftDoesNotCreateVersion() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueSuccess("writer.draft", objectMapper.readTree("{\"text\":\"no document\"}"), llmTemplate(UUID.randomUUID(), "m"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);
        assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(202);
        awaitJobFinished(articleId);

        long count = dataManager.loadValue(
                        "select count(v) from editlab_TextVersion v where v.article.id = :id", Long.class)
                .parameter("id", articleId)
                .one();
        assertThat(count).isZero();

        assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(202);
    }

    @Test
    void crossOfficeReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        String otherToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        UUID otherArticle = createArticleInOffice(otherToken, otherOffice, "Foreign");
        seedAssignmentState(otherArticle);

        HttpResponse<String> response = client.postJson(draftPath(otherArticle), token, "{}");
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);
        HttpResponse<String> response = client.postJson(draftPath(articleId), null, "{}");
        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    void chatInProgressReturns409() throws Exception {
        fakeLlmGateway.reset();
        CountDownLatch chatGate = new CountDownLatch(1);
        fakeLlmGateway.enqueueGatedStream("chat", List.of("x"), FakeLlmStream.defaultCompletion("x"), chatGate);

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = seedWriterAssignmentArticle(token);
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, "{\"text\":\"hi\"}")
                        .statusCode())
                .isEqualTo(202);

        try {
            assertThat(client.postJson(draftPath(articleId), token, "{}").statusCode()).isEqualTo(409);
        } finally {
            chatGate.countDown();
        }
    }

    @Test
    void officeUsageStillReturns501() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        HttpResponse<String> response =
                client.get("/api/v1/offices/" + memberOffice.getId() + "/usage", token);
        assertThat(response.statusCode()).isEqualTo(501);
        assertThat(client.readProblem(response).path("detail").asString()).contains("getUsage");
    }

    private UUID seedWriterAssignmentArticle(String token) throws Exception {
        return seedWriterAssignmentArticle(token, true, true);
    }

    private UUID seedWriterAssignmentArticle(String token, boolean withOutline, boolean withSource) throws Exception {
        String body = """
                {"office":"%s","title":%s,"source":"writer"}
                """.formatted(memberOffice.getId(), objectMapper.writeValueAsString("Writer draft " + System.nanoTime()));
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        UUID articleId = UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
        articleIds.add(articleId);

        if (withOutline) {
            HttpResponse<String> outline = client.putJson(
                    "/api/v1/articles/" + articleId + "/outline",
                    token,
                    "{\"revision\":0,\"items\":[{\"text\":\"Раздел\",\"children\":[]}]}");
            assertThat(outline.statusCode()).isEqualTo(200);
        }
        if (withSource) {
            HttpResponse<String> source = client.postJson(
                    "/api/v1/articles/" + articleId + "/sources",
                    token,
                    "{\"kind\":\"note\",\"title\":\"Src\",\"text\":\"Источник с текстом\"}");
            assertThat(source.statusCode()).isEqualTo(201);
        }

        seedAssignmentState(articleId);
        return articleId;
    }

    private void seedAssignmentState(UUID articleId) {
        systemAuthenticator.runWithSystem(() -> {
            agentIdentityService.ensureAgent(memberOffice.getId());
            Article article = dataManager.load(Article.class).id(articleId).one();
            article.setState(ArticleState.ASSIGNMENT);
            article.setProcessInstanceId(PROCESS_INSTANCE_ID);
            article.setCurrentVersion(null);
            dataManager.save(article);
        });
    }

    private void stubWriterThenDraftTasks() {
        EngineTask writer = new EngineTask(
                WRITER_TASK_ID,
                null,
                ArticleCycleProcess.TASK_WRITER,
                UUID.randomUUID().toString(),
                PROCESS_INSTANCE_ID,
                null,
                memberOffice.getId().toString(),
                null);
        EngineTask draft = new EngineTask(
                DRAFT_TASK_ID,
                null,
                ArticleCycleProcess.TASK_DRAFT,
                UUID.randomUUID().toString(),
                PROCESS_INSTANCE_ID,
                null,
                memberOffice.getId().toString(),
                null);
        when(engineClient.tasksOfProcessInstance(PROCESS_INSTANCE_ID))
                .thenReturn(List.of(writer), List.of(draft), List.of(draft));
    }

    private void awaitJobFinished(UUID articleId) {
        Await.until(
                () -> {
                    assertThat(writerDraftRegistry.get(articleId)).isEmpty();
                    return true;
                },
                Duration.ofSeconds(15),
                Duration.ofMillis(50),
                "writer draft job finished");
    }

    private static String draftPath(UUID articleId) {
        return "/api/v1/articles/" + articleId + "/writer/draft";
    }

    private JsonNode draftDocumentWithBlock(String blockId, String text) throws Exception {
        String json = """
                {"document":{"type":"doc","attrs":{"schemaVersion":1},"content":[{
                  "type":"paragraph","attrs":{"blockId":"%s"},
                  "content":[{"type":"text","text":"%s"}]
                }]}}
                """.formatted(blockId, text);
        return objectMapper.readTree(json);
    }

    private static <T> LlmResult<T> llmTemplate(UUID promptVersionId, String model) {
        return new LlmResult<>(null, promptVersionId, UUID.randomUUID(), model, 1, 1, false, Duration.ZERO);
    }

    private void removeSeededPrompts() {
        systemAuthenticator.runWithSystem(() -> {
            for (var office : offices) {
                dataManager.load(PromptVersion.class)
                        .query("select v from editlab_PromptVersion v where v.prompt.office.id = :officeId")
                        .parameter("officeId", office.getId())
                        .list()
                        .forEach(v -> dataManager.save(new io.jmix.core.SaveContext()
                                .removing(v)
                                .setHint(io.jmix.data.PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
                dataManager.load(Prompt.class)
                        .query("select p from editlab_Prompt p where p.office.id = :officeId")
                        .parameter("officeId", office.getId())
                        .list()
                        .forEach(pr -> dataManager.save(new io.jmix.core.SaveContext()
                                .removing(pr)
                                .setHint(io.jmix.data.PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
            }
        });
    }

    private UUID seedPromptVersionRow() {
        return systemAuthenticator.withSystem(() -> {
            Prompt prompt = dataManager.create(Prompt.class);
            prompt.setCode("writer.draft-test-" + System.nanoTime());
            prompt.setPurpose(PromptPurpose.WRITER);
            prompt.setOffice(memberOffice);
            prompt = dataManager.save(prompt);

            PromptVersion version = dataManager.create(PromptVersion.class);
            version.setPrompt(prompt);
            version.setNumber(1);
            version.setText("approved");
            version.setStatus(PromptStatus.APPROVED);
            version.setAuthor(authorA);
            return dataManager.save(version).getId();
        });
    }
}