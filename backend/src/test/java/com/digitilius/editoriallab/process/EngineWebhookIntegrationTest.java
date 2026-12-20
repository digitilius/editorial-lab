// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EngineWebhookEvent;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The webhook receiver and the task projection against the real engine. Engine 0.2.0 delivers live
 * webhooks in CI; these tests still drive the receiver with hand-signed POSTs so signature and
 * projection rules stay explicit without relying on delivery order.
 */
class EngineWebhookIntegrationTest extends AbstractEngineIntegrationTest {

    @Test
    void articleCreationProjectsDraftActionOfAuthor() {
        Article article = createArticle("Draft action");

        List<WorkAction> actions = actions(article);
        assertThat(actions).hasSize(1);
        assertThat(actions.getFirst().getActionType()).isEqualTo(WorkActionType.SELF_CHECK);
        assertThat(actions.getFirst().getStatus()).isEqualTo(WorkActionStatus.OPEN);
        assertThat(actions.getFirst().getMembership().getId()).isEqualTo(authorMembership.getId());
        assertThat(events(article, EventType.ACTION_CREATED)).hasSize(1);
    }

    @Test
    void requestsWithoutValidSignatureAreRejected() throws Exception {
        Article article = createArticle("Unsigned");
        EngineTask draft = activeTask(article);
        engineClient.complete(draft.id(), Map.of());
        String eventId = newEventId();
        String body = webhookBody(eventId, "complete", article, draft.id());

        assertThat(postWebhook(body, null, eventId).statusCode()).isEqualTo(401);
        assertThat(postWebhook(body, "sha256=" + "0".repeat(64), eventId).statusCode()).isEqualTo(401);
        assertThat(postWebhook(body, "sha256=zz", eventId).statusCode()).isEqualTo(401);

        assertThat(reload(article).getState()).isEqualTo(ArticleState.DRAFT);
        assertThat(processed(eventId)).isZero();
    }

    @Test
    void completeEventMovesArticleToReviewPool() throws Exception {
        Article article = createArticle("To review");
        EngineTask draft = activeTask(article);
        engineClient.complete(draft.id(), Map.of());
        completeWave1(article);
        String eventId = newEventId();

        assertThat(postSignedWebhook(webhookBody(eventId, "complete", article, draft.id()), eventId).statusCode())
                .isEqualTo(204);

        Article reloaded = reload(article);
        assertThat(reloaded.getState()).isEqualTo(ArticleState.REVIEW);
        assertThat(reloaded.getCurrentAssignee()).isNull();
        List<WorkAction> actions = actions(article);
        assertThat(actions).extracting(WorkAction::getActionType, WorkAction::getStatus).containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple(WorkActionType.SELF_CHECK, WorkActionStatus.DONE),
                org.assertj.core.groups.Tuple.tuple(WorkActionType.REVIEW, WorkActionStatus.OPEN));
        assertThat(actions).filteredOn(a -> a.getActionType() == WorkActionType.REVIEW)
                .allSatisfy(a -> assertThat(a.getMembership()).isNull());
        assertThat(events(article, EventType.STATE_CHANGED)).hasSize(1);
        assertThat(events(article, EventType.ACTION_CREATED)).hasSize(2);
        assertThat(processed(eventId)).isEqualTo(1);
    }

    @Test
    void repeatedEventIsAcknowledgedAndProcessedOnce() throws Exception {
        Article article = createArticle("Repeat");
        EngineTask draft = activeTask(article);
        engineClient.complete(draft.id(), Map.of());
        completeWave1(article);
        String eventId = newEventId();
        String body = webhookBody(eventId, "complete", article, draft.id());

        assertThat(postSignedWebhook(body, eventId).statusCode()).isEqualTo(204);
        assertThat(postSignedWebhook(body, eventId).statusCode()).isEqualTo(204);

        assertThat(processed(eventId)).isEqualTo(1);
        assertThat(events(article, EventType.ACTION_CREATED)).hasSize(2);
        assertThat(events(article, EventType.STATE_CHANGED)).hasSize(1);
    }

    @Test
    void assignmentEventSetsReviewAssignee() throws Exception {
        Article article = createArticle("Claimed");
        engineClient.complete(activeTask(article).id(), Map.of());
        completeWave1(article);
        EngineTask review = activeTask(article);
        engineClient.claim(review.id(), editorMembership.getId().toString());
        String eventId = newEventId();

        assertThat(postSignedWebhook(webhookBody(eventId, "assignment", article, review.id()), eventId).statusCode())
                .isEqualTo(204);

        assertThat(reload(article).getCurrentAssignee().getId()).isEqualTo(editorMembership.getId());
        assertThat(actions(article)).filteredOn(a -> a.getActionType() == WorkActionType.REVIEW)
                .singleElement()
                .satisfies(a -> assertThat(a.getMembership().getId()).isEqualTo(editorMembership.getId()));
    }

    @Test
    void staleEventIsResolvedFromEngineState() throws Exception {
        Article article = createArticle("Out of order");
        engineClient.complete(activeTask(article).id(), Map.of());
        completeWave1(article);
        EngineTask review = activeTask(article);
        engineClient.claim(review.id(), editorMembership.getId().toString());
        engineClient.complete(review.id(), Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION, "closeMeaning"));
        completeWave2(article);
        String eventId = newEventId();

        assertThat(postSignedWebhook(webhookBody(eventId, "create", article, review.id()), eventId).statusCode())
                .isEqualTo(204);

        assertThat(reload(article).getState()).isEqualTo(ArticleState.MEANING_CLOSED);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_VERIFY).taskDefinitionKey())
                .isEqualTo(ArticleCycleProcess.TASK_VERIFY);
        assertThat(engineClient.getProcessInstance(reload(article).getProcessInstanceId())).isPresent();
    }

    @Test
    void reviewRejectProjectsRejectedEndState() {
        Article article = createArticle("Reject");
        engineClient.complete(activeTask(article).id(), Map.of());
        completeWave1(article);
        EngineTask review = activeTask(article);
        engineClient.complete(review.id(), Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION, "reject"));

        taskProjection.reconcileArticle(article.getId());

        assertThat(reload(article).getState()).isEqualTo(ArticleState.REJECTED);
        assertThat(actions(article)).extracting(WorkAction::getStatus).containsOnly(WorkActionStatus.DONE);
        EngineHistoricProcessInstance history =
                engineClient.getHistoricProcessInstance(reload(article).getProcessInstanceId()).orElseThrow();
        assertThat(history.finished()).isTrue();
        assertThat(history.endActivityId()).isEqualTo(ArticleCycleProcess.END_REJECTED);
    }

    @Test
    void eventOfUnknownProcessIsAcknowledged() throws Exception {
        String eventId = newEventId();
        String body = """
                {"eventId":"%s","eventType":"create","taskId":"t-x","processInstanceId":"p-unknown",
                "businessKey":"not-an-article","tenantId":"%s"}
                """.formatted(eventId, tenant());

        assertThat(postSignedWebhook(body, eventId).statusCode()).isEqualTo(204);
        assertThat(processed(eventId)).isEqualTo(1);
    }

    @Test
    void signedButUnusableBodyIsBadRequest() throws Exception {
        assertThat(postSignedWebhook("not json", null).statusCode()).isEqualTo(400);
        assertThat(postSignedWebhook("{\"eventType\":\"create\"}", null).statusCode()).isEqualTo(400);
        String eventId = newEventId();
        assertThat(postSignedWebhook("{\"eventId\":\"" + eventId + "\"}", newEventId()).statusCode())
                .isEqualTo(400);
    }

    private List<Event> events(Article article, EventType type) {
        return dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                .parameter("id", article.getId())
                .parameter("type", type.getId())
                .list();
    }

    private long processed(String eventId) {
        return dataManager.load(EngineWebhookEvent.class)
                .query("select e from editlab_EngineWebhookEvent e where e.eventId = :eventId")
                .parameter("eventId", eventId)
                .list()
                .size();
    }
}