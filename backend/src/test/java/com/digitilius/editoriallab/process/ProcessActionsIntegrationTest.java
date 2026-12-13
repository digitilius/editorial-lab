// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.TextVersion;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The action panel and its actions over the public API against the real engine.
 */
class ProcessActionsIntegrationTest extends AbstractEngineIntegrationTest {

    @Autowired
    ObjectMapper objectMapper;

    PkceTestClient client;

    @BeforeEach
    void setUpClient() {
        client = new PkceTestClient(port, objectMapper);
    }

    @Test
    void authorSubmitsAndEditorClosesMeaning() throws Exception {
        Article article = createArticle("Full cycle");
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editor.getUsername(), PASSWORD);

        HttpResponse<String> draftPanel = client.get(panelPath(article), authorToken);
        OpenApiResponseValidator.assertValidGet(contract(panelPath(article)), draftPanel);
        JsonNode draft = json(draftPanel);
        assertThat(draft.get("state").asString()).isEqualTo("draft");
        assertThat(draft.get("currentAction").asString()).isEqualTo("self_check");
        assertThat(button(draft, "submit").get("enabled").asBoolean()).isTrue();

        HttpResponse<String> submitted = client.postJson(actionPath(article, "submit"), authorToken, "{\"comment\":\"ready\"}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "submit")), submitted);
        assertThat(submitted.statusCode()).isEqualTo(200);
        JsonNode review = json(submitted);
        assertThat(review.get("state").asString()).isEqualTo("review");
        assertThat(review.get("currentAction").asString()).isEqualTo("review");
        assertThat(button(review, "close-meaning").get("enabled").asBoolean()).isFalse();
        assertThat(versions(article)).hasSize(1);

        JsonNode editorPanel = json(client.get(panelPath(article), editorToken));
        assertThat(button(editorPanel, "close-meaning").get("enabled").asBoolean()).isTrue();
        assertThat(button(editorPanel, "return").get("enabled").asBoolean()).isTrue();

        HttpResponse<String> closed = client.postJson(actionPath(article, "close-meaning"), editorToken, "{}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "close-meaning")), closed);
        assertThat(closed.statusCode()).isEqualTo(200);
        JsonNode done = json(closed);
        assertThat(done.get("state").asString()).isEqualTo("meaningClosed");
        assertThat(done.get("buttons")).isEmpty();

        assertThat(reload(article).getState()).isEqualTo(ArticleState.MEANING_CLOSED);
        assertThat(actions(article)).extracting(WorkAction::getStatus).containsOnly(WorkActionStatus.DONE);
        assertThat(engineClient.getProcessInstance(reload(article).getProcessInstanceId())).isEmpty();
    }

    @Test
    void secondEditorGetsConflictWhenReviewIsTaken() throws Exception {
        Article article = createArticle("Taken");
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        String secondToken = client.obtainAccessToken(secondEditor.getUsername(), PASSWORD);
        assertThat(client.postJson(actionPath(article, "submit"), authorToken, "{}").statusCode()).isEqualTo(200);
        // The first editor takes the task (for example in another tab, at the same moment).
        engineClient.claim(activeTask(article).id(), editorMembership.getId().toString());

        HttpResponse<String> conflict = client.postJson(actionPath(article, "close-meaning"), secondToken, "{}");

        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "close-meaning")), conflict);
        assertThat(conflict.statusCode()).isEqualTo(409);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.REVIEW);
        assertThat(activeTask(article).taskDefinitionKey()).isEqualTo(FirstSliceProcess.TASK_REVIEW);
    }

    @Test
    void editorReturnsTextToAuthor() throws Exception {
        Article article = createArticle("Return");
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editor.getUsername(), PASSWORD);
        client.postJson(actionPath(article, "submit"), authorToken, "{}");

        HttpResponse<String> returned = client.postJson(actionPath(article, "return"), editorToken, "{\"comment\":\"rework\"}");

        assertThat(returned.statusCode()).isEqualTo(200);
        assertThat(json(returned).get("state").asString()).isEqualTo("draft");
        Article reloaded = reload(article);
        assertThat(reloaded.getState()).isEqualTo(ArticleState.DRAFT);
        assertThat(reloaded.getCurrentAssignee().getId()).isEqualTo(authorMembership.getId());
        List<WorkAction> open = actions(article).stream().filter(a -> a.getStatus() == WorkActionStatus.OPEN).toList();
        assertThat(open).singleElement().satisfies(a -> {
            assertThat(a.getActionType()).isEqualTo(WorkActionType.SELF_CHECK);
            assertThat(a.getMembership().getId()).isEqualTo(authorMembership.getId());
        });
        assertThat(button(json(client.get(panelPath(article), authorToken)), "submit").get("enabled").asBoolean()).isTrue();
    }

    @Test
    void actionsOutsideTheCurrentStepOrRoleAreRefused() throws Exception {
        Article article = createArticle("Refused");
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editor.getUsername(), PASSWORD);

        HttpResponse<String> wrongStep = client.postJson(actionPath(article, "close-meaning"), editorToken, "{}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "close-meaning")), wrongStep);
        assertThat(wrongStep.statusCode()).isEqualTo(409);

        HttpResponse<String> notAssignee = client.postJson(actionPath(article, "submit"), editorToken, "{}");
        assertThat(notAssignee.statusCode()).isEqualTo(409);
        assertThat(client.readProblem(notAssignee).get("code").asString()).isEqualTo("NOT_ASSIGNEE");

        HttpResponse<String> notInSlice = client.postJson(actionPath(article, "publish"), authorToken, "{}");
        assertThat(notInSlice.statusCode()).isEqualTo(409);

        client.postJson(actionPath(article, "submit"), authorToken, "{}");
        HttpResponse<String> authorReview = client.postJson(actionPath(article, "close-meaning"), authorToken, "{}");
        OpenApiResponseValidator.assertValidPost(contract(actionPath(article, "close-meaning")), authorReview);
        assertThat(authorReview.statusCode()).isEqualTo(403);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.REVIEW);
    }

    private List<TextVersion> versions(Article article) {
        return dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :id")
                .parameter("id", article.getId())
                .list();
    }

    private JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return objectMapper.readTree(response.body());
    }

    private static JsonNode button(JsonNode panel, String action) {
        for (JsonNode button : panel.get("buttons")) {
            if (action.equals(button.get("action").asString())) {
                return button;
            }
        }
        throw new AssertionError("No button " + action + " in " + panel);
    }

    /** The contract paths are relative to the server URL {@code /api/v1}. */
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
