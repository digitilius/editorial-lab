// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.checks.llm.FactsInventoryClaim;
import com.digitilius.editoriallab.checks.llm.FactsInventoryLlmOutput;
import com.digitilius.editoriallab.checks.llm.FactsVerificationClaim;
import com.digitilius.editoriallab.checks.llm.FactsVerificationLlmOutput;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobHandler;
import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.Step66FactsSourcesTestFakes;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceKind;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.test_support.CheckRunsTestSupport;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(
        properties = {
            "main.datasource.url=jdbc:hsqldb:mem:step66_facts_sources;DB_CLOSE_DELAY=-1;shutdown=true",
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1",
            "editorial-lab.checks.facts.sources.enabled=true"
        })
@Import(Step66FactsSourcesTestFakes.class)
class Step66FactsSourcesSourceDocumentIntegrationTest extends FindingsApiIntegrationTest {

    static final String P_FACTS_INV = "check.facts_inventory";
    static final String P_FACTS_VERIFY = "check.facts_sources";
    static final String B_FACT = "b_415p000004";
    static final String TITLE_LIKELY_FALSE = "Утверждение, скорее всего, неверно";
    static final String TITLE_UNVERIFIED = "Не удалось подтвердить утверждение";

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    CheckBlockJobHandler checkBlockJobHandler;

    @Autowired
    @Qualifier("step66FakeLlmGateway")
    FakeLlmGateway fakeLlm;

    @AfterEach
    @Override
    protected void tearDown() {
        CheckRunsTestSupport.deleteAllCheckBlockScheduledTasks(jdbcTemplate);
        fakeLlm.reset();
        articleIds.forEach(this::removeSourceDocuments);
        super.tearDown();
    }

    @Test
    void noteSourceThroughProviderProducesFindingsLinkedToSourceDocument() throws Exception {
        enqueueFactsInventory(new FactsInventoryLlmOutput(List.of(
                new FactsInventoryClaim(B_FACT, "100 млн", "Бюджет 100 млн"),
                new FactsInventoryClaim(B_FACT, "в 2020", "Событие в 2020"),
                new FactsInventoryClaim(B_FACT, "пять лет", "Срок пять лет"))));

        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleViaApi(authorToken, "Step66 facts with note");
        commitStep415Document(authorToken, articleId);

        HttpResponse<String> noteResponse = postNote(
                authorToken, articleId, "Источник", "Текст источника для проверки.");
        assertThat(noteResponse.statusCode()).isEqualTo(201);
        UUID sourceDocumentId =
                UUID.fromString(objectMapper.readTree(noteResponse.body()).path("id").asString());

        enqueueFactsVerification(new FactsVerificationLlmOutput(List.of(
                new FactsVerificationClaim(
                        "c1", "likely_false", sourceDocumentId.toString(), "другая цифра", "противоречие"),
                new FactsVerificationClaim("c2", "unverified", null, null, "нет данных"),
                new FactsVerificationClaim(
                        "c3", "confirmed_source", sourceDocumentId.toString(), "пять лет", "ок"))));

        UUID runId = startRuns(authorToken, articleId, List.of("facts")).getFirst().id();
        drainAndAssertStatus(runId, CheckRunStatus.DONE);

        JsonNode factsData = factsData(authorToken, runId);
        assertThat(factsData.path("inventoryOnly").asBoolean()).isFalse();
        assertThat(fakeLlm.recordedCalls()).hasSize(2);

        JsonNode findings = getFindingsJson(authorToken, articleId);
        assertThat(findings).hasSize(2);

        Finding likelyFalse = loadFinding(findingByTitle(findings, TITLE_LIKELY_FALSE));
        Finding unverified = loadFinding(findingByTitle(findings, TITLE_UNVERIFIED));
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

        JsonNode apiSources = findingByTitle(findings, TITLE_LIKELY_FALSE).path("sources");
        assertThat(apiSources).hasSize(1);
        assertThat(apiSources.get(0).path("sourceDocumentId").asString())
                .isEqualTo(sourceDocumentId.toString());
    }

    @Test
    void articleWithoutSourcesStaysInventoryOnly() throws Exception {
        fakeLlm.enqueueSuccess(P_FACTS_INV, oneFactClaim(B_FACT, "100 млн", "Бюджет 100 млн"));

        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleViaApi(authorToken, "Step66 facts inv only");
        commitStep415Document(authorToken, articleId);

        UUID runId = startRuns(authorToken, articleId, List.of("facts")).getFirst().id();
        drainAndAssertStatus(runId, CheckRunStatus.DONE);

        assertThat(factsData(authorToken, runId).path("inventoryOnly").asBoolean()).isTrue();
        assertThat(fakeLlm.recordedCalls()).hasSize(1);
        assertThat(fakeLlm.recordedCalls().getFirst().request().promptCode()).isEqualTo(P_FACTS_INV);
        assertThat(getFindingsJson(authorToken, articleId)).isEmpty();
    }

    private String authorTokenWithOffice() throws Exception {
        configureOfficeForFactsChecks(client.obtainAccessToken(editorUser.getUsername(), PASSWORD));
        return client.obtainAccessToken(authorA.getUsername(), PASSWORD);
    }

    private void configureOfficeForFactsChecks(String editorToken) throws Exception {
        String settingsPath = "/offices/" + memberOffice.getId() + "/settings";
        String settingsBody =
                "{\"enabledChecks\":[\"facts\"],\"typographyRules\":{},\"glossary\":null}";
        HttpResponse<String> settingsPut = client.putJson("/api/v1" + settingsPath, editorToken, settingsBody);
        assertThat(settingsPut.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPut(settingsPath, settingsPut);
    }

    private TextVersion commitStep415Document(String token, UUID articleId) throws Exception {
        String raw = loadStep415Fixture();
        String json = documentProcessor.normalize(raw).json();
        int revision = objectMapper
                .readTree(client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision")
                .asInt();
        client.putJson(
                "/api/v1/articles/" + articleId + "/draft",
                token,
                "{\"revision\":" + revision + ",\"doc\":" + json + "}");
        HttpResponse<String> commit = client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        assertThat(commit.statusCode()).isEqualTo(201);
        UUID versionId =
                UUID.fromString(objectMapper.readTree(commit.body()).path("id").asString());
        return dataManager.load(TextVersion.class).id(versionId).one();
    }

    private HttpResponse<String> postNote(String token, UUID articleId, String title, String text)
            throws Exception {
        return client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"note\",\"title\":" + objectMapper.writeValueAsString(title)
                        + ",\"text\":" + objectMapper.writeValueAsString(text) + "}");
    }

    private List<RunRef> startRuns(String token, UUID articleId, List<String> types) throws Exception {
        String typesJson = types.stream().map(t -> "\"" + t + "\"").collect(Collectors.joining(","));
        String path = runsPath(articleId);
        String body = "{\"types\":[" + typesJson + "],\"scope\":\"full\",\"selfCheck\":true}";
        HttpResponse<String> response = client.postJson("/api/v1" + path, token, body);
        assertThat(response.statusCode()).isEqualTo(202);
        OpenApiResponseValidator.assertValidPost(path, response);
        return StreamSupport.stream(objectMapper.readTree(response.body()).spliterator(), false)
                .map(node -> new RunRef(
                        UUID.fromString(node.path("id").asString()), node.path("checkType").asString()))
                .toList();
    }

    private void drainAndAssertStatus(UUID runId, CheckRunStatus expected) {
        CheckRunsTestSupport.drainQueuedJobsForRun(jdbcTemplate, checkBlockJobHandler, runId);
        CheckRun run = dataManager.load(CheckRun.class).id(runId).one();
        assertThat(run.getStatus()).isEqualTo(expected);
        assertThat(CheckRunsTestSupport.taskInstancesForRun(jdbcTemplate, runId)).isEmpty();
    }

    private JsonNode factsData(String token, UUID runId) throws Exception {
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

    private static JsonNode findingByTitle(JsonNode findings, String title) {
        return StreamSupport.stream(findings.spliterator(), false)
                .filter(f -> title.equals(f.path("title").asString()))
                .findFirst()
                .orElseThrow();
    }

    private void enqueueFactsInventory(FactsInventoryLlmOutput output) {
        fakeLlm.enqueueSuccess(P_FACTS_INV, output);
    }

    private void enqueueFactsVerification(FactsVerificationLlmOutput output) {
        fakeLlm.enqueueSuccess(P_FACTS_VERIFY, output);
    }

    private static FactsInventoryLlmOutput oneFactClaim(String blockId, String quote, String claim) {
        return new FactsInventoryLlmOutput(List.of(new FactsInventoryClaim(blockId, quote, claim)));
    }

    private String loadStep415Fixture() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/step415-llm-acceptance.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes());
        }
    }

    private void removeSourceDocuments(UUID articleId) {
        dataManager.load(SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(source -> dataManager.save(new SaveContext()
                        .removing(source)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    private static String sourcesPath(UUID articleId) {
        return "/articles/" + articleId + "/sources";
    }

    private static String runsPath(UUID articleId) {
        return "/articles/" + articleId + "/runs";
    }

    private record RunRef(UUID id, String checkType) {}
}
