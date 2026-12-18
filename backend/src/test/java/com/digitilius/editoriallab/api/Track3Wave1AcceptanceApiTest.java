// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.checks.queue.CheckBlockJobHandler;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.test_support.CheckRunsTestSupport;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wave 1 acceptance over HTTP: enqueue via REST, drain jobs from {@code scheduled_tasks},
 * deterministic blocks typography / glossary / style (no LLM).
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(
        properties = {
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1"
        })
class Track3Wave1AcceptanceApiTest extends FindingsApiIntegrationTest {

    static final String FIXTURE_HEADING = "b_t3h0000001";
    static final String FIXTURE_TYPO = "b_t3p0000002";
    static final String FIXTURE_UNCHANGED = "b_t3p0000003";
    static final String FIXTURE_CHANGED = "b_t3p0000005";

    static final String WAVE1_RUN_BODY =
            "{\"types\":[\"typography\",\"glossary\",\"style\"],\"scope\":\"full\",\"selfCheck\":true}";

    static final int TYPOGRAPHY_JOBS = 1;
    static final int GLOSSARY_JOBS = 1;
    static final int STYLE_JOBS = 2;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    CheckBlockJobHandler checkBlockJobHandler;

    @AfterEach
    @Override
    protected void tearDown() {
        CheckRunsTestSupport.deleteAllCheckBlockScheduledTasks(jdbcTemplate);
        super.tearDown();
    }

    @Test
    void wave1FullRunOverHttp() throws Exception {
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        configureOfficeForWave1(editorToken);

        String authorToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorToken, "Track3 wave1 full");
        TextVersion version = commitTrack3Document(authorToken, articleId);

        List<RunRef> runs = startWave1Runs(authorToken, articleId);
        assertThat(runs).hasSize(3);
        assertThat(runs.stream().map(RunRef::checkType).collect(Collectors.toSet()))
                .containsExactlyInAnyOrder("typography", "glossary", "style");
        runs.forEach(r -> assertThat(r.initialStatus()).isEqualTo("queued"));

        assertJobCounts(runs);

        for (RunRef run : runs) {
            CheckRunsTestSupport.drainAndAssertRunDone(
                    jdbcTemplate, checkBlockJobHandler, dataManager, run.id());
        }

        String runsPath = runsPath(articleId);
        HttpResponse<String> passport = client.get("/api/v1" + runsPath, authorToken);
        assertThat(passport.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(runsPath, passport);
        JsonNode passportBody = objectMapper.readTree(passport.body());
        assertThat(passportBody.size()).isGreaterThanOrEqualTo(3);
        for (RunRef run : runs) {
            assertThat(passportBody.toString()).contains(run.id().toString());
        }

        for (RunRef run : runs) {
            String runPath = "/runs/" + run.id();
            HttpResponse<String> runGet = client.get("/api/v1" + runPath, authorToken);
            assertThat(runGet.statusCode()).isEqualTo(200);
            OpenApiResponseValidator.assertValidGet(runPath, runGet);
            JsonNode runNode = objectMapper.readTree(runGet.body());
            assertThat(runNode.path("status").asString()).isEqualTo("done");
            assertThat(runNode.path("version").path("id").asString()).isEqualTo(version.getId().toString());
            assertThat(runNode.path("initiator").path("membershipId").asString()).isNotBlank();
            JsonNode blocks = runNode.path("report").path("blocks");
            blocks.properties().forEach(entry -> assertThat(entry.getValue().path("status").asString())
                    .isEqualTo("done"));
            assertThat(runNode.path("findingCounts")).isNotEmpty();
        }

        String findingsPath = findingsPath(articleId);
        HttpResponse<String> findingsResponse = client.get("/api/v1" + findingsPath, authorToken);
        assertThat(findingsResponse.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(findingsPath, findingsResponse);
        JsonNode findings = objectMapper.readTree(findingsResponse.body());
        assertThat(findings).isNotEmpty();

        assertThat(findingsAtBlock(findings, FIXTURE_TYPO).stream()
                        .anyMatch(f -> "typography".equals(f.path("type").asString())
                                && f.path("autoFix").asBoolean()
                                && hasExactAnchorOnBlock(f, FIXTURE_TYPO)))
                .isTrue();

        assertThat(arrayStream(findings)
                        .anyMatch(f -> "glossary".equals(f.path("type").asString())
                                && anchorBlockIds(f).contains(FIXTURE_HEADING)
                                && "Apache Kafka".equals(f.path("suggestion").path("replace").asString())))
                .isTrue();

        assertThat(arrayStream(findings)
                        .anyMatch(f -> "style".equals(f.path("type").asString())
                                && "Повтор слова рядом".equals(f.path("title").asString())
                                && anchorBlockIds(f).contains("b_t3p0000004")))
                .as("style.repeats finding")
                .isTrue();

        assertThat(arrayStream(findings)
                        .anyMatch(f -> "style".equals(f.path("type").asString())
                                && "Длинные предложения подряд".equals(f.path("title").asString())
                                && anchorBlockIds(f).containsAll(
                                        List.of("b_t3p0000006", "b_t3p0000007", "b_t3p0000008"))))
                .as("style.long-sentences finding")
                .isTrue();
    }

    @Test
    void editorDecisionsMemoryAndSuppression() throws Exception {
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        configureOfficeForWave1(editorToken);
        String authorToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorToken, "Track3 memory");
        commitTrack3Document(authorToken, articleId);

        UUID typoRunId = startSingleRun(authorToken, articleId, "typography", "full");
        CheckRunsTestSupport.drainAndAssertRunDone(
                jdbcTemplate, checkBlockJobHandler, dataManager, typoRunId);

        String findingsPath = findingsPath(articleId);
        HttpResponse<String> listBefore = client.get("/api/v1" + findingsPath + "?status=open", authorToken);
        OpenApiResponseValidator.assertValidGet(findingsPath, listBefore);
        JsonNode openBefore = objectMapper.readTree(listBefore.body());
        JsonNode typoFinding = arrayStream(openBefore)
                .filter(f -> "typography".equals(f.path("type").asString())
                        && hasExactAnchorOnBlock(f, FIXTURE_TYPO))
                .findFirst()
                .orElseThrow();
        UUID typographyFindingId = UUID.fromString(typoFinding.path("id").asString());
        String typoQuote = typoFinding.path("anchors").get(0).path("quote").asString();

        Finding entity = dataManager.load(Finding.class).id(typographyFindingId).one();
        String fingerprint = entity.getFingerprint();
        assertThat(fingerprint).isNotBlank();

        long otherOpenCount = arrayStream(openBefore)
                .filter(f -> !typographyFindingId.toString().equals(f.path("id").asString()))
                .count();

        HttpResponse<String> authorRemember = client.postJson(
                "/api/v1" + decisionPath(typographyFindingId),
                authorToken,
                "{\"decision\":\"reject\",\"remember\":true}");
        assertThat(authorRemember.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(authorRemember).path("code").asString()).isEqualTo("ROLE_REQUIRED");

        String decidePath = decisionPath(typographyFindingId);
        HttpResponse<String> decide = client.postJson(
                "/api/v1" + decidePath, editorToken, "{\"decision\":\"reject\",\"remember\":true}");
        assertThat(decide.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPost(decidePath, decide);

        String memoryPath = memoryListPath(memberOffice.getId());
        HttpResponse<String> memoryList = client.get("/api/v1" + memoryPath, editorToken);
        assertThat(memoryList.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(memoryPath, memoryList);
        assertThat(objectMapper.readTree(memoryList.body()).findValues("fingerprint"))
                .anyMatch(n -> fingerprint.equals(n.asString()));

        UUID rerunId = startSingleRun(authorToken, articleId, "typography", "full");
        CheckRunsTestSupport.drainAndAssertRunDone(
                jdbcTemplate, checkBlockJobHandler, dataManager, rerunId);

        HttpResponse<String> openAfter =
                client.get("/api/v1" + findingsPath + "?status=open", authorToken);
        OpenApiResponseValidator.assertValidGet(findingsPath, openAfter);
        JsonNode openFindings = objectMapper.readTree(openAfter.body());
        assertThat(arrayStream(openFindings)
                        .noneMatch(f -> "typography".equals(f.path("type").asString())
                                && typoQuote.equals(f.path("anchors").get(0).path("quote").asString())))
                .isTrue();
        assertThat(openFindings).hasSizeGreaterThanOrEqualTo((int) otherOpenCount);

        String rerunPath = "/runs/" + rerunId;
        HttpResponse<String> rerunGet = client.get("/api/v1" + rerunPath, authorToken);
        OpenApiResponseValidator.assertValidGet(rerunPath, rerunGet);
        JsonNode typoBlock = objectMapper.readTree(rerunGet.body())
                .path("report")
                .path("blocks")
                .path("typography.rules");
        assertThat(typoBlock.path("metrics").path("suppressedFindings").asInt()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void manualFindingAndDiscussionOnCheckedArticle() throws Exception {
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        configureOfficeForWave1(editorToken);
        String authorToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorToken, "Track3 manual");
        TextVersion v1 = commitTrack3Document(authorToken, articleId);
        runAndDrainWave1(authorToken, articleId);

        int[] range = anchorRangeOnVersion(v1, FIXTURE_TYPO, "привет");
        String path = findingsPath(articleId);
        String body = """
                {"type":"comment","title":"Editor note","anchors":[{"blockId":"%s","start":%d,"end":%d}]}
                """
                .formatted(FIXTURE_TYPO, range[0], range[1]);
        HttpResponse<String> create = client.postJson("/api/v1" + path, editorToken, body);
        assertThat(create.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(path, create);
        UUID manualId =
                UUID.fromString(objectMapper.readTree(create.body()).path("id").asString());

        HttpResponse<String> listed = client.get("/api/v1" + path, editorToken);
        OpenApiResponseValidator.assertValidGet(path, listed);
        assertThat(listed.body()).contains(manualId.toString());

        Finding automated = dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.article.id = :articleId and f.type = :type"
                        + " and f.id <> :manualId")
                .parameter("articleId", articleId)
                .parameter("type", FindingType.TYPOGRAPHY.getId())
                .parameter("manualId", manualId)
                .optional()
                .orElseThrow();
        String discussionPath = discussionPath(automated.getId());

        HttpResponse<String> empty = client.get("/api/v1" + discussionPath, authorToken);
        assertThat(empty.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(discussionPath, empty);

        HttpResponse<String> post = client.postJson("/api/v1" + discussionPath, authorToken, "{\"text\":\"wave1\"}");
        assertThat(post.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(discussionPath, post);

        HttpResponse<String> thread = client.get("/api/v1" + discussionPath, authorToken);
        OpenApiResponseValidator.assertValidGet(discussionPath, thread);
        assertThat(objectMapper.readTree(thread.body())).hasSize(1);
    }

    @Test
    void reanchorAfterNewCommit() throws Exception {
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        configureOfficeForWave1(editorToken);
        String authorToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorToken, "Track3 reanchor");
        TextVersion v1 = commitTrack3Document(authorToken, articleId);
        runAndDrainWave1(authorToken, articleId);

        HttpResponse<String> onV1 =
                client.get("/api/v1" + findingsPath(articleId) + "?version=" + v1.getId(), authorToken);
        OpenApiResponseValidator.assertValidGet(findingsPath(articleId), onV1);
        JsonNode v1Findings = objectMapper.readTree(onV1.body());
        JsonNode typo = arrayStream(v1Findings)
                .filter(f -> "typography".equals(f.path("type").asString()))
                .findFirst()
                .orElseThrow();
        UUID findingId = UUID.fromString(typo.path("id").asString());
        String quote = typo.path("anchors").get(0).path("quote").asString();
        String v1AnchorVersion = typo.path("anchors").get(0).path("versionId").asString();
        assertThat(v1AnchorVersion).isEqualTo(v1.getId().toString());

        TextVersion v2 = commitTrack3DocumentWithBlockText(
                authorToken,
                articleId,
                FIXTURE_TYPO,
                "Преамбула. Он сказал " + quote + " всем. Одно - другое. Эпилог.");

        HttpResponse<String> stillV1 =
                client.get("/api/v1" + findingsPath(articleId) + "?version=" + v1.getId(), authorToken);
        JsonNode onOld = arrayStream(objectMapper.readTree(stillV1.body()))
                .filter(f -> findingId.toString().equals(f.path("id").asString()))
                .findFirst()
                .orElseThrow();
        assertThat(onOld.path("anchors").get(0).path("versionId").asString()).isEqualTo(v1.getId().toString());

        HttpResponse<String> onV2 =
                client.get("/api/v1" + findingsPath(articleId) + "?version=" + v2.getId(), authorToken);
        OpenApiResponseValidator.assertValidGet(findingsPath(articleId), onV2);
        JsonNode v2Finding = arrayStream(objectMapper.readTree(onV2.body()))
                .filter(f -> findingId.toString().equals(f.path("id").asString()))
                .findFirst()
                .orElseThrow();
        assertThat(v2Finding.path("anchors").get(0).path("versionId").asString())
                .isEqualTo(v2.getId().toString());
        assertThat(v2Finding.path("anchors").get(0).path("status").asString()).isIn("exact", "fuzzy");
        assertThat(v2Finding.path("anchors").get(0).path("quote").asString()).isEqualTo(quote);
    }

    @Test
    void changedBlocksScopeAfterPriorDoneRun() throws Exception {
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        configureOfficeForWave1(editorToken);
        String authorToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorToken, "Track3 changed blocks");
        TextVersion v1 = commitTrack3Document(authorToken, articleId);
        runAndDrainWave1(authorToken, articleId);

        HttpResponse<String> openAfterFull =
                client.get("/api/v1" + findingsPath(articleId) + "?status=open", authorToken);
        JsonNode openV1 = objectMapper.readTree(openAfterFull.body());
        long typoOnTypoBlock = arrayStream(openV1)
                .filter(f -> anchorBlockIds(f).contains(FIXTURE_TYPO))
                .count();
        long onUnchanged = arrayStream(openV1)
                .filter(f -> anchorBlockIds(f).contains(FIXTURE_UNCHANGED))
                .count();

        TextVersion v2 = commitTrack3DocumentWithBlockText(
                authorToken, articleId, FIXTURE_CHANGED, "изменённый пункт списка");

        String runsPath = runsPath(articleId);
        HttpResponse<String> postRuns = client.postJson(
                "/api/v1" + runsPath,
                authorToken,
                "{\"types\":[\"typography\",\"glossary\",\"style\"],\"selfCheck\":false}");
        assertThat(postRuns.statusCode()).isEqualTo(202);
        OpenApiResponseValidator.assertValidPost(runsPath, postRuns);
        JsonNode created = objectMapper.readTree(postRuns.body());
        assertThat(created).hasSize(3);
        List<UUID> runIds = new ArrayList<>();
        for (JsonNode node : created) {
            assertThat(node.path("scope").asString()).isEqualTo("changed_blocks");
            runIds.add(UUID.fromString(node.path("id").asString()));
            CheckRun entity = dataManager.load(CheckRun.class)
                    .id(UUID.fromString(node.path("id").asString()))
                    .one();
            assertThat(entity.getBlockIds()).contains(FIXTURE_CHANGED);
        }

        for (UUID runId : runIds) {
            CheckRunsTestSupport.drainAndAssertRunDone(
                    jdbcTemplate, checkBlockJobHandler, dataManager, runId);
        }

        HttpResponse<String> openAfterChanged =
                client.get("/api/v1" + findingsPath(articleId) + "?status=open", authorToken);
        JsonNode openV2 = objectMapper.readTree(openAfterChanged.body());
        assertThat(arrayStream(openV2).filter(f -> anchorBlockIds(f).contains(FIXTURE_TYPO)).count())
                .isEqualTo(typoOnTypoBlock);
        assertThat(arrayStream(openV2).filter(f -> anchorBlockIds(f).contains(FIXTURE_UNCHANGED)).count())
                .isEqualTo(onUnchanged);

        HttpResponse<String> noopRuns = client.postJson(
                "/api/v1" + runsPath,
                authorToken,
                "{\"types\":[\"typography\"],\"selfCheck\":false}");
        assertThat(noopRuns.statusCode()).isEqualTo(202);
        OpenApiResponseValidator.assertValidPost(runsPath, noopRuns);
        UUID immediateId =
                UUID.fromString(objectMapper.readTree(noopRuns.body()).get(0).path("id").asString());
        CheckRun immediate = dataManager.load(CheckRun.class).id(immediateId).one();
        assertThat(immediate.getStatus()).isEqualTo(CheckRunStatus.DONE);
        assertThat(immediate.getBlockIds()).isEqualTo("[]");
        assertThat(CheckRunsTestSupport.taskInstancesForRun(jdbcTemplate, immediateId)).isEmpty();

        HttpResponse<String> immediateGet = client.get("/api/v1/runs/" + immediateId, authorToken);
        OpenApiResponseValidator.assertValidGet("/runs/" + immediateId, immediateGet);
        assertThat(objectMapper.readTree(immediateGet.body()).path("status").asString()).isEqualTo("done");
    }

    @Test
    void permissionsSmoke() throws Exception {
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        configureOfficeForWave1(editorToken);
        String authorAToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        String authorBToken = client.obtainAccessToken(authorB.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorAToken, "Track3 permissions");
        commitTrack3Document(authorAToken, articleId);

        String runsPath = runsPath(articleId);
        assertThat(client.get("/api/v1" + runsPath, authorBToken).statusCode()).isEqualTo(404);
        assertThat(client.postJson("/api/v1" + runsPath, authorBToken, "{\"types\":[\"typography\"]}")
                        .statusCode())
                .isEqualTo(404);
        assertThat(client.get("/api/v1" + findingsPath(articleId), authorBToken).statusCode())
                .isEqualTo(404);

        List<RunRef> started = startWave1Runs(authorAToken, articleId);
        UUID runId = started.getFirst().id();
        assertThat(client.get("/api/v1/runs/" + runId, authorBToken).statusCode()).isEqualTo(404);

        String otherToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        UUID otherArticle = createArticleInOffice(otherToken, otherOffice, "Cross office runs");
        commitTrack3Document(otherToken, otherArticle);
        UUID otherRun = startSingleRun(otherToken, otherArticle, "typography", "full");
        assertThat(client.get("/api/v1/runs/" + otherRun, editorToken).statusCode()).isEqualTo(404);

        assertThat(client.get("/api/v1/runs/" + UUID.randomUUID(), null).statusCode()).isEqualTo(401);

        assertJobCounts(started);
        for (RunRef run : started) {
            CheckRunsTestSupport.drainAndAssertRunDone(
                    jdbcTemplate, checkBlockJobHandler, dataManager, run.id());
        }
        CheckRunsTestSupport.drainAndAssertRunDone(
                jdbcTemplate, checkBlockJobHandler, dataManager, otherRun);
        HttpResponse<String> editorFindings =
                client.get("/api/v1" + findingsPath(articleId), editorToken);
        assertThat(editorFindings.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(findingsPath(articleId), editorFindings);
        assertThat(objectMapper.readTree(editorFindings.body())).isNotEmpty();
    }

    private void configureOfficeForWave1(String editorToken) throws Exception {
        String dictPath = "/offices/" + memberOffice.getId() + "/dictionaries";
        HttpResponse<String> dictCreate = client.postJson(
                "/api/v1" + dictPath, editorToken, "{\"kind\":\"glossary\",\"name\":\"Track3 glossary\"}");
        assertThat(dictCreate.statusCode()).isEqualTo(201);
        UUID dictionaryId =
                UUID.fromString(objectMapper.readTree(dictCreate.body()).path("id").asString());

        String entryPath = dictPath + "/" + dictionaryId + "/entries";
        HttpResponse<String> entryCreate = client.postJson(
                "/api/v1" + entryPath,
                editorToken,
                "{\"term\":\"Apache Kafka\",\"variants\":[\"Kafka\"],\"preferred\":\"Apache Kafka\"}");
        assertThat(entryCreate.statusCode()).isEqualTo(201);

        String settingsPath = "/offices/" + memberOffice.getId() + "/settings";
        String settingsBody = """
                {"enabledChecks":["typography","glossary","style"],"typographyRules":{},\
                "glossary":"%s"}
                """
                .formatted(dictionaryId);
        HttpResponse<String> settingsPut = client.putJson("/api/v1" + settingsPath, editorToken, settingsBody);
        assertThat(settingsPut.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPut(settingsPath, settingsPut);
    }

    private List<RunRef> startWave1Runs(String token, UUID articleId) throws Exception {
        String path = runsPath(articleId);
        HttpResponse<String> response = client.postJson("/api/v1" + path, token, WAVE1_RUN_BODY);
        assertThat(response.statusCode()).isEqualTo(202);
        OpenApiResponseValidator.assertValidPost(path, response);
        List<RunRef> refs = new ArrayList<>();
        for (JsonNode node : objectMapper.readTree(response.body())) {
            refs.add(new RunRef(
                    UUID.fromString(node.path("id").asString()),
                    node.path("checkType").asString(),
                    node.path("status").asString()));
        }
        return refs;
    }

    private UUID startSingleRun(String token, UUID articleId, String type, String scope) throws Exception {
        String path = runsPath(articleId);
        String body = "{\"types\":[\"" + type + "\"],\"scope\":\"" + scope + "\",\"selfCheck\":true}";
        HttpResponse<String> response = client.postJson("/api/v1" + path, token, body);
        assertThat(response.statusCode()).isEqualTo(202);
        OpenApiResponseValidator.assertValidPost(path, response);
        return UUID.fromString(objectMapper.readTree(response.body()).get(0).path("id").asString());
    }

    private void runAndDrainWave1(String token, UUID articleId) throws Exception {
        List<RunRef> runs = startWave1Runs(token, articleId);
        assertJobCounts(runs);
        for (RunRef run : runs) {
            CheckRunsTestSupport.drainAndAssertRunDone(
                    jdbcTemplate, checkBlockJobHandler, dataManager, run.id());
        }
    }

    private void assertJobCounts(List<RunRef> runs) {
        for (RunRef run : runs) {
            int expected =
                    switch (run.checkType()) {
                        case "typography" -> TYPOGRAPHY_JOBS;
                        case "glossary" -> GLOSSARY_JOBS;
                        case "style" -> STYLE_JOBS;
                        default -> throw new IllegalStateException("unexpected: " + run.checkType());
                    };
            CheckRunsTestSupport.assertQueuedJobsExist(jdbcTemplate, run.id(), expected);
        }
    }

    private TextVersion commitTrack3Document(String token, UUID articleId) throws Exception {
        return commitTrack3DocumentJson(token, articleId, loadTrack3Fixture());
    }

    private TextVersion commitTrack3DocumentWithBlockText(
            String token, UUID articleId, String blockId, String plainText) throws Exception {
        JsonNode doc = objectMapper.readTree(loadTrack3Fixture());
        setBlockPlainText(doc, blockId, plainText);
        return commitTrack3DocumentJson(token, articleId, objectMapper.writeValueAsString(doc));
    }

    private TextVersion commitTrack3DocumentJson(String token, UUID articleId, String rawJson) throws Exception {
        String json = documentProcessor.normalize(rawJson).json();
        int revision = objectMapper.readTree(
                        client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision")
                .asInt();
        client.putJson(
                "/api/v1/articles/" + articleId + "/draft", token, "{\"revision\":" + revision + ",\"doc\":" + json + "}");
        HttpResponse<String> commit =
                client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        assertThat(commit.statusCode()).isEqualTo(201);
        UUID versionId = UUID.fromString(objectMapper.readTree(commit.body()).path("id").asString());
        return dataManager.load(TextVersion.class).id(versionId).one();
    }

    private String loadTrack3Fixture() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/track3-wave1-acceptance.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes());
        }
    }

    private void setBlockPlainText(JsonNode doc, String blockId, String plainText) {
        ObjectNode block = (ObjectNode) findBlockById(doc, blockId);
        ArrayNode inline = objectMapper.createArrayNode();
        inline.addObject().put("type", "text").put("text", plainText);
        block.set("content", inline);
    }

    private static JsonNode findBlockById(JsonNode doc, String blockId) {
        JsonNode found = findBlockRecursive(doc.get("content"), blockId);
        if (found != null) {
            return found;
        }
        throw new IllegalArgumentException("Block not found: " + blockId);
    }

    private static JsonNode findBlockRecursive(JsonNode nodes, String blockId) {
        if (nodes == null || !nodes.isArray()) {
            return null;
        }
        for (JsonNode node : nodes) {
            JsonNode attrs = node.get("attrs");
            if (attrs != null && blockId.equals(attrs.path("blockId").asString(null))) {
                return node;
            }
            JsonNode nested = findBlockRecursive(node.get("content"), blockId);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    private int[] anchorRangeOnVersion(TextVersion version, String blockId, String quote) {
        var index = checkInputService.indexTextVersion(version);
        String text = index.blocks().stream()
                .filter(b -> b.blockId().equals(blockId))
                .findFirst()
                .orElseThrow()
                .text();
        int start = text.indexOf(quote);
        assertThat(start).isGreaterThanOrEqualTo(0);
        return new int[] {start, start + quote.length()};
    }

    private static List<JsonNode> findingsAtBlock(JsonNode findings, String blockId) {
        return StreamSupport.stream(findings.spliterator(), false)
                .filter(f -> anchorBlockIds(f).contains(blockId))
                .toList();
    }

    private static boolean hasExactAnchorOnBlock(JsonNode finding, String blockId) {
        return arrayStream(finding.path("anchors"))
                .anyMatch(a -> blockId.equals(a.path("blockId").asString())
                        && "exact".equals(a.path("status").asString())
                        && a.path("quote").asString().length() > 0);
    }

    private static java.util.stream.Stream<JsonNode> arrayStream(JsonNode array) {
        if (array == null || !array.isArray()) {
            return java.util.stream.Stream.empty();
        }
        return StreamSupport.stream(array.spliterator(), false);
    }

    private static Set<String> anchorBlockIds(JsonNode finding) {
        Set<String> ids = new HashSet<>();
        finding.path("anchors").forEach(a -> ids.add(a.path("blockId").asString()));
        return ids;
    }

    private static String runsPath(UUID articleId) {
        return "/articles/" + articleId + "/runs";
    }

    private static String decisionPath(UUID findingId) {
        return "/findings/" + findingId + "/decision";
    }

    private static String memoryListPath(UUID officeId) {
        return "/offices/" + officeId + "/memory";
    }

    private static String discussionPath(UUID findingId) {
        return "/findings/" + findingId + "/discussion";
    }

    private record RunRef(UUID id, String checkType, String initialStatus) {}
}