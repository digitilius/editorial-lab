// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.api.ChatApiFakes;
import com.digitilius.editoriallab.checks.llm.FactsInventoryClaim;
import com.digitilius.editoriallab.checks.llm.FactsInventoryLlmOutput;
import com.digitilius.editoriallab.checks.llm.FactsVerificationClaim;
import com.digitilius.editoriallab.checks.llm.FactsVerificationLlmOutput;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobHandler;
import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.FakeLlmStream;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceKind;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.llm.PromptRegistry;
import com.digitilius.editoriallab.process.worker.EngineExternalJobTestDriver;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.service.writer.WriterDraftRegistry;
import com.digitilius.editoriallab.test_support.Await;
import com.digitilius.editoriallab.test_support.CheckRunsTestSupport;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.SseTestClient;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Track 6 writer acceptance: writer article via API, chat, outline, agent draft, submit, and wave-1 facts.sources
 * with real source-document text in the LLM request (CI with Docker only).
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(
        properties = {
            "editorial.engine.worker.enabled=true",
            "editorial.engine.worker.poll-interval=PT1H",
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1",
            "editorial.checks.waves.1=typography,glossary,facts",
            "editorial.checks.waves.2=typography",
            "editorial-lab.checks.facts.sources.enabled=true"
        })
@Import(ChatApiFakes.class)
class Step6AcceptanceIntegrationTest extends AbstractEngineIntegrationTest {

    private static final Duration WAVE_WAIT = Duration.ofSeconds(60);
    private static final Duration WAVE_POLL = Duration.ofMillis(500);

    private static final String SOURCE_MARKER = "e2e-332-source-marker";
    private static final String SOURCE_TITLE = "Step6 acceptance note";
    private static final String SOURCE_TEXT = "Синтетический источник: бюджет 100 млн. " + SOURCE_MARKER;
    private static final String BLOCK_ID = "b_6e21000001";
    private static final String CHAT_HUMAN = "Короткий запрос агенту";
    private static final String OUTLINE_THESIS_AUTO = "Auto";
    private static final String WRITER_MODEL = "writer-model-e2e";
    private static final String AGENT_CHAT_TEXT = "Ответ агента";
    private static final String P_FACTS_INV = "check.facts_inventory";
    private static final String P_FACTS_VERIFY = "check.facts_sources";
    private static final String TITLE_LIKELY_FALSE = "Утверждение, скорее всего, неверно";
    private static final String TITLE_UNVERIFIED = "Не удалось подтвердить утверждение";

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    ApplicationContext applicationContext;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    CheckBlockJobHandler checkBlockJobHandler;

    @Autowired
    FakeLlmGateway fakeLlmGateway;

    @Autowired
    WriterDraftRegistry writerDraftRegistry;

    @Autowired
    PromptRegistry promptRegistry;

    @Autowired
    AgentIdentityService agentIdentityService;

    PkceTestClient client;
    UUID writerDraftPromptVersionId;

    @BeforeEach
    void setUpStep6() throws Exception {
        client = new PkceTestClient(port, objectMapper);
        fakeLlmGateway.reset();
        writerDraftPromptVersionId = promptRegistry.approved("writer.draft", office.getId()).getId();
    }

    @AfterEach
    @Order(1)
    void tearDownStep6Artifacts() {
        UUID officeId = office.getId();
        removeAll(Source.class, "editlab_Source", officeId);
        removeAll(Anchor.class, "editlab_Anchor", officeId);
        removeAll(Finding.class, "editlab_Finding", officeId);
        removeAll(CheckRun.class, "editlab_CheckRun", officeId);
        CheckRunsTestSupport.deleteAllCheckBlockScheduledTasks(jdbcTemplate);
        for (Object entity : toRemove) {
            if (entity instanceof Article article) {
                removeChatMessages(article.getId());
                removeSourceDocuments(article.getId());
            }
        }
        fakeLlmGateway.reset();
    }

    @Test
    void writerTrackAcceptance_apiChatDraftSubmitFactsWave1() throws Exception {
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editor.getUsername(), PASSWORD);

        enqueueWriterTrackLlmFakesBeforeSource();

        Article article = createWriterArticleViaApi(authorToken, "Step6 writer acceptance");
        UUID articleId = article.getId();

        assertThat(reload(article).getState()).isEqualTo(ArticleState.ASSIGNMENT);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_WRITER).taskDefinitionKey())
                .isEqualTo(ArticleCycleProcess.TASK_WRITER);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_WRITER).assignee())
                .isEqualTo(agentIdentityService.ensureAgent(office.getId()).getId().toString());

        HttpResponse<String> noteResponse = postNoteSource(authorToken, articleId, SOURCE_TITLE, SOURCE_TEXT);
        assertThat(noteResponse.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(sourcesPath(articleId), noteResponse);
        UUID sourceDocumentId =
                UUID.fromString(objectMapper.readTree(noteResponse.body()).path("id").asString());
        enqueueFactsSourcesFake(sourceDocumentId);

        String chatPath = "/articles/" + articleId + "/chat";
        try (SseTestClient sse = SseTestClient.connect(port, "/api/v1/events", authorToken)) {
            HttpResponse<String> chatPost =
                    client.postJson("/api/v1" + chatPath, authorToken, "{\"text\":\"" + CHAT_HUMAN + "\"}");
            assertThat(chatPost.statusCode()).isEqualTo(202);
            OpenApiResponseValidator.assertValidPost(chatPath, chatPost);

            awaitChatEvent(sse, "chat.delta");
            SseTestClient.Frame message = awaitChatEvent(sse, "chat.message");
            assertThat(objectMapper.readTree(message.data()).path("message").path("text").asString())
                    .isEqualTo(AGENT_CHAT_TEXT);
        }

        HttpResponse<String> chatList = client.get("/api/v1" + chatPath, authorToken);
        assertThat(chatList.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(chatPath, chatList);
        assertThat(objectMapper.readTree(chatList.body())).hasSize(2);

        Await.until(
                () -> {
                    HttpResponse<String> outline =
                            client.get("/api/v1/articles/" + articleId + "/outline", authorToken);
                    assertThat(outline.statusCode()).isEqualTo(200);
                    assertThat(objectMapper.readTree(outline.body()).path("thesis").asString())
                            .isEqualTo(OUTLINE_THESIS_AUTO);
                    return true;
                },
                Duration.ofSeconds(15),
                Duration.ofMillis(200),
                "outline created by chat post-step");

        String outlineGetPath = "/articles/" + articleId + "/outline";
        HttpResponse<String> outlineGet = client.get("/api/v1" + outlineGetPath, authorToken);
        assertThat(outlineGet.statusCode()).isEqualTo(200);
        JsonNode outlineBefore = objectMapper.readTree(outlineGet.body());
        int revisionBefore = outlineBefore.path("revision").asInt();

        String outlinePutBody =
                """
                {"revision":%d,"thesis":"%s","items":[{"text":"Раздел E2E","children":[]}]}
                """
                        .formatted(revisionBefore, OUTLINE_THESIS_AUTO);
        HttpResponse<String> outlinePut =
                client.putJson("/api/v1" + outlineGetPath, authorToken, outlinePutBody);
        assertThat(outlinePut.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPut(outlineGetPath, outlinePut);
        assertThat(objectMapper.readTree(outlinePut.body()).path("revision").asInt())
                .isGreaterThan(revisionBefore);

        String draftPostPath = "/articles/" + articleId + "/writer/draft";
        HttpResponse<String> draftPost = client.postJson("/api/v1" + draftPostPath, authorToken, "{}");
        assertThat(draftPost.statusCode()).isEqualTo(202);
        OpenApiResponseValidator.assertValidPost(draftPostPath, draftPost);

        awaitWriterDraftJob(articleId);
        taskProjection.reconcileArticle(articleId);

        HttpResponse<String> versions =
                client.get("/api/v1/articles/" + articleId + "/versions", authorToken);
        assertThat(versions.statusCode()).isEqualTo(200);
        JsonNode versionList = objectMapper.readTree(versions.body());
        assertThat(versionList).hasSize(1);
        assertThat(versionList.get(0).path("authorKind").asString()).isEqualTo("agent");
        assertThat(versionList.get(0).path("model").asString()).isEqualTo(WRITER_MODEL);

        TextVersion stored = systemAuthenticator.withSystem(() -> dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :id")
                .parameter("id", articleId)
                .one());
        assertThat(stored.getPromptVersion()).isNotNull();
        assertThat(stored.getPromptVersion().getId()).isEqualTo(writerDraftPromptVersionId);
        assertThat(stored.getNumber()).isEqualTo(1);

        assertThat(reload(article).getState()).isEqualTo(ArticleState.DRAFT);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_DRAFT).taskDefinitionKey())
                .isEqualTo(ArticleCycleProcess.TASK_DRAFT);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_DRAFT).assignee())
                .isEqualTo(authorMembership.getId().toString());

        String processInstanceId = reload(article).getProcessInstanceId();
        assertThat(engineClient.finishedActivities(processInstanceId).stream()
                        .map(EngineHistoricActivity::activityId)
                        .anyMatch(ArticleCycleProcess.TASK_WRITER::equals))
                .isTrue();

        HttpResponse<String> draft = client.get("/api/v1/articles/" + articleId + "/draft", authorToken);
        assertThat(draft.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(draft.body()).path("dirty").asBoolean()).isFalse();

        configureOfficeFactsChecks(editorToken);

        HttpResponse<String> versionsBeforeSubmit =
                client.get("/api/v1/articles/" + articleId + "/versions", authorToken);
        assertThat(versionsBeforeSubmit.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(versionsBeforeSubmit.body())).hasSize(1);

        HttpResponse<String> submitted = client.postJson(
                actionPath(article, "submit"), authorToken, "{\"comment\":\"ready for review\"}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "submit")), submitted);
        assertThat(submitted.statusCode()).isEqualTo(200);

        runWave(article, 1);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.REVIEW);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_REVIEW).taskDefinitionKey())
                .isEqualTo(ArticleCycleProcess.TASK_REVIEW);
        assertWaveRunsDone(article, 1);

        assertFactsSourcesRequest(sourceDocumentId, SOURCE_MARKER);
        assertThat(fakeLlmGateway.recordedCalls().stream()
                        .anyMatch(c -> P_FACTS_INV.equals(c.request().promptCode())))
                .isTrue();

        CheckRun factsRun = runsOfWave(article, 1).stream()
                .filter(r -> r.getCheckType() == CheckType.FACTS)
                .findFirst()
                .orElseThrow();
        JsonNode factsData = factsRunReportData(authorToken, factsRun.getId());
        assertThat(factsData.path("inventoryOnly").asBoolean()).isFalse();

        JsonNode findings = getFindingsJson(authorToken, articleId);
        List<JsonNode> factFindings = StreamSupport.stream(findings.spliterator(), false)
                .filter(f -> "fact".equals(f.path("type").asString()))
                .toList();
        assertThat(factFindings).hasSize(2);

        Finding likelyFalse = loadFinding(findingByTitle(factFindings, TITLE_LIKELY_FALSE));
        Finding unverified = loadFinding(findingByTitle(factFindings, TITLE_UNVERIFIED));
        assertThat(likelyFalse.getType()).isEqualTo(FindingType.FACT);
        assertThat(likelyFalse.getSeverity()).isEqualTo(FindingSeverity.MANDATORY);
        assertThat(likelyFalse.getClaimStatus()).isEqualTo(ClaimStatus.LIKELY_FALSE);
        assertThat(unverified.getClaimStatus()).isEqualTo(ClaimStatus.UNVERIFIED);

        List<Source> sources = dataManager.load(Source.class)
                .query("select s from editlab_Source s where s.finding.id = :findingId")
                .parameter("findingId", likelyFalse.getId())
                .list();
        assertThat(sources).hasSize(1);
        assertThat(sources.getFirst().getKind()).isEqualTo(SourceKind.ARTICLE);
        assertThat(sources.getFirst().getSourceDocumentId()).isEqualTo(sourceDocumentId);
    }

    private void enqueueWriterTrackLlmFakesBeforeSource() throws Exception {
        fakeLlmGateway.enqueueStream(
                "chat",
                List.of("Ответ ", "агента"),
                FakeLlmStream.defaultCompletion(AGENT_CHAT_TEXT));
        String outlineJson =
                "{\"thesis\":\"" + OUTLINE_THESIS_AUTO + "\",\"items\":[{\"text\":\"Point\",\"children\":[]}]}";
        fakeLlmGateway.enqueueSuccess("writer.outline", objectMapper.readTree(outlineJson));

        LlmResult<JsonNode> draftTemplate = llmTemplate(writerDraftPromptVersionId, WRITER_MODEL);
        String draftText = "Бюджет 100 млн. Событие в 2020. Срок пять лет.";
        fakeLlmGateway.enqueueSuccess("writer.draft", draftDocumentWithBlock(BLOCK_ID, draftText), draftTemplate);
        fakeLlmGateway.enqueueSuccess(
                "writer.destamp", objectMapper.readTree("{\"changes\":[]}"), draftTemplate);

        fakeLlmGateway.enqueueSuccess(
                P_FACTS_INV,
                new FactsInventoryLlmOutput(List.of(
                        new FactsInventoryClaim(BLOCK_ID, "100 млн", "Бюджет 100 млн"),
                        new FactsInventoryClaim(BLOCK_ID, "в 2020", "Событие в 2020"),
                        new FactsInventoryClaim(BLOCK_ID, "пять лет", "Срок пять лет"))));
    }

    private void enqueueFactsSourcesFake(UUID sourceDocumentId) {
        fakeLlmGateway.enqueueSuccess(
                P_FACTS_VERIFY,
                new FactsVerificationLlmOutput(List.of(
                        new FactsVerificationClaim(
                                "c1",
                                "likely_false",
                                sourceDocumentId.toString(),
                                "другая цифра",
                                "противоречие"),
                        new FactsVerificationClaim("c2", "unverified", null, null, "нет данных"),
                        new FactsVerificationClaim(
                                "c3",
                                "confirmed_source",
                                sourceDocumentId.toString(),
                                "пять лет",
                                "ок"))));
    }

    private Article createWriterArticleViaApi(String token, String title) throws Exception {
        String body = """
                {"office":"%s","title":%s,"source":"writer"}
                """
                .formatted(office.getId(), objectMapper.writeValueAsString(title));
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost("/articles", response);
        UUID id = UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
        Article article = dataManager.load(Article.class).id(id).one();
        toRemove.add(article);
        taskProjection.reconcileArticle(id);
        return article;
    }

    private HttpResponse<String> postNoteSource(String token, UUID articleId, String title, String text)
            throws Exception {
        return client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"note\",\"title\":"
                        + objectMapper.writeValueAsString(title)
                        + ",\"text\":"
                        + objectMapper.writeValueAsString(text)
                        + "}");
    }

    private void configureOfficeFactsChecks(String editorToken) throws Exception {
        String settingsPath = "/offices/" + office.getId() + "/settings";
        String settingsBody =
                "{\"enabledChecks\":[\"typography\",\"glossary\",\"facts\"],\"typographyRules\":{},\"glossary\":null}";
        HttpResponse<String> settingsPut = client.putJson("/api/v1" + settingsPath, editorToken, settingsBody);
        assertThat(settingsPut.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPut(settingsPath, settingsPut);
    }

    private void runWave(Article article, int wave) {
        String msg = "CheckRuns for wave " + wave + " on article " + article.getId();
        Await.until(
                () -> {
                    EngineExternalJobTestDriver.pollOnce(applicationContext);
                    return !runsOfWave(article, wave).isEmpty();
                },
                WAVE_WAIT,
                WAVE_POLL,
                msg);
        List<CheckRun> runs = runsOfWave(article, wave);
        assertThat(runs).isNotEmpty();
        for (CheckRun run : runs) {
            CheckRunsTestSupport.drainAndAssertRunDone(
                    jdbcTemplate, checkBlockJobHandler, dataManager, run.getId());
        }
        Await.until(
                () -> findActiveUserTask(article, ArticleCycleProcess.TASK_REVIEW).isPresent(),
                WAVE_WAIT,
                WAVE_POLL,
                "tReview after wave 1");
        taskProjection.reconcileArticle(article.getId());
    }

    private List<CheckRun> runsOfWave(Article article, int wave) {
        return systemAuthenticator.withSystem(() -> dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :id and r.wave = :wave")
                .parameter("id", article.getId())
                .parameter("wave", wave)
                .list());
    }

    private void assertWaveRunsDone(Article article, int wave) {
        List<CheckRun> runs = runsOfWave(article, wave);
        assertThat(runs).isNotEmpty();
        assertThat(runs).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(CheckRunStatus.DONE));
        assertThat(runs.stream().map(CheckRun::getCheckType)).contains(CheckType.FACTS);
    }

    private void assertFactsSourcesRequest(UUID sourceDocumentId, String expectedTextSubstring) throws Exception {
        FakeLlmGateway.RecordedCall factsSources = fakeLlmGateway.recordedCalls().stream()
                .filter(c -> P_FACTS_VERIFY.equals(c.request().promptCode()))
                .findFirst()
                .orElseThrow();
        String sourcesJson = String.valueOf(factsSources.request().vars().get("sources"));
        assertThat(sourcesJson).isNotBlank();
        JsonNode sources = objectMapper.readTree(sourcesJson);
        assertThat(sources.isArray()).isTrue();
        boolean match = StreamSupport.stream(sources.spliterator(), false)
                .anyMatch(
                        node -> sourceDocumentId.toString().equals(node.path("id").asString())
                                && node.path("text").asString().contains(expectedTextSubstring));
        assertThat(match).isTrue();
    }

    private void awaitWriterDraftJob(UUID articleId) {
        Await.until(
                () -> {
                    assertThat(writerDraftRegistry.get(articleId)).isEmpty();
                    return true;
                },
                Duration.ofSeconds(15),
                Duration.ofMillis(50),
                "writer draft job finished");
    }

    private SseTestClient.Frame awaitChatEvent(SseTestClient sse, String type) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            SseTestClient.Frame frame = sse.nextEvent(2_000);
            if (frame != null && type.equals(frame.event())) {
                return frame;
            }
        }
        throw new AssertionError("Timed out waiting for SSE event " + type);
    }

    private JsonNode factsRunReportData(String token, UUID runId) throws Exception {
        return getRunJson(token, runId).path("report").path("blocks").path("facts.sources").path("data");
    }

    private JsonNode getRunJson(String token, UUID runId) throws Exception {
        String path = "/runs/" + runId;
        HttpResponse<String> response = client.get("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        return objectMapper.readTree(response.body());
    }

    private JsonNode getFindingsJson(String token, UUID articleId) throws Exception {
        String path = findingsPath(articleId);
        HttpResponse<String> response = client.get("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        return objectMapper.readTree(response.body());
    }

    private Finding loadFinding(JsonNode findingNode) {
        return dataManager
                .load(Finding.class)
                .id(UUID.fromString(findingNode.path("id").asString()))
                .one();
    }

    private static JsonNode findingByTitle(List<JsonNode> findings, String title) {
        return findings.stream()
                .filter(f -> title.equals(f.path("title").asString()))
                .findFirst()
                .orElseThrow();
    }

    private JsonNode draftDocumentWithBlock(String blockId, String text) throws Exception {
        String json = """
                {"document":{"type":"doc","attrs":{"schemaVersion":1},"content":[{
                  "type":"paragraph","attrs":{"blockId":"%s"},
                  "content":[{"type":"text","text":"%s"}]
                }]}}
                """
                .formatted(blockId, text);
        return objectMapper.readTree(json);
    }

    private static <T> LlmResult<T> llmTemplate(UUID promptVersionId, String model) {
        return new LlmResult<>(null, promptVersionId, UUID.randomUUID(), model, 1, 1, false, Duration.ZERO);
    }

    private void removeChatMessages(UUID articleId) {
        systemAuthenticator.runWithSystem(() -> dataManager
                .load(ChatMessage.class)
                .query("select m from editlab_ChatMessage m where m.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(m -> dataManager.save(new SaveContext()
                        .removing(m)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
    }

    private void removeSourceDocuments(UUID articleId) {
        systemAuthenticator.runWithSystem(() -> dataManager
                .load(SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(sd -> dataManager.save(new SaveContext()
                        .removing(sd)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
    }

    private <T> void removeAll(Class<T> type, String entityName, UUID officeId) {
        dataManager.load(type)
                .query("select e from " + entityName + " e where e.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(entity -> dataManager.save(new SaveContext()
                        .removing(entity)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    private static String contract(String path) {
        return path.substring("/api/v1".length());
    }

    private static String actionPath(Article article, String action) {
        return "/api/v1/articles/" + article.getId() + "/actions/" + action;
    }

    private static String sourcesPath(UUID articleId) {
        return "/articles/" + articleId + "/sources";
    }

    private static String findingsPath(UUID articleId) {
        return "/articles/" + articleId + "/findings";
    }
}