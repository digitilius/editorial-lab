// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.checks.llm.FactsInventoryClaim;
import com.digitilius.editoriallab.checks.llm.FactsInventoryLlmOutput;
import com.digitilius.editoriallab.checks.llm.FactsVerificationClaim;
import com.digitilius.editoriallab.checks.llm.FactsVerificationLlmOutput;
import com.digitilius.editoriallab.checks.llm.PlatformCheckPromptSeeder;
import com.digitilius.editoriallab.checks.llm.RequirementsCoverageItem;
import com.digitilius.editoriallab.checks.llm.RequirementsCoverageLlmOutput;
import com.digitilius.editoriallab.checks.llm.StyleStampItem;
import com.digitilius.editoriallab.checks.llm.StyleStampsLlmOutput;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobHandler;
import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.Step415LlmAcceptanceFakes;
import com.digitilius.editoriallab.checks.support.Step415MutableSourceProvider;
import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.SourceKind;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.process.guard.Blocker;
import com.digitilius.editoriallab.process.guard.BlockerKind;
import com.digitilius.editoriallab.process.guard.FindingGuard;
import com.digitilius.editoriallab.process.guard.GuardOverride;
import com.digitilius.editoriallab.process.guard.GuardResult;
import com.digitilius.editoriallab.process.guard.GuardedTransition;
import com.digitilius.editoriallab.process.guard.TransitionRules;
import com.digitilius.editoriallab.test_support.CheckRunsTestSupport;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(
        properties = {
            "main.datasource.url=jdbc:hsqldb:mem:step415_llm_acceptance;DB_CLOSE_DELAY=-1;shutdown=true",
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1",
            "editorial-lab.checks.style.stamps.enabled=true",
            "editorial-lab.checks.requirements.coverage.enabled=true",
            "editorial-lab.checks.facts.sources.enabled=true"
        })
@Import(Step415LlmAcceptanceFakes.class)
class Step415LlmChecksAcceptanceApiTest extends FindingsApiIntegrationTest {

    static final String P_STYLE_STAMPS = "check.style_stamps";
    static final String P_REQUIREMENTS = "check.requirements";
    static final String P_FACTS_INV = "check.facts_inventory";
    static final String P_FACTS_VERIFY = "check.facts_sources";

    static final String B_STAMP = "b_415p000002";
    static final String B_FACT = "b_415p000004";

    static final String REQ_TEXT = "Упомянуть Kafka";
    static final String TITLE_STYLE_STAMP = "Стилистический штамп";
    static final String TITLE_REQ_NOT_MET = "Требование не выполнено";
    static final String TITLE_LIKELY_FALSE = "Утверждение, скорее всего, неверно";
    static final String TITLE_UNVERIFIED = "Не удалось подтвердить утверждение";

    static final UUID SOURCE_DOC_ID = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

    static final int TYPOGRAPHY_JOBS = 1;
    static final int GLOSSARY_JOBS = 1;
    static final int STYLE_JOBS = 3;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    CheckBlockJobHandler checkBlockJobHandler;

    @Autowired
    FindingGuard findingGuard;

    @Autowired
    PlatformCheckPromptSeeder promptSeeder;

    @Autowired
    @Qualifier("step415FakeLlmGateway")
    FakeLlmGateway fakeLlm;

    @Autowired
    Step415MutableSourceProvider mutableSources;

    @AfterEach
    @Override
    protected void tearDown() {
        CheckRunsTestSupport.deleteAllCheckBlockScheduledTasks(jdbcTemplate);
        fakeLlm.reset();
        mutableSources.clear();
        super.tearDown();
    }

    @Test
    void wave1_styleStamps_advisoryDoesNotBlockTransitions() throws Exception {
        fakeLlm.enqueueSuccess(
                P_STYLE_STAMPS,
                new StyleStampsLlmOutput(List.of(new StyleStampItem(B_STAMP, "KRaft", "expl", null))));

        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleViaApi(authorToken, "Step415 wave1 style");
        commitStep415Document(authorToken, articleId);

        List<RunRef> runs = startRuns(authorToken, articleId, List.of("typography", "glossary", "style"));
        assertThat(runs).hasSize(3);
        assertJobCounts(runs);
        runs.forEach(r -> drainAndAssertStatus(r.id(), CheckRunStatus.DONE));

        RunRef styleRun = runs.stream().filter(r -> "style".equals(r.checkType())).findFirst().orElseThrow();
        JsonNode styleNode = getRunJson(authorToken, styleRun.id());
        assertThat(styleNode.path("status").asString()).isEqualTo("done");
        JsonNode styleBlocks = styleNode.path("report").path("blocks");
        assertThat(styleBlocks.path("style.repeats").path("status").asString()).isEqualTo("done");
        assertThat(styleBlocks.path("style.long-sentences").path("status").asString()).isEqualTo("done");
        assertThat(styleBlocks.path("style.stamps").path("status").asString()).isEqualTo("done");

        JsonNode findings = getFindingsJson(authorToken, articleId);
        JsonNode stampFinding = findingByTitle(findings, TITLE_STYLE_STAMP);
        assertThat(stampFinding.path("type").asString()).isEqualTo("style");
        assertThat(stampFinding.path("severity").asString()).isEqualTo("advisory");
        assertThat(anchorBlockIds(stampFinding)).contains(B_STAMP);
        Finding entity = loadFinding(stampFinding);
        assertThat(TransitionRules.isFindingBlocking(GuardedTransition.CLOSE_MEANING, entity)).isFalse();
        assertThat(TransitionRules.isFindingBlocking(GuardedTransition.READY, entity)).isFalse();
        assertThat(findingGuard.evaluate(articleId, GuardedTransition.READY).blockers())
                .noneMatch(b -> b.kind() == BlockerKind.FINDING && entity.getId().equals(b.id()));
        assertThat(findingGuard.evaluate(articleId, GuardedTransition.CLOSE_MEANING).blockers())
                .noneMatch(b -> b.kind() == BlockerKind.FINDING && entity.getId().equals(b.id()));
    }

    @Test
    void wave1_styleStampsConnectionFailure_runStillDone() throws Exception {
        fakeLlm.enqueueFailure(P_STYLE_STAMPS, new LlmException("connectionNotConfigured", "none"));

        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleViaApi(authorToken, "Step415 wave1 stamp fail");
        commitStep415Document(authorToken, articleId);

        List<RunRef> runs = startRuns(authorToken, articleId, List.of("typography", "glossary", "style"));
        assertJobCounts(runs);
        runs.forEach(r -> drainAndAssertStatus(r.id(), CheckRunStatus.DONE));

        RunRef styleRun = runs.stream().filter(r -> "style".equals(r.checkType())).findFirst().orElseThrow();
        JsonNode styleBlocks = getRunJson(authorToken, styleRun.id()).path("report").path("blocks");
        assertThat(styleBlocks.path("style.stamps").path("status").asString()).isEqualTo("failed");
        CheckRun styleEntity = dataManager.load(CheckRun.class).id(styleRun.id()).one();
        String stampError = objectMapper
                .readTree(styleEntity.getReport())
                .path("blocks")
                .path("style.stamps")
                .path("error")
                .asString();
        assertThat(stampError).isNotBlank();
        assertThat(styleBlocks.path("style.repeats").path("status").asString()).isEqualTo("done");
        assertThat(styleBlocks.path("style.long-sentences").path("status").asString()).isEqualTo("done");

        for (RunRef run : runs) {
            if (!"style".equals(run.checkType())) {
                assertThat(getRunJson(authorToken, run.id()).path("status").asString()).isEqualTo("done");
            }
        }
        assertThat(fakeLlm.recordedCalls()).hasSize(1);
        assertThat(fakeLlm.recordedCalls().getFirst().request().promptCode()).isEqualTo(P_STYLE_STAMPS);
    }

    @Test
    void wave2_allBlocksConnectionFailure_failedRunBlocksReady_overrideAllowed() throws Exception {
        fakeLlm.enqueueFailure(P_REQUIREMENTS, new LlmException("connectionNotConfigured", "none"));
        fakeLlm.enqueueFailure(P_FACTS_INV, new LlmException("connectionNotConfigured", "none"));

        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleWithRequirements(authorToken, "Step415 wave2 fail", REQ_TEXT);
        commitStep415Document(authorToken, articleId);

        List<RunRef> runs = startRuns(authorToken, articleId, List.of("requirements", "facts"));
        assertThat(runs).hasSize(2);
        UUID reqRunId = runs.stream()
                .filter(r -> "requirements".equals(r.checkType()))
                .map(RunRef::id)
                .findFirst()
                .orElseThrow();
        UUID factsRunId = runs.stream()
                .filter(r -> "facts".equals(r.checkType()))
                .map(RunRef::id)
                .findFirst()
                .orElseThrow();
        drainAndAssertStatus(reqRunId, CheckRunStatus.FAILED);
        drainAndAssertStatus(factsRunId, CheckRunStatus.FAILED);

        GuardResult guard = findingGuard.evaluate(articleId, GuardedTransition.READY);
        assertThat(guard.overridable()).isTrue();
        Set<UUID> runBlockers = guard.blockers().stream()
                .filter(b -> b.kind() == BlockerKind.RUN)
                .map(Blocker::id)
                .collect(Collectors.toSet());
        assertThat(runBlockers).containsExactlyInAnyOrder(reqRunId, factsRunId);
        assertThat(GuardOverride.canOverride(GuardedTransition.READY, MembershipRole.EDITOR, guard))
                .isTrue();
        GuardOverride.validateOverrideReason("release override");
        assertThat(GuardOverride.canOverride(GuardedTransition.READY, MembershipRole.AUTHOR, guard))
                .isFalse();
    }

    @Test
    void wave2_requirementsSkippedNoInput_factsInventoryDone() throws Exception {
        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleWithRequirements(authorToken, "Step415 skip req", null);
        commitStep415Document(authorToken, articleId);

        UUID reqRunId = startRuns(authorToken, articleId, List.of("requirements")).getFirst().id();
        drainAndAssertStatus(reqRunId, CheckRunStatus.DONE);
        assertThat(blockStatus(authorToken, reqRunId, "requirements.coverage")).isEqualTo("skipped_no_input");
        assertThat(getFindingsJson(authorToken, articleId)).isEmpty();

        mutableSources.clear();
        enqueueFactsInventory(oneFactClaim(B_FACT, "100 млн", "Бюджет 100 млн"));
        UUID factsRunId = startRuns(authorToken, articleId, List.of("facts")).getFirst().id();
        drainAndAssertStatus(factsRunId, CheckRunStatus.DONE);
        assertThat(factsData(authorToken, factsRunId).path("inventoryOnly").asBoolean()).isTrue();
        assertThat(fakeLlm.recordedCalls()).hasSize(1);
        assertThat(fakeLlm.recordedCalls().getFirst().request().promptCode()).isEqualTo(P_FACTS_INV);
        assertThat(arrayStream(getFindingsJson(authorToken, articleId))
                        .noneMatch(f -> "fact".equals(f.path("type").asString())))
                .isTrue();
    }

    @Test
    void wave2_requirementsNotMet_holdsCloseMeaning() throws Exception {
        fakeLlm.enqueueSuccess(
                P_REQUIREMENTS,
                new RequirementsCoverageLlmOutput(
                        List.of(new RequirementsCoverageItem(REQ_TEXT, "not_met", List.of(), null))));

        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleWithRequirements(authorToken, "Step415 req not met", REQ_TEXT);
        commitStep415Document(authorToken, articleId);

        UUID runId = startRuns(authorToken, articleId, List.of("requirements")).getFirst().id();
        drainAndAssertStatus(runId, CheckRunStatus.DONE);

        JsonNode finding = findingByTitle(getFindingsJson(authorToken, articleId), TITLE_REQ_NOT_MET);
        assertThat(finding.path("type").asString()).isEqualTo("requirement");
        assertThat(finding.path("severity").asString()).isEqualTo("mandatory");

        Finding entity = loadFinding(finding);
        GuardResult guard = findingGuard.evaluate(articleId, GuardedTransition.CLOSE_MEANING);
        assertThat(guard.overridable()).isTrue();
        assertThat(guard.blockers()).anyMatch(b -> b.kind() == BlockerKind.FINDING && entity.getId().equals(b.id()));
        assertThat(TransitionRules.isFindingBlocking(GuardedTransition.CLOSE_MEANING, entity)).isTrue();
    }

    @Test
    void wave2_factsSources_likelyFalseHoldsReady_unverifiedAdvisoryDoesNot_confirmedInReportOnly() throws Exception {
        mutableSources.setSources(
                List.of(new SourceDocText(SOURCE_DOC_ID, "Источник", "Текст источника для проверки.")));
        enqueueFactsInventory(new FactsInventoryLlmOutput(List.of(
                new FactsInventoryClaim(B_FACT, "100 млн", "Бюджет 100 млн"),
                new FactsInventoryClaim(B_FACT, "в 2020", "Событие в 2020"),
                new FactsInventoryClaim(B_FACT, "пять лет", "Срок пять лет"))));
        enqueueFactsVerification(new FactsVerificationLlmOutput(List.of(
                new FactsVerificationClaim("c1", "likely_false", SOURCE_DOC_ID.toString(), "другая цифра", "противоречие"),
                new FactsVerificationClaim("c2", "unverified", null, null, "нет данных"),
                new FactsVerificationClaim("c3", "confirmed_source", SOURCE_DOC_ID.toString(), "пять лет", "ок"))));

        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleWithRequirements(authorToken, "Step415 facts full", REQ_TEXT);
        commitStep415Document(authorToken, articleId);

        UUID runId = startRuns(authorToken, articleId, List.of("facts")).getFirst().id();
        drainAndAssertStatus(runId, CheckRunStatus.DONE);

        JsonNode findings = getFindingsJson(authorToken, articleId);
        assertThat(findings).hasSize(2);
        Finding likelyFalse = loadFinding(findingByTitle(findings, TITLE_LIKELY_FALSE));
        Finding unverified = loadFinding(findingByTitle(findings, TITLE_UNVERIFIED));
        assertThat(likelyFalse.getType()).isEqualTo(FindingType.FACT);
        assertThat(likelyFalse.getSeverity()).isEqualTo(FindingSeverity.MANDATORY);
        assertThat(likelyFalse.getClaimStatus()).isEqualTo(ClaimStatus.LIKELY_FALSE);
        assertThat(unverified.getSeverity()).isEqualTo(FindingSeverity.ADVISORY);
        assertThat(unverified.getClaimStatus()).isEqualTo(ClaimStatus.UNVERIFIED);
        assertThat(TransitionRules.isFindingBlocking(GuardedTransition.READY, likelyFalse)).isTrue();
        assertThat(TransitionRules.isFindingBlocking(GuardedTransition.READY, unverified)).isFalse();
        List<Blocker> readyBlockers = findingGuard.evaluate(articleId, GuardedTransition.READY).blockers();
        assertThat(readyBlockers).anyMatch(b -> b.kind() == BlockerKind.FINDING && likelyFalse.getId().equals(b.id()));
        assertThat(readyBlockers).noneMatch(b -> b.kind() == BlockerKind.FINDING && unverified.getId().equals(b.id()));

        JsonNode factsData = factsData(authorToken, runId);
        assertThat(arrayStream(factsData.path("claims"))
                        .anyMatch(c -> "confirmed_source".equals(c.path("status").asString())))
                .isTrue();
        assertThat(factsData.path("confirmed").asInt()).isEqualTo(1);

        List<Source> sources = dataManager.load(Source.class)
                .query("select s from editlab_Source s where s.finding.id = :findingId")
                .parameter("findingId", likelyFalse.getId())
                .list();
        assertThat(sources).hasSize(1);
        assertThat(sources.getFirst().getKind()).isEqualTo(SourceKind.ARTICLE);
        assertThat(sources.getFirst().getSourceDocumentId()).isEqualTo(SOURCE_DOC_ID);
    }

    @Test
    void wave2_factsSources_noSources_inventoryOnly() throws Exception {
        mutableSources.clear();
        enqueueFactsInventory(oneFactClaim(B_FACT, "100 млн", "Бюджет 100 млн"));

        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleViaApi(authorToken, "Step415 facts inv only");
        commitStep415Document(authorToken, articleId);

        UUID runId = startRuns(authorToken, articleId, List.of("facts")).getFirst().id();
        drainAndAssertStatus(runId, CheckRunStatus.DONE);
        assertThat(factsData(authorToken, runId).path("inventoryOnly").asBoolean()).isTrue();
        assertThat(fakeLlm.recordedCalls()).hasSize(1);
        assertThat(getFindingsJson(authorToken, articleId)).isEmpty();
    }

    @Test
    void wave2_requirements_missingPrompt_skippedNoPrompt() throws Exception {
        String authorToken = authorTokenWithOffice();
        UUID articleId = createArticleWithRequirements(authorToken, "Step415 no prompt", REQ_TEXT);
        commitStep415Document(authorToken, articleId);

        try {
            deletePlatformPrompt(P_REQUIREMENTS);
            UUID runId = startRuns(authorToken, articleId, List.of("requirements")).getFirst().id();
            drainAndAssertStatus(runId, CheckRunStatus.DONE);
            assertThat(blockStatus(authorToken, runId, "requirements.coverage")).isEqualTo("skipped_no_prompt");
            assertThat(fakeLlm.recordedCalls()).isEmpty();
        } finally {
            promptSeeder.ensureAll();
        }
    }

    private String authorTokenWithOffice() throws Exception {
        configureOfficeForLlmAcceptance(client.obtainAccessToken(editorUser.getUsername(), PASSWORD));
        return client.obtainAccessToken(authorA.getUsername(), PASSWORD);
    }

    private JsonNode factsData(String token, UUID runId) throws Exception {
        return getRunJson(token, runId).path("report").path("blocks").path("facts.sources").path("data");
    }

    private String blockStatus(String token, UUID runId, String blockId) throws Exception {
        return getRunJson(token, runId).path("report").path("blocks").path(blockId).path("status").asString();
    }

    private void configureOfficeForLlmAcceptance(String editorToken) throws Exception {
        String dictPath = "/offices/" + memberOffice.getId() + "/dictionaries";
        HttpResponse<String> dictCreate = client.postJson(
                "/api/v1" + dictPath, editorToken, "{\"kind\":\"glossary\",\"name\":\"Step415 glossary\"}");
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
                {"enabledChecks":["typography","glossary","style","requirements","facts"],\
                "typographyRules":{},"glossary":"%s"}
                """
                .formatted(dictionaryId);
        HttpResponse<String> settingsPut = client.putJson("/api/v1" + settingsPath, editorToken, settingsBody);
        assertThat(settingsPut.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPut(settingsPath, settingsPut);
    }

    private UUID createArticleWithRequirements(String token, String title, String requirementsText) throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("office", memberOffice.getId().toString());
        body.put("title", title);
        body.put("source", "paste");
        body.put("text", "body");
        if (requirementsText != null) {
            body.put("requirementsText", requirementsText);
        }
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, objectMapper.writeValueAsString(body));
        assertThat(response.statusCode()).isEqualTo(201);
        UUID id = UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
        articleIds.add(id);
        return id;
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

    private List<RunRef> startRuns(String token, UUID articleId, List<String> types) throws Exception {
        String typesJson = types.stream().map(t -> "\"" + t + "\"").collect(Collectors.joining(","));
        String path = runsPath(articleId);
        String body = "{\"types\":[" + typesJson + "],\"scope\":\"full\",\"selfCheck\":true}";
        HttpResponse<String> response = client.postJson("/api/v1" + path, token, body);
        assertThat(response.statusCode()).isEqualTo(202);
        OpenApiResponseValidator.assertValidPost(path, response);
        List<RunRef> refs = new ArrayList<>();
        for (JsonNode node : objectMapper.readTree(response.body())) {
            refs.add(new RunRef(
                    UUID.fromString(node.path("id").asString()), node.path("checkType").asString()));
        }
        return refs;
    }

    private void assertJobCounts(List<RunRef> runs) {
        for (RunRef run : runs) {
            int expected =
                    switch (run.checkType()) {
                        case "typography" -> TYPOGRAPHY_JOBS;
                        case "glossary" -> GLOSSARY_JOBS;
                        case "style" -> STYLE_JOBS;
                        default -> 1;
                    };
            CheckRunsTestSupport.assertQueuedJobsExist(jdbcTemplate, run.id(), expected);
        }
    }

    private void drainAndAssertStatus(UUID runId, CheckRunStatus expected) {
        CheckRunsTestSupport.drainQueuedJobsForRun(jdbcTemplate, checkBlockJobHandler, runId);
        CheckRun run = dataManager.load(CheckRun.class).id(runId).one();
        assertThat(run.getStatus()).isEqualTo(expected);
        assertThat(CheckRunsTestSupport.taskInstancesForRun(jdbcTemplate, runId)).isEmpty();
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
        return arrayStream(findings)
                .filter(f -> title.equals(f.path("title").asString()))
                .findFirst()
                .orElseThrow();
    }

    private void enqueueFactsInventory(FactsInventoryLlmOutput output) {
        fakeLlm.enqueueSuccess(P_FACTS_INV, output);
    }

    private static FactsInventoryLlmOutput oneFactClaim(String blockId, String quote, String claim) {
        return new FactsInventoryLlmOutput(List.of(new FactsInventoryClaim(blockId, quote, claim)));
    }

    private void enqueueFactsVerification(FactsVerificationLlmOutput output) {
        fakeLlm.enqueueSuccess(P_FACTS_VERIFY, output);
    }

    private void deletePlatformPrompt(String code) {
        Prompt prompt = dataManager
                .load(Prompt.class)
                .query("select p from editlab_Prompt p where p.code = :code and p.office is null")
                .parameter("code", code)
                .optional()
                .orElseThrow();
        jdbcTemplate.update("delete from EDITLAB_PROMPT_VERSION where PROMPT_ID = ?", prompt.getId());
        jdbcTemplate.update("delete from EDITLAB_PROMPT where ID = ?", prompt.getId());
    }

    private String loadStep415Fixture() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/step415-llm-acceptance.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes());
        }
    }

    private static java.util.stream.Stream<JsonNode> arrayStream(JsonNode array) {
        if (array == null || !array.isArray()) {
            return java.util.stream.Stream.empty();
        }
        return StreamSupport.stream(array.spliterator(), false);
    }

    private static Set<String> anchorBlockIds(JsonNode finding) {
        return arrayStream(finding.path("anchors"))
                .map(a -> a.path("blockId").asString())
                .collect(Collectors.toSet());
    }

    private static String runsPath(UUID articleId) {
        return "/articles/" + articleId + "/runs";
    }

    private record RunRef(UUID id, String checkType) {}
}