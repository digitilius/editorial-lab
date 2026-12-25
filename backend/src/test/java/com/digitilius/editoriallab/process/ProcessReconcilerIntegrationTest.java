// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Polling reconciliation and {@code GET /actions} against the real engine.
 */
class ProcessReconcilerIntegrationTest extends AbstractEngineIntegrationTest {

    @Autowired
    ProcessReconciler processReconciler;

    @Autowired
    EngineProperties engineProperties;

    @Autowired
    ObjectMapper objectMapper;

    PkceTestClient client;

    @BeforeEach
    void setUpClient() {
        client = new PkceTestClient(port, objectMapper);
    }

    @Test
    void pollingStartsProcessForArticleWithoutOne() {
        Article article;
        engineProperties.setEnabled(false);
        try {
            // Created like an article from before step 1.7 (or while the engine was switched off).
            article = createArticle("Pre-1.7");
        } finally {
            engineProperties.setEnabled(true);
        }
        assertThat(reload(article).getProcessInstanceId()).isNull();

        processReconciler.reconcileAll();

        assertThat(reload(article).getProcessInstanceId()).isNotNull();
        assertThat(actions(article)).singleElement().satisfies(a -> {
            assertThat(a.getActionType()).isEqualTo(WorkActionType.SELF_CHECK);
            assertThat(a.getStatus()).isEqualTo(WorkActionStatus.OPEN);
        });
    }

    @Test
    void pollingCatchesUpLostWebhooks() {
        Article article = createArticle("Lost webhook");
        engineClient.complete(activeTask(article).id(), Map.of());
        completeWave1(article);
        EngineTask review = activeTask(article);
        engineClient.claim(review.id(), editorMembership.getId().toString());

        processReconciler.reconcileAll();

        Article reloaded = reload(article);
        assertThat(reloaded.getState()).isEqualTo(ArticleState.REVIEW);
        assertThat(reloaded.getCurrentAssignee().getId()).isEqualTo(editorMembership.getId());
        assertThat(actions(article)).filteredOn(a -> a.getStatus() == WorkActionStatus.OPEN)
                .singleElement()
                .satisfies(a -> assertThat(a.getMembership().getId()).isEqualTo(editorMembership.getId()));

        engineClient.complete(review.id(), Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION, "closeMeaning"));
        completeWave2(article);
        processReconciler.reconcileAll();

        assertThat(reload(article).getState()).isEqualTo(ArticleState.MEANING_CLOSED);
        assertThat(actions(article)).filteredOn(a -> a.getStatus() == WorkActionStatus.OPEN)
                .singleElement()
                .satisfies(a -> assertThat(a.getActionType()).isEqualTo(WorkActionType.CLOSE_MEANING));
    }

    @Test
    void myActionsFollowTheTask() throws Exception {
        Article article = createArticle("My actions");
        setDeadline(article, LocalDate.of(2030, 1, 10));
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editor.getUsername(), PASSWORD);
        String secondToken = client.obtainAccessToken(secondEditor.getUsername(), PASSWORD);

        HttpResponse<String> authorActions = client.get("/api/v1/actions", authorToken);
        OpenApiResponseValidator.assertValidGet("/actions", authorActions);
        assertThat(actionTypes(authorActions, article)).containsExactly("self_check");
        JsonNode first = json(authorActions).get(0);
        assertThat(first.get("deadline").asString()).isEqualTo("2030-01-10");
        assertThat(first.get("subjectType").asString()).isEqualTo("ARTICLE");
        assertThat(first.get("subjectTitle").asString()).isEqualTo("My actions");
        assertThat(actionTypes(client.get("/api/v1/actions", editorToken), article)).isEmpty();

        client.postJson("/api/v1/articles/" + article.getId() + "/actions/submit", authorToken, "{}");
        completeWave1(article);

        assertThat(actionTypes(client.get("/api/v1/actions", authorToken), article)).isEmpty();
        assertThat(actionTypes(client.get("/api/v1/actions", editorToken), article)).containsExactly("review");
        assertThat(actionTypes(client.get("/api/v1/actions", secondToken), article)).containsExactly("review");
        assertThat(actionTypes(client.get("/api/v1/actions?state=review&office=" + office.getId(), editorToken), article))
                .containsExactly("review");
        assertThat(actionTypes(client.get("/api/v1/actions?state=draft", editorToken), article)).isEmpty();
        assertThat(actionTypes(client.get("/api/v1/actions?deadlineBefore=2030-01-10", editorToken), article)).isEmpty();
        assertThat(actionTypes(client.get("/api/v1/actions?deadlineBefore=2030-01-11", editorToken), article))
                .containsExactly("review");

        // The first editor takes the review: it leaves the pool of the second editor.
        engineClient.claim(activeTask(article).id(), editorMembership.getId().toString());
        processReconciler.reconcileAll();
        assertThat(actionTypes(client.get("/api/v1/actions", editorToken), article)).containsExactly("review");
        assertThat(actionTypes(client.get("/api/v1/actions", secondToken), article)).isEmpty();

        HttpResponse<String> foreignOffice = client.get("/api/v1/actions?office=" + UUID.randomUUID(), editorToken);
        OpenApiResponseValidator.assertValidGet("/actions", foreignOffice);
        assertThat(foreignOffice.statusCode()).isEqualTo(403);

        client.postJson("/api/v1/articles/" + article.getId() + "/actions/close-meaning", editorToken, "{}");
        completeWave2(article);
        assertThat(actionTypes(client.get("/api/v1/actions", editorToken), article)).containsExactly("close_meaning");
    }

    private void setDeadline(Article article, LocalDate deadline) {
        Article loaded = reload(article);
        loaded.setDeadline(deadline);
        dataManager.save(loaded);
    }

    private JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return objectMapper.readTree(response.body());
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
}
