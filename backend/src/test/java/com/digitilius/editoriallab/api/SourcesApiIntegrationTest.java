// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SourcesApiIntegrationTest extends FindingsApiIntegrationTest {

    private final HttpClient http = HttpClient.newHttpClient();

    @AfterEach
    @Override
    protected void tearDown() {
        articleIds.forEach(this::removeSourceDocuments);
        super.tearDown();
    }

    @Test
    void happyPathValidatesAgainstOpenApi() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Sources happy");
        String path = sourcesPath(articleId);

        HttpResponse<String> created = postNote(token, articleId, "My note", "Note body");
        assertThat(created.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(path, created);
        JsonNode createdBody = objectMapper.readTree(created.body());
        UUID sourceId = UUID.fromString(createdBody.path("id").asString());
        assertThat(createdBody.path("kind").asString()).isEqualTo("note");
        assertThat(createdBody.path("title").asString()).isEqualTo("My note");
        assertThat(createdBody.path("addedBy").path("membershipId").asString()).isNotBlank();

        HttpResponse<String> listed = client.get("/api/v1" + path, token);
        assertThat(listed.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, listed);
        JsonNode list = objectMapper.readTree(listed.body());
        assertThat(list).hasSize(1);
        assertThat(list.get(0).path("id").asString()).isEqualTo(sourceId.toString());

        HttpResponse<String> deleted = client.delete("/api/v1/sources/" + sourceId, token);
        assertThat(deleted.statusCode()).isEqualTo(204);

        HttpResponse<String> empty = client.get("/api/v1" + path, token);
        assertThat(empty.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(empty.body())).isEmpty();
    }

    @Test
    void transcriptWithLongTextIsAccepted() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Transcript");
        String text = "x".repeat(10_000);
        HttpResponse<String> response = client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"transcript\",\"title\":\"Interview\",\"text\":" + objectMapper.writeValueAsString(text)
                        + "}");
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(objectMapper.readTree(response.body()).path("kind").asString()).isEqualTo("transcript");
    }

    @Test
    void textPreviewIsFirstTwoHundredCharactersWithoutEllipsis() throws Exception {
        String text = "a".repeat(250);
        String expected = text.substring(0, 200);
        assertThat(expected).hasSize(200);

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Preview");
        HttpResponse<String> response = client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"note\",\"title\":\"Long\",\"text\":" + objectMapper.writeValueAsString(text) + "}");
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(objectMapper.readTree(response.body()).path("textPreview").asString()).isEqualTo(expected);
    }

    @Test
    void titleIsDerivedFromFirstLine() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Title derive");
        HttpResponse<String> response = client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"note\",\"text\":\"Line one\\nLine two\"}");
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(objectMapper.readTree(response.body()).path("title").asString()).isEqualTo("Line one");
    }

    @Test
    void validationRejectsBlankTextLongTitleAndOversizedText() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Validation");

        HttpResponse<String> blankText = client.postJson(
                "/api/v1" + sourcesPath(articleId), token, "{\"kind\":\"note\",\"title\":\"T\",\"text\":\"   \"}");
        assertThat(blankText.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(blankText).path("code").asString()).isEqualTo("VALIDATION");

        String longTitle = "t".repeat(256);
        HttpResponse<String> titleTooLong = client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"note\",\"title\":" + objectMapper.writeValueAsString(longTitle)
                        + ",\"text\":\"ok\"}");
        assertThat(titleTooLong.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(titleTooLong).path("detail").asString()).contains("title");

        String huge = "h".repeat(512_000 + 1);
        HttpResponse<String> textTooLong = client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"note\",\"title\":\"ok\",\"text\":" + objectMapper.writeValueAsString(huge) + "}");
        assertThat(textTooLong.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(textTooLong).path("detail").asString()).contains("text");
    }

    @Test
    void urlKindIsRejected() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "URL kind");
        HttpResponse<String> response = client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"url\",\"url\":\"https://example.com\"}");
        assertThat(response.statusCode()).isEqualTo(400);
        JsonNode problem = client.readProblem(response);
        assertThat(problem.path("code").asString()).isEqualTo("VALIDATION");
        assertThat(problem.path("detail").asString()).containsIgnoringCase("URL sources are not supported");
    }

    @Test
    void multipartUploadReturnsValidationProblem() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Multipart");
        HttpResponse<String> response = postMultipart(token, articleId);
        assertThat(response.statusCode()).isEqualTo(400);
        JsonNode problem = client.readProblem(response);
        assertThat(problem.path("code").asString()).isEqualTo("VALIDATION");
        assertThat(problem.path("detail").asString()).isEqualTo("File sources are not supported yet");
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .contains("application/problem+json");
    }

    @Test
    void authorCannotSeePeerArticleSources() throws Exception {
        String tokenA = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(tokenA, "Peer sources");
        String tokenB = client.obtainAccessToken(authorB.getUsername(), PASSWORD);

        assertThat(client.get("/api/v1" + sourcesPath(articleId), tokenB).statusCode()).isEqualTo(404);
        assertThat(client.postJson(
                "/api/v1" + sourcesPath(articleId),
                tokenB,
                "{\"kind\":\"note\",\"title\":\"x\",\"text\":\"y\"}").statusCode()).isEqualTo(404);
    }

    @Test
    void crossOfficeArticleReturns404() throws Exception {
        String otherToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        UUID otherArticle = createArticleInOffice(otherToken, otherOffice, "Other sources");
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        assertThat(client.get("/api/v1" + sourcesPath(otherArticle), token).statusCode()).isEqualTo(404);
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        UUID articleId = UUID.randomUUID();
        HttpResponse<String> response = client.get("/api/v1" + sourcesPath(articleId), null);
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void deleteUnknownSourceReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        HttpResponse<String> response = client.delete("/api/v1/sources/" + UUID.randomUUID(), token);
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(client.readProblem(response).path("detail").asString()).isEqualTo("Source not found");
    }

    @Test
    void addAndDeleteEmitArticleChangedWithSourcesField() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Events");
        Membership posterMembership = memberships.stream()
                .filter(m -> m.getUser() != null && authorA.getId().equals(m.getUser().getId()))
                .findFirst()
                .orElseThrow();

        HttpResponse<String> created = postNote(token, articleId, "E", "body");
        assertThat(created.statusCode()).isEqualTo(201);
        Event afterAdd = latestArticleChanged(articleId);
        assertThat(afterAdd.getActor().getId()).isEqualTo(posterMembership.getId());
        assertThat(fieldsContainSources(afterAdd)).isTrue();

        UUID sourceId = UUID.fromString(objectMapper.readTree(created.body()).path("id").asString());
        HttpResponse<String> deleted = client.delete("/api/v1/sources/" + sourceId, token);
        assertThat(deleted.statusCode()).isEqualTo(204);
        Event afterDelete = latestArticleChanged(articleId);
        assertThat(afterDelete.getActor().getId()).isEqualTo(posterMembership.getId());
        assertThat(fieldsContainSources(afterDelete)).isTrue();
    }

    private HttpResponse<String> postNote(String token, UUID articleId, String title, String text) throws Exception {
        return client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"note\",\"title\":" + objectMapper.writeValueAsString(title)
                        + ",\"text\":" + objectMapper.writeValueAsString(text) + "}");
    }

    private HttpResponse<String> postMultipart(String token, UUID articleId) throws Exception {
        String boundary = "----source" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writePart(body, boundary, "file", "dummy.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(local("/api/v1" + sourcesPath(articleId)))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI local(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static void writePart(ByteArrayOutputStream body, String boundary, String name, String fileName,
                                  String contentType, byte[] content) throws Exception {
        StringBuilder head = new StringBuilder("--").append(boundary).append("\r\n")
                .append("Content-Disposition: form-data; name=\"").append(name).append('"');
        if (fileName != null) {
            head.append("; filename=\"").append(fileName).append('"');
        }
        head.append("\r\n");
        if (contentType != null) {
            head.append("Content-Type: ").append(contentType).append("\r\n");
        }
        head.append("\r\n");
        body.write(head.toString().getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write("\r\n".getBytes(StandardCharsets.UTF_8));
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

    private void removeSourceDocuments(UUID articleId) {
        dataManager.load(SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(source -> dataManager.save(new SaveContext()
                        .removing(source)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    private boolean fieldsContainSources(Event event) throws Exception {
        JsonNode fields = objectMapper.readTree(event.getPayload()).path("fields");
        if (!fields.isArray()) {
            return false;
        }
        for (JsonNode field : fields) {
            if ("sources".equals(field.asString())) {
                return true;
            }
        }
        return false;
    }

    private static String sourcesPath(UUID articleId) {
        return "/articles/" + articleId + "/sources";
    }
}