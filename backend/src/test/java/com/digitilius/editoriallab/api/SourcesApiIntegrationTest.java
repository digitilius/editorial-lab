// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.files.ContentStorage;
import com.digitilius.editoriallab.sources.url.UrlFetchTestSupport;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jmix.core.FetchPlan;
import io.jmix.core.FileRef;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(UrlFetchTestSupport.class)
class SourcesApiIntegrationTest extends FindingsApiIntegrationTest {

    private final HttpClient http = HttpClient.newHttpClient();

    @Autowired
    ContentStorage contentStorage;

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
                "{\"kind\":\"transcript\",\"title\":\"Interview\",\"text\":"
                        + objectMapper.writeValueAsString(text) + "}");
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(objectMapper.readTree(response.body()).path("kind").asString()).isEqualTo("transcript");
    }

    @Test
    void listSourcesReturnsFullTextAndTruncatedTextPreview() throws Exception {
        String text = "z".repeat(250);
        String expectedPreview = text.substring(0, 200);

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Full text");
        HttpResponse<String> created = client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"note\",\"title\":\"Long\",\"text\":" + objectMapper.writeValueAsString(text) + "}");
        assertThat(created.statusCode()).isEqualTo(201);

        HttpResponse<String> listed = client.get("/api/v1" + sourcesPath(articleId), token);
        assertThat(listed.statusCode()).isEqualTo(200);
        JsonNode item = objectMapper.readTree(listed.body()).get(0);
        assertThat(item.path("text").asString()).hasSize(250);
        assertThat(item.path("textPreview").asString()).isEqualTo(expectedPreview);
        assertThat(item.path("textPreview").asString()).hasSize(200);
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
                "{\"kind\":\"note\",\"title\":" + objectMapper.writeValueAsString(longTitle) + ",\"text\":\"ok\"}");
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
    void urlKindFetchesAndValidatesAgainstOpenApi() throws Exception {
        HttpServer server = startUrlFixtureServer("/ok", exchange -> htmlFixture(exchange, "Fetched page", "Snippet text"));
        try {
            String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
            UUID articleId = createArticleViaApi(token, "URL kind");
            String path = sourcesPath(articleId);
            String url = testSourceUrl(server, "/ok");
            HttpResponse<String> response = client.postJson(
                    "/api/v1" + path,
                    token,
                    "{\"kind\":\"url\",\"url\":" + objectMapper.writeValueAsString(url) + "}");
            assertThat(response.statusCode()).isEqualTo(201);
            OpenApiResponseValidator.assertValidPost(path, response);
            JsonNode body = objectMapper.readTree(response.body());
            assertThat(body.path("kind").asString()).isEqualTo("url");
            assertThat(body.path("url").asString()).isEqualTo(url);
            assertThat(body.path("textPreview").asString()).contains("Snippet text");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void urlKindFetchFailureStillCreatesSourceWithEmptyText() throws Exception {
        HttpServer server = startUrlFixtureServer("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        try {
            String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
            UUID articleId = createArticleViaApi(token, "URL fetch fail");
            String url = testSourceUrl(server, "/missing");
            HttpResponse<String> response = client.postJson(
                    "/api/v1" + sourcesPath(articleId),
                    token,
                    "{\"kind\":\"url\",\"url\":" + objectMapper.writeValueAsString(url) + "}");
            assertThat(response.statusCode()).isEqualTo(201);
            JsonNode body = objectMapper.readTree(response.body());
            assertThat(body.path("textPreview").isMissingNode() || body.path("textPreview").asString().isEmpty())
                    .isTrue();
            UUID sourceId = UUID.fromString(body.path("id").asString());
            SourceDocument stored = dataManager.load(SourceDocument.class).id(sourceId).one();
            assertThat(stored.getText()).isEmpty();
            assertThat(stored.getKind()).isEqualTo(SourceDocumentKind.URL);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void urlKindValidationErrors() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "URL validation");
        String path = "/api/v1" + sourcesPath(articleId);

        HttpResponse<String> missing = client.postJson(path, token, "{\"kind\":\"url\"}");
        assertThat(missing.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(missing).path("code").asString()).isEqualTo("VALIDATION");

        HttpResponse<String> ftp = client.postJson(
                path, token, "{\"kind\":\"url\",\"url\":\"ftp://example.com/doc\"}");
        assertThat(ftp.statusCode()).isEqualTo(400);

        HttpResponse<String> userinfo = client.postJson(
                path, token, "{\"kind\":\"url\",\"url\":\"https://user@example.com/x\"}");
        assertThat(userinfo.statusCode()).isEqualTo(400);

        String tooLong = "https://example.com/" + "z".repeat(2040);
        HttpResponse<String> longUrl = client.postJson(
                path, token, "{\"kind\":\"url\",\"url\":" + objectMapper.writeValueAsString(tooLong) + "}");
        assertThat(longUrl.statusCode()).isEqualTo(400);

        HttpResponse<String> script = client.postJson(
                path, token, "{\"kind\":\"url\",\"url\":\"javascript:alert(1)\"}");
        assertThat(script.statusCode()).isEqualTo(400);
    }

    @Test
    void malformedJsonBodyReturnsValidationProblem() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Bad JSON");
        HttpResponse<String> response = client.postJson(
                "/api/v1" + sourcesPath(articleId), token, "{not-json");
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).path("detail").asString())
                .isEqualTo("Request body is not valid JSON");
    }

    @Test
    void multipartTxtUploadValidatesAgainstOpenApi() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "File source");
        String path = sourcesPath(articleId);
        byte[] bytes = "Meeting notes line one".getBytes(StandardCharsets.UTF_8);
        HttpResponse<String> response = postMultipart(token, articleId, "notes.txt", "text/plain", bytes, null);
        assertThat(response.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(path, response);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.path("kind").asString()).isEqualTo("file");
        assertThat(body.path("title").asString()).isEqualTo("notes");
        assertThat(body.path("textPreview").asString()).contains("Meeting notes");
        assertThat(body.path("fileUrl").asString()).isNotBlank();
    }

    @Test
    void multipartDecodesWindows1251Txt() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "1251");
        Charset charset = Charset.forName("windows-1251");
        byte[] bytes = "Кириллица".getBytes(charset);
        HttpResponse<String> response = postMultipart(token, articleId, "cyrillic.txt", "text/plain", bytes, null);
        assertThat(response.statusCode()).isEqualTo(201);
        UUID sourceId = UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
        SourceDocument stored = dataManager.load(SourceDocument.class).id(sourceId).one();
        assertThat(stored.getText()).isEqualTo("Кириллица");
    }

    @Test
    void multipartAcceptsMarkdownFile() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "MD");
        byte[] bytes = "# Heading\n\nBody".getBytes(StandardCharsets.UTF_8);
        HttpResponse<String> response = postMultipart(token, articleId, "readme.md", "text/markdown", bytes, null);
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(objectMapper.readTree(response.body()).path("textPreview").asString()).contains("# Heading");
    }

    @Test
    void multipartAcceptsDocxFixture() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "DOCX");
        byte[] docx;
        try (InputStream stream = getClass().getResourceAsStream("/fixtures/report.docx")) {
            assertThat(stream).isNotNull();
            docx = stream.readAllBytes();
        }
        HttpResponse<String> response =
                postMultipart(token, articleId, "report.docx", "application/octet-stream", docx, null);
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(objectMapper.readTree(response.body()).path("textPreview").asString()).isNotBlank();
        assertThat(objectMapper.readTree(response.body()).path("title").asString()).isEqualTo("report");
    }

    @Test
    void multipartRejectsPdf() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "PDF");
        HttpResponse<String> response =
                postMultipart(token, articleId, "paper.pdf", "application/pdf", "%PDF-".getBytes(StandardCharsets.UTF_8), null);
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).path("detail").asString())
                .isEqualTo("PDF sources are not supported yet");
    }

    @Test
    void multipartRejectsUnsupportedExtension() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "ZIP");
        HttpResponse<String> response =
                postMultipart(token, articleId, "archive.zip", "application/zip", new byte[] {1, 2, 3}, null);
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).path("detail").asString()).isEqualTo("Unsupported file type");
    }

    @Test
    void multipartRejectsEmptyFile() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Empty file");
        HttpResponse<String> response =
                postMultipart(token, articleId, "empty.txt", "text/plain", new byte[0], null);
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).path("detail").asString()).isEqualTo("file has no extractable text");
    }

    @Test
    void multipartRequiresFilePart() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "No file part");
        String boundary = "----source" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writePart(body, boundary, "title", null, null, "Only title".getBytes(StandardCharsets.UTF_8));
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(local("/api/v1" + sourcesPath(articleId)))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).path("detail").asString()).isEqualTo("file is required");
    }

    @Test
    void multipartHonorsTitleParameter() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Given title");
        HttpResponse<String> response = postMultipart(
                token, articleId, "ignored.txt", "text/plain", "text".getBytes(StandardCharsets.UTF_8), "Custom title");
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(objectMapper.readTree(response.body()).path("title").asString()).isEqualTo("Custom title");
    }

    @Test
    void fileUrlServesOriginalBytesWithoutBearer() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Download");
        byte[] bytes = "download me".getBytes(StandardCharsets.UTF_8);
        HttpResponse<String> created =
                postMultipart(token, articleId, "dl.txt", "text/plain", bytes, null);
        assertThat(created.statusCode()).isEqualTo(201);
        URI fileUrl = URI.create(objectMapper.readTree(created.body()).path("fileUrl").asString());
        HttpResponse<byte[]> served = getBytes(fileUrl);
        assertThat(served.statusCode()).isEqualTo(200);
        assertThat(served.body()).isEqualTo(bytes);
        assertThat(served.headers().firstValue("Content-Type"))
                .hasValueSatisfying(value -> assertThat(value.replace(" ", "")).isEqualTo("text/plain;charset=utf-8"));
    }

    @Test
    void deleteFileSourceRemovesRowAndInvalidatesSignedUrl() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Delete file");
        byte[] bytes = "to delete".getBytes(StandardCharsets.UTF_8);
        HttpResponse<String> created =
                postMultipart(token, articleId, "gone.txt", "text/plain", bytes, null);
        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode body = objectMapper.readTree(created.body());
        UUID sourceId = UUID.fromString(body.path("id").asString());
        URI fileUrl = URI.create(body.path("fileUrl").asString());
        FileRef fileRef = dataManager.load(SourceDocument.class).id(sourceId).one().getFile();

        HttpResponse<String> deleted = client.delete("/api/v1/sources/" + sourceId, token);
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(getBytes(fileUrl).statusCode()).isEqualTo(404);
        assertThat(dataManager.load(SourceDocument.class).id(sourceId).optional()).isEmpty();
        assertThatThrownBy(() -> {
            try (InputStream ignored = contentStorage.open(fileRef)) {
                // opened
            }
        }).isInstanceOf(Exception.class);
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

    private HttpResponse<byte[]> getBytes(URI url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(url).GET().build();
        return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<String> postNote(String token, UUID articleId, String title, String text) throws Exception {
        return client.postJson(
                "/api/v1" + sourcesPath(articleId),
                token,
                "{\"kind\":\"note\",\"title\":" + objectMapper.writeValueAsString(title)
                        + ",\"text\":" + objectMapper.writeValueAsString(text) + "}");
    }

    private HttpResponse<String> postMultipart(
            String token, UUID articleId, String fileName, String contentType, byte[] content, String title)
            throws Exception {
        String boundary = "----source" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        if (title != null) {
            writePart(body, boundary, "title", null, null, title.getBytes(StandardCharsets.UTF_8));
        }
        writePart(body, boundary, "file", fileName, contentType, content);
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
                .forEach(source -> {
                    FileRef file = source.getKind() == SourceDocumentKind.FILE ? source.getFile() : null;
                    dataManager.save(new SaveContext()
                            .removing(source)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
                    if (file != null) {
                        try {
                            contentStorage.delete(file);
                        } catch (RuntimeException ignored) {
                            // Best-effort cleanup in tests.
                        }
                    }
                });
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

    private static HttpServer startUrlFixtureServer(String contextPath, com.sun.net.httpserver.HttpHandler handler)
            throws IOException {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext(contextPath, handler);
        httpServer.start();
        return httpServer;
    }

    private static String testSourceUrl(HttpServer server, String path) {
        return "http://" + UrlFetchTestSupport.TEST_HOST + ":" + server.getAddress().getPort() + path;
    }

    private static void htmlFixture(HttpExchange exchange, String title, String articleText) throws IOException {
    String html = "<html><head><title>" + title + "</title></head><body><article><p>"
            + articleText + "</p></article></body></html>";
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
