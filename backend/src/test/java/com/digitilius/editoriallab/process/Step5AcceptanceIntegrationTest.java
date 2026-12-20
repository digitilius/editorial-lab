// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.checks.queue.CheckBlockJobHandler;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.ReleaseDecision;
import com.digitilius.editoriallab.process.worker.EngineExternalJobTestDriver;
import com.digitilius.editoriallab.test_support.Await;
import com.digitilius.editoriallab.test_support.CheckRunsTestSupport;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Track 5 acceptance: full article cycle with real {@code checks.enqueue} jobs, guards, override, publish,
 * and reject paths against the real Flowable engine (CI with Docker only).
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(
        properties = {
            "editorial.engine.worker.enabled=true",
            "editorial.engine.worker.poll-interval=PT1H",
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1",
            "editorial.checks.waves.1=typography",
            "editorial.checks.waves.2=typography"
        })
class Step5AcceptanceIntegrationTest extends AbstractEngineIntegrationTest {

    private static final Duration WAVE_WAIT = Duration.ofSeconds(60);
    private static final Duration WAVE_POLL = Duration.ofMillis(500);
    private static final String RELEASE_OVERRIDE_REASON = "release override";

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    ApplicationContext applicationContext;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    CheckBlockJobHandler checkBlockJobHandler;

    PkceTestClient client;

    @BeforeEach
    void setUpClient() {
        client = new PkceTestClient(port, objectMapper);
    }

    @AfterEach
    @Order(1)
    void tearDownTrack5Artifacts() {
        UUID officeId = office.getId();
        removeAll(Finding.class, "editlab_Finding", officeId);
        removeAll(CheckRun.class, "editlab_CheckRun", officeId);
        removeAll(ReleaseDecision.class, "editlab_ReleaseDecision", officeId);
        CheckRunsTestSupport.deleteAllCheckBlockScheduledTasks(jdbcTemplate);
    }

    @Test
    void fullCycle_wavesGuardsOverridePublish() throws Exception {
        Article article = createArticle("Track 5 full cycle");
        assertThat(reload(article).getProcessInstanceId()).isNotBlank();
        assertThat(activeTask(article).taskDefinitionKey()).isEqualTo(ArticleCycleProcess.TASK_DRAFT);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.DRAFT);

        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editor.getUsername(), PASSWORD);

        markDraftChanged(article);
        HttpResponse<String> submitted =
                client.postJson(actionPath(article, "submit"), authorToken, "{\"comment\":\"ready for review\"}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "submit")), submitted);
        assertThat(submitted.statusCode()).isEqualTo(200);

        runWave(article, 1);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.REVIEW);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_REVIEW).taskDefinitionKey())
                .isEqualTo(ArticleCycleProcess.TASK_REVIEW);
        assertWaveRunsDone(article, 1);

        Finding finding = saveMandatoryFinding(article);
        UUID findingId = finding.getId();

        HttpResponse<String> blockedClose = client.postJson(actionPath(article, "close-meaning"), editorToken, "{}");
        assertThat(blockedClose.statusCode()).isEqualTo(422);
        assertThat(client.readProblem(blockedClose).get("code").asString()).isEqualTo("TRANSITION_BLOCKED");
        assertThat(client.readProblem(blockedClose).get("blockers")).isNotEmpty();
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "close-meaning")), blockedClose);

        HttpResponse<String> reviewPanel = client.get(panelPath(article), editorToken);
        OpenApiResponseValidator.assertValidGet(contract(panelPath(article)), reviewPanel);
        JsonNode panel = objectMapper.readTree(reviewPanel.body());
        assertThat(panel.get("blockers")).isNotEmpty();
        assertThat(button(panel, "close-meaning").get("canOverride").asBoolean()).isTrue();

        HttpResponse<String> overrideClose = client.postJson(
                actionPath(article, "close-meaning"),
                editorToken,
                "{\"reason\":\"accept with open requirement\",\"override\":true}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "close-meaning")), overrideClose);
        assertThat(overrideClose.statusCode()).isEqualTo(200);

        runWave(article, 2);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.MEANING_CLOSED);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_VERIFY).taskDefinitionKey())
                .isEqualTo(ArticleCycleProcess.TASK_VERIFY);
        assertWaveRunsDone(article, 2);

        ArticleState atVerify = reload(article).getState();
        HttpResponse<String> rejectAtVerify =
                client.postJson(actionPath(article, "reject"), editorToken, "{\"reason\":\"too late\"}");
        assertThat(rejectAtVerify.statusCode()).isEqualTo(409);
        assertThat(client.readProblem(rejectAtVerify).get("code").asString()).isEqualTo("CONFLICT");
        assertThat(reload(article).getState()).isEqualTo(atVerify);

        HttpResponse<String> blockedReady = client.postJson(actionPath(article, "ready"), editorToken, "{}");
        assertThat(blockedReady.statusCode()).isEqualTo(422);
        assertThat(client.readProblem(blockedReady).get("code").asString()).isEqualTo("TRANSITION_BLOCKED");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "ready")), blockedReady);

        HttpResponse<String> overrideReady = client.postJson(
                actionPath(article, "ready"),
                editorToken,
                "{\"reason\":\"" + RELEASE_OVERRIDE_REASON + "\",\"override\":true}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "ready")), overrideReady);
        assertThat(overrideReady.statusCode()).isEqualTo(200);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.READY_TO_RELEASE);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_RELEASE).taskDefinitionKey())
                .isEqualTo(ArticleCycleProcess.TASK_RELEASE);

        ReleaseDecision decision = dataManager.load(ReleaseDecision.class)
                .query("select d from editlab_ReleaseDecision d where d.article.id = :articleId")
                .parameter("articleId", article.getId())
                .optional()
                .orElseThrow();
        assertThat(decision.getComment()).isEqualTo(RELEASE_OVERRIDE_REASON);

        Event overrideEvent = findStateChangedOverrideEvent(article, RELEASE_OVERRIDE_REASON).orElseThrow();
        assertThat(overrideEvent.getPayload()).contains("override");
        assertThat(overrideEvent.getPayload()).contains(RELEASE_OVERRIDE_REASON);

        ArticleState atRelease = reload(article).getState();
        HttpResponse<String> rejectAtRelease =
                client.postJson(actionPath(article, "reject"), editorToken, "{\"reason\":\"no\"}");
        assertThat(rejectAtRelease.statusCode()).isEqualTo(409);
        assertThat(reload(article).getState()).isEqualTo(atRelease);

        HttpResponse<String> published = client.postJson(actionPath(article, "publish"), editorToken, "{}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "publish")), published);
        assertThat(published.statusCode()).isEqualTo(200);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.PUBLISHED);
        assertThat(reload(article).getPublishedAt()).isNotNull();
        assertThat(findEvent(article, EventType.PUBLISHED)).isPresent();

        String processInstanceId = reload(article).getProcessInstanceId();
        EngineHistoricProcessInstance history =
                engineClient.getHistoricProcessInstance(processInstanceId).orElseThrow();
        assertThat(history.finished()).isTrue();
        assertThat(history.endActivityId()).isEqualTo(ArticleCycleProcess.END_PUBLISHED);

        assertThat(dataManager.load(Finding.class).id(findingId).one().getStatus()).isEqualTo(FindingStatus.OPEN);
    }

    @Test
    void reject_fromDraft() throws Exception {
        Article article = createArticle("Reject from draft");
        String editorToken = client.obtainAccessToken(editor.getUsername(), PASSWORD);
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);

        HttpResponse<String> blankReason =
                client.postJson(actionPath(article, "reject"), editorToken, "{\"reason\":\" \"}");
        assertThat(blankReason.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(blankReason).get("code").asString()).isEqualTo("VALIDATION");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "reject")), blankReason);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.DRAFT);

        HttpResponse<String> authorReject =
                client.postJson(actionPath(article, "reject"), authorToken, "{\"reason\":\"author tries\"}");
        assertThat(authorReject.statusCode()).isEqualTo(403);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.DRAFT);

        String reason = "Does not fit the desk";
        HttpResponse<String> rejected =
                client.postJson(actionPath(article, "reject"), editorToken, "{\"reason\":\"" + reason + "\"}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "reject")), rejected);
        assertThat(rejected.statusCode()).isEqualTo(200);

        taskProjection.reconcileArticle(article.getId());
        Article updated = reload(article);
        assertThat(updated.getState()).isEqualTo(ArticleState.REJECTED);
        assertThat(updated.getRejectReason()).isEqualTo(reason);
        assertThat(findEvent(article, EventType.REJECTED)).isPresent();

        EngineHistoricProcessInstance history =
                engineClient.getHistoricProcessInstance(updated.getProcessInstanceId()).orElseThrow();
        assertThat(history.finished()).isTrue();
        assertThat(history.endActivityId()).isEqualTo(ArticleCycleProcess.END_REJECTED);
    }

    @Test
    void reject_fromReview() throws Exception {
        Article article = createArticle("Reject from review");
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editor.getUsername(), PASSWORD);

        markDraftChanged(article);
        assertThat(client.postJson(actionPath(article, "submit"), authorToken, "{\"comment\":\"submit\"}").statusCode())
                .isEqualTo(200);
        completeWave1(article);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.REVIEW);

        String reason = "Reject during review";
        HttpResponse<String> rejected =
                client.postJson(actionPath(article, "reject"), editorToken, "{\"reason\":\"" + reason + "\"}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "reject")), rejected);
        assertThat(rejected.statusCode()).isEqualTo(200);

        taskProjection.reconcileArticle(article.getId());
        Article updated = reload(article);
        assertThat(updated.getState()).isEqualTo(ArticleState.REJECTED);
        assertThat(updated.getRejectReason()).isEqualTo(reason);

        EngineHistoricProcessInstance history =
                engineClient.getHistoricProcessInstance(updated.getProcessInstanceId()).orElseThrow();
        assertThat(history.finished()).isTrue();
        assertThat(history.endActivityId()).isEqualTo(ArticleCycleProcess.END_REJECTED);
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
        if (wave == 1) {
            Await.until(
                    () -> findActiveUserTask(article, ArticleCycleProcess.TASK_REVIEW).isPresent(),
                    WAVE_WAIT,
                    WAVE_POLL,
                    "tReview after wave 1");
        } else {
            Await.until(
                    () -> findActiveUserTask(article, ArticleCycleProcess.TASK_VERIFY).isPresent(),
                    WAVE_WAIT,
                    WAVE_POLL,
                    "tVerify after wave 2");
        }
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
    }

    private Finding saveMandatoryFinding(Article article) {
        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(article);
        finding.setOffice(office);
        finding.setType(FindingType.REQUIREMENT);
        finding.setSeverity(FindingSeverity.MANDATORY);
        finding.setStatus(FindingStatus.OPEN);
        finding.setTitle("Must fix");
        finding.setAutoFix(false);
        finding.setPlaceNotFound(false);
        finding.setNeedsRecheck(false);
        return dataManager.save(finding);
    }

    private void markDraftChanged(Article article) {
        Article loaded = reload(article);
        loaded.setWorkingDraftDirty(true);
        dataManager.save(loaded);
    }

    private Optional<Event> findEvent(Article article, EventType type) {
        return dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                .parameter("id", article.getId())
                .parameter("type", type.getId())
                .optional();
    }

    private Optional<Event> findStateChangedOverrideEvent(Article article, String reason) {
        return dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                .parameter("id", article.getId())
                .parameter("type", EventType.STATE_CHANGED.getId())
                .list()
                .stream()
                .filter(e -> e.getPayload() != null
                        && e.getPayload().contains("override")
                        && e.getPayload().contains(reason))
                .findFirst();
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

    private static JsonNode button(JsonNode panel, String action) {
        for (JsonNode item : panel.get("buttons")) {
            if (action.equals(item.get("action").asString())) {
                return item;
            }
        }
        throw new AssertionError("No button " + action + " in " + panel);
    }

    private static String contract(String path) {
        return path.substring("/api/v1".length());
    }

    private static String panelPath(Article article) {
        return "/api/v1/articles/" + article.getId() + "/panel";
    }

    private static String actionPath(Article article, String action) {
        return "/api/v1/articles/" + article.getId() + "/actions/" + action;
    }
}