// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OutlineApiIntegrationTest extends FindingsApiIntegrationTest {

    @Test
    void emptyGetAndPutValidateAgainstOpenApi() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Outline happy");
        String path = outlinePath(articleId);

        HttpResponse<String> getEmpty = client.get("/api/v1" + path, token);
        assertThat(getEmpty.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, getEmpty);
        JsonNode emptyBody = objectMapper.readTree(getEmpty.body());
        assertThat(emptyBody.path("revision").asInt()).isZero();
        assertThat(emptyBody.path("items")).isEmpty();

        String putBody = """
                {"revision":0,"thesis":"Main idea","items":[{"text":"Intro","children":[]}]}
                """;
        HttpResponse<String> put = client.putJson("/api/v1" + path, token, putBody);
        assertThat(put.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPut(path, put);
        JsonNode saved = objectMapper.readTree(put.body());
        assertThat(saved.path("revision").asInt()).isEqualTo(1);
        assertThat(saved.path("thesis").asString()).isEqualTo("Main idea");
        assertThat(saved.path("items")).hasSize(1);
        assertThat(saved.path("items").get(0).path("sourceRefs").isMissingNode());

        HttpResponse<String> getAfter = client.get("/api/v1" + path, token);
        assertThat(getAfter.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, getAfter);
        assertThat(objectMapper.readTree(getAfter.body()).path("revision").asInt()).isEqualTo(1);
    }

    @Test
    void staleRevisionReturns409() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Stale outline");
        String path = outlinePath(articleId);

        String putBody = """
                {"revision":0,"items":[{"text":"One","children":[]}]}
                """;
        assertThat(client.putJson("/api/v1" + path, token, putBody).statusCode()).isEqualTo(200);

        HttpResponse<String> stale = client.putJson("/api/v1" + path, token, putBody);
        assertThat(stale.statusCode()).isEqualTo(409);
        assertThat(client.readProblem(stale).path("code").asString()).isEqualTo("STALE_REVISION");
    }

    @Test
    void missingRevisionReturns400() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "No revision");
        String path = outlinePath(articleId);

        HttpResponse<String> response = client.putJson(
                "/api/v1" + path,
                token,
                "{\"items\":[{\"text\":\"x\",\"children\":[]}]}");
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("VALIDATION");
        assertThat(client.readProblem(response).path("detail").asString()).contains("revision");
    }

    @Test
    void validationRejectsBlankTextDuplicateIdAndDeepTree() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Validation");
        String path = outlinePath(articleId);

        HttpResponse<String> blank = client.putJson(
                "/api/v1" + path,
                token,
                "{\"revision\":0,\"items\":[{\"text\":\"   \",\"children\":[]}]}");
        assertThat(blank.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(blank).path("code").asString()).isEqualTo("VALIDATION");

        HttpResponse<String> dup = client.putJson(
                "/api/v1" + path,
                token,
                "{\"revision\":0,\"items\":["
                        + "{\"id\":\"same\",\"text\":\"a\",\"children\":[]},"
                        + "{\"id\":\"same\",\"text\":\"b\",\"children\":[]}"
                        + "]}");
        assertThat(dup.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(dup).path("code").asString()).isEqualTo("VALIDATION");

        String deepTree = deepOutlineJson(0, 6);
        HttpResponse<String> deep = client.putJson("/api/v1" + path, token, deepTree);
        assertThat(deep.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(deep).path("code").asString()).isEqualTo("VALIDATION");
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        HttpResponse<String> response = client.get("/api/v1" + outlinePath(UUID.randomUUID()), null);
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void authorCannotSeePeerOutline() throws Exception {
        String tokenA = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(tokenA, "Peer outline");
        String tokenB = client.obtainAccessToken(authorB.getUsername(), PASSWORD);

        assertThat(client.get("/api/v1" + outlinePath(articleId), tokenB).statusCode()).isEqualTo(404);
        assertThat(client.putJson(
                "/api/v1" + outlinePath(articleId),
                tokenB,
                "{\"revision\":0,\"items\":[{\"text\":\"x\",\"children\":[]}]}").statusCode()).isEqualTo(404);
    }

    @Test
    void crossOfficeArticleReturns404() throws Exception {
        String otherToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        UUID otherArticle = createArticleInOffice(otherToken, otherOffice, "Other outline");
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        assertThat(client.get("/api/v1" + outlinePath(otherArticle), token).statusCode()).isEqualTo(404);
    }

    @Test
    void putEmitsArticleChangedWithOutlineField() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Outline event");
        Membership posterMembership = memberships.stream()
                .filter(m -> m.getUser() != null && authorA.getId().equals(m.getUser().getId()))
                .findFirst()
                .orElseThrow();

        String path = outlinePath(articleId);
        HttpResponse<String> put = client.putJson(
                "/api/v1" + path,
                token,
                "{\"revision\":0,\"items\":[{\"text\":\"Event\",\"children\":[]}]}");
        assertThat(put.statusCode()).isEqualTo(200);

        Event event = latestArticleChanged(articleId);
        assertThat(event.getActor().getId()).isEqualTo(posterMembership.getId());
        assertThat(fieldsContainOutline(event)).isTrue();
    }

    @Test
    void sourceRefsAreHiddenInApiButSurvivePutWithSameIds() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Refs");
        UUID sourceId = UUID.randomUUID();
        seedOutlineWithSourceRefs(articleId, sourceId);

        String path = outlinePath(articleId);
        HttpResponse<String> get = client.get("/api/v1" + path, token);
        assertThat(get.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, get);
        assertThat(objectMapper.readTree(get.body()).path("items").get(0).path("sourceRefs").isMissingNode()).isTrue();

        HttpResponse<String> put = client.putJson(
                "/api/v1" + path,
                token,
                "{\"revision\":1,\"items\":[{\"id\":\"seed-id\",\"text\":\"Updated\",\"children\":[]}]}");
        assertThat(put.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPut(path, put);

        Article article = dataManager.load(Article.class).id(articleId).one();
        JsonNode stored = objectMapper.readTree(article.getOutline());
        assertThat(stored.path("items").get(0).path("sourceRefs").get(0).asString())
                .isEqualTo(sourceId.toString());
        assertThat(stored.path("items").get(0).path("text").asString()).isEqualTo("Updated");
    }

    private void seedOutlineWithSourceRefs(UUID articleId, UUID sourceId) {
        Article article = dataManager.load(Article.class).id(articleId).one();
        article.setOutline("""
                {"revision":1,"items":[{"id":"seed-id","text":"Seeded","sourceRefs":["%s"],"children":[]}]}
                """.formatted(sourceId));
        dataManager.save(new SaveContext()
                .saving(article)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    private String deepOutlineJson(int revision, int depth) throws Exception {
        JsonNode node = nestedItem(depth);
        return objectMapper.createObjectNode()
                .put("revision", revision)
                .set("items", objectMapper.createArrayNode().add(node))
                .toString();
    }

    private JsonNode nestedItem(int depth) {
        ArrayNode children = objectMapper.createArrayNode();
        if (depth > 1) {
            children.add(nestedItem(depth - 1));
        }
        return objectMapper.createObjectNode()
                .put("text", "level-" + depth)
                .set("children", children);
    }

    private Event latestArticleChanged(UUID articleId) {
        return dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :articleId and e.type = :type "
                        + "order by e.at desc, e.id desc")
                .parameter("articleId", articleId)
                .parameter("type", EventType.ARTICLE_CHANGED.getId())
                .maxResults(1)
                .fetchPlan(fetch -> fetch.addFetchPlan(FetchPlan.BASE).add("actor"))
                .one();
    }

    private boolean fieldsContainOutline(Event event) throws Exception {
        JsonNode fields = objectMapper.readTree(event.getPayload()).path("fields");
        if (!fields.isArray()) {
            return false;
        }
        for (JsonNode field : fields) {
            if ("outline".equals(field.asString())) {
                return true;
            }
        }
        return false;
    }

    private static String outlinePath(UUID articleId) {
        return "/articles/" + articleId + "/outline";
    }
}