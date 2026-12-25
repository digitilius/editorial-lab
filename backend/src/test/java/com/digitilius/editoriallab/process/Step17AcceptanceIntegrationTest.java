// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.test_support.Await;
import com.digitilius.editoriallab.test_support.EngineContainers;
import com.digitilius.editoriallab.test_support.EngineWebhookRelay;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end acceptance for step 1.7: API cycle with live engine webhooks via the Testcontainers host relay,
 * and rollback of article creation without phantom inbox tasks.
 */
class Step17AcceptanceIntegrationTest extends AbstractEngineIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(60);
    private static final Duration POLL = Duration.ofMillis(500);

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    PlatformTransactionManager transactionManager;

    PkceTestClient client;
    EngineWebhookRelay relay;

    @BeforeEach
    void setUpRelayTarget() {
        relay = EngineContainers.webhookRelay();
        relay.clearRecordedDeliveries();
        EngineContainers.setWebhookTarget(port);
        client = new PkceTestClient(port, objectMapper);
    }

    @AfterEach
    void clearRelayTarget() {
        EngineContainers.clearWebhookTarget();
    }

    @Test
    void firstSliceAcceptance_engineSendsWebhooksEndToEnd() throws Exception {
        Article article = createArticle("Acceptance cycle");
        String processInstanceId = reload(article).getProcessInstanceId();
        assertThat(processInstanceId).isNotBlank();

        awaitAtLeastOne(processInstanceId, d -> isTaskEvent(d)
                && ("task.created".equals(d.eventType()) || "task.assigned".equals(d.eventType())));

        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editor.getUsername(), PASSWORD);

        EngineTask draftTask = activeTask(article);
        HttpResponse<String> submitted = client.postJson(
                actionPath(article, "submit"), authorToken, "{\"comment\":\"ready\"}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "submit")), submitted);
        assertThat(submitted.statusCode()).isEqualTo(200);
        assertThat(json(submitted).get("state").asString()).isEqualTo("draft");

        awaitAtLeastOne(processInstanceId, d -> "task.completed".equals(d.eventType())
                && Objects.equals(draftTask.id(), d.taskId()));
        completeWave1ExternalSteps(article);
        awaitAtLeastOne(processInstanceId, d -> isTaskEvent(d)
                && ("task.created".equals(d.eventType()) || "task.assigned".equals(d.eventType()))
                && ArticleCycleProcess.TASK_REVIEW.equals(d.taskDefinitionKey()));

        HttpResponse<String> editorActions = client.get("/api/v1/actions", editorToken);
        OpenApiResponseValidator.assertValidGet("/actions", editorActions);
        assertThat(actionTypes(editorActions, article)).contains("review");

        EngineTask firstReviewTask = engineClient.tasksOfProcessInstance(processInstanceId).stream()
                .filter(t -> ArticleCycleProcess.TASK_REVIEW.equals(t.taskDefinitionKey()))
                .findFirst()
                .orElseThrow();
        HttpResponse<String> returned = client.postJson(
                actionPath(article, "return"), editorToken, "{\"comment\":\"rework\"}");
        assertThat(returned.statusCode()).isEqualTo(200);
        assertThat(json(returned).get("state").asString()).isEqualTo("draft");

        awaitAtLeastOne(processInstanceId, d -> "task.completed".equals(d.eventType())
                && Objects.equals(firstReviewTask.id(), d.taskId()));
        awaitAtLeastOne(processInstanceId, d -> isTaskEvent(d)
                && ("task.created".equals(d.eventType()) || "task.assigned".equals(d.eventType()))
                && ArticleCycleProcess.TASK_DRAFT.equals(d.taskDefinitionKey()));

        JsonNode authorPanel = json(client.get(panelPath(article), authorToken));
        assertThat(button(authorPanel, "submit").get("enabled").asBoolean()).isTrue();
        HttpResponse<String> authorActions = client.get("/api/v1/actions", authorToken);
        OpenApiResponseValidator.assertValidGet("/actions", authorActions);
        assertThat(actionTypes(authorActions, article)).contains("self_check");

        assertThat(client.postJson(actionPath(article, "submit"), authorToken, "{}").statusCode()).isEqualTo(200);
        completeWave1ExternalSteps(article);
        // The earlier review events also match a type-only predicate, so wait for the second task's projection.
        Await.until(() -> actions(article).stream().anyMatch(a -> a.getStatus() == WorkActionStatus.OPEN
                        && a.getActionType() == WorkActionType.REVIEW
                        && !Objects.equals(firstReviewTask.id(), a.getTaskId())),
                WAIT,
                POLL,
                "The second review task was not projected into an open REVIEW action");

        EngineTask secondReviewTask = engineClient.tasksOfProcessInstance(processInstanceId).stream()
                .filter(t -> ArticleCycleProcess.TASK_REVIEW.equals(t.taskDefinitionKey()))
                .filter(t -> !Objects.equals(firstReviewTask.id(), t.id()))
                .findFirst()
                .orElseThrow();

        HttpResponse<String> closed = client.postJson(
                actionPath(article, "close-meaning"), editorToken, "{\"comment\":\"accepted\"}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "close-meaning")), closed);
        assertThat(closed.statusCode()).isEqualTo(200);
        assertThat(json(closed).get("state").asString()).isEqualTo("review");

        awaitAtLeastOne(processInstanceId, d -> "task.completed".equals(d.eventType())
                && Objects.equals(secondReviewTask.id(), d.taskId()));
        completeWave2ExternalSteps(article);
        awaitAtLeastOne(processInstanceId, d -> isTaskEvent(d)
                && ("task.created".equals(d.eventType()) || "task.assigned".equals(d.eventType()))
                && ArticleCycleProcess.TASK_VERIFY.equals(d.taskDefinitionKey()));
        Await.until(() -> reload(article).getState() == ArticleState.MEANING_CLOSED,
                WAIT,
                POLL,
                "Article did not reach MEANING_CLOSED after tVerify");

        assertThat(reload(article).getState()).isEqualTo(ArticleState.MEANING_CLOSED);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_VERIFY).taskDefinitionKey())
                .isEqualTo(ArticleCycleProcess.TASK_VERIFY);
        assertThat(engineClient.getProcessInstance(processInstanceId)).isPresent();

        awaitEveryEventAcknowledged(processInstanceId);
        assertEnginePayloadShape(processInstanceId);
    }

    @Test
    void rolledBackArticleCreate_leavesNoFalseInboxTask() throws Exception {
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        HttpResponse<String> baselineActions = client.get("/api/v1/actions", authorToken);
        OpenApiResponseValidator.assertValidGet("/actions", baselineActions);
        int relayBefore = relay.recordedDeliveries().size();

        UUID[] articleId = new UUID[1];
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            Article created = systemAuthenticator.withUser(author.getUsername(), () -> articleService.create(
                    office.getId(), "Rollback acceptance", ArticleSource.WRITER, null, null, null));
            articleId[0] = created.getId();
            status.setRollbackOnly();
        });

        assertThat(dataManager.load(Article.class).id(articleId[0]).optional()).isEmpty();
        assertThat(engineClient.findProcessInstances(tenant(), articleId[0].toString())).isEmpty();
        assertThat(workActionsForArticle(articleId[0])).isEmpty();

        HttpResponse<String> afterActions = client.get("/api/v1/actions", authorToken);
        OpenApiResponseValidator.assertValidGet("/actions", afterActions);
        assertThat(afterActions.body()).isEqualTo(baselineActions.body());

        String rolledBackId = articleId[0].toString();
        List<EngineWebhookRelay.Delivery> newDeliveries = relay.recordedDeliveries().subList(relayBefore,
                relay.recordedDeliveries().size());
        assertThat(newDeliveries).noneMatch(d -> d.rawBody() != null && d.rawBody().contains(rolledBackId));
    }

    private void awaitAtLeastOne(String processInstanceId, Predicate<EngineWebhookRelay.Delivery> predicate) {
        Await.until(() -> relay.recordedDeliveries().stream()
                        .anyMatch(d -> processInstanceId.equals(d.processInstanceId()) && predicate.test(d)),
                WAIT,
                POLL,
                "No relay delivery for process " + processInstanceId + " matching " + predicate);
    }

    /**
     * Delivery is at-least-once: a failed attempt is retried by the engine, so every distinct event of the
     * process must end up acknowledged with 204, and the process must have produced at least one event.
     */
    private void awaitEveryEventAcknowledged(String processInstanceId) {
        Await.until(() -> {
                    List<EngineWebhookRelay.Delivery> own = relay.recordedDeliveries().stream()
                            .filter(d -> processInstanceId.equals(d.processInstanceId()))
                            .toList();
                    return !own.isEmpty() && own.stream().map(EngineWebhookRelay.Delivery::eventId).distinct()
                            .allMatch(id -> own.stream().anyMatch(d -> id.equals(d.eventId()) && d.appStatus() == 204));
                },
                WAIT,
                POLL,
                "Not every engine event of process " + processInstanceId + " was acknowledged with 204");
    }

    private void assertEnginePayloadShape(String processInstanceId) {
        EngineWebhookRelay.Delivery sample = relay.recordedDeliveries().stream()
                .filter(d -> processInstanceId.equals(d.processInstanceId()))
                .filter(this::isTaskEvent)
                .filter(d -> d.taskId() != null)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No task event recorded for " + processInstanceId));
        JsonNode body = objectMapper.readTree(sample.rawBody());
        assertThat(body.has("occurredAt")).isTrue();
        assertThat(body.has("assignee")).isTrue();
    }

    private boolean isTaskEvent(EngineWebhookRelay.Delivery delivery) {
        String type = delivery.eventType();
        return type != null && type.startsWith("task.");
    }

    private List<WorkAction> workActionsForArticle(UUID articleId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.subjectType = 'ARTICLE' and e.subjectId = :id")
                .parameter("id", articleId)
                .list());
    }

    private List<String> actionTypes(HttpResponse<String> response, Article article) {
        List<String> types = new ArrayList<>();
        for (JsonNode action : json(response)) {
            if (article.getId().toString().equals(action.get("subjectId").asString())
                    && "ARTICLE".equals(action.get("subjectType").asString())) {
                types.add(action.get("actionType").asString());
            }
        }
        return types;
    }

    private JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return objectMapper.readTree(response.body());
    }

    private static JsonNode button(JsonNode panel, String action) {
        for (JsonNode node : panel.get("buttons")) {
            if (action.equals(node.get("action").asString())) {
                return node;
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