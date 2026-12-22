// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.FakeLlmStream;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.service.chat.ChatLlmExceptionMapper;
import com.digitilius.editoriallab.test_support.Await;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.SseTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

@Import(ChatApiFakes.class)
class ChatApiIntegrationTest extends FindingsApiIntegrationTest {

    @Autowired
    FakeLlmGateway fakeLlmGateway;

    @Autowired
    DataManager dataManager;

    @AfterEach
    @Override
    protected void tearDown() {
        articleIds.forEach(this::removeChatMessages);
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        super.tearDown();
        TestEventCleanup.deleteLeftoverOfficeMemberships(dataManager, offices);
        offices.forEach(office -> dataManager.load(com.digitilius.editoriallab.entity.EditorialOffice.class)
                .id(office.getId())
                .optional()
                .ifPresent(o -> dataManager.save(new SaveContext()
                        .removing(o)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
    }

    private void removeChatMessages(UUID articleId) {
        dataManager.load(ChatMessage.class)
                .query("select m from editlab_ChatMessage m where m.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(message -> dataManager.save(new SaveContext()
                        .removing(message)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    @Test
    void postChatStreamsDeltasAndMessage() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream(
                "chat",
                List.of("Hello", " ", "world"),
                FakeLlmStream.defaultCompletion("Hello world"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Chat happy");

        String path = "/articles/" + articleId + "/chat";
        try (SseTestClient sse = SseTestClient.connect(port, "/api/v1/events", token)) {
            HttpResponse<String> post = client.postJson("/api/v1" + path, token, "{\"text\":\"Привет\"}");
            assertThat(post.statusCode()).isEqualTo(202);
            OpenApiResponseValidator.assertValidPost(path, post);
            assertThat(objectMapper.readTree(post.body()).path("authorKind").asString()).isEqualTo("human");

            SseTestClient.Frame delta1 = awaitChatEvent(sse, "chat.delta");
            SseTestClient.Frame delta2 = awaitChatEvent(sse, "chat.delta");
            SseTestClient.Frame delta3 = awaitChatEvent(sse, "chat.delta");
            assertThat(objectMapper.readTree(delta1.data()).path("seq").asInt()).isEqualTo(1);
            assertThat(objectMapper.readTree(delta3.data()).path("seq").asInt()).isEqualTo(3);

            SseTestClient.Frame message = awaitChatEvent(sse, "chat.message");
            assertThat(objectMapper.readTree(message.data()).path("message").path("text").asString())
                    .isEqualTo("Hello world");
        }

        HttpResponse<String> list = client.get("/api/v1" + path, token);
        assertThat(list.statusCode()).isEqualTo(200);
        JsonNode messages = objectMapper.readTree(list.body());
        assertThat(messages).hasSize(2);
    }

    @Test
    void jsonModeFallbackExtractsTextField() throws Exception {
        fakeLlmGateway.reset();
        String json = "{\"text\":\"Ответ\",\"proposedChange\":null,\"authorFactRequests\":[]}";
        fakeLlmGateway.enqueueStream("chat", List.of(json), FakeLlmStream.defaultCompletion(json));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "JSON mode");
        String path = "/articles/" + articleId + "/chat";

        try (SseTestClient sse = SseTestClient.connect(port, "/api/v1/events", token)) {
            assertThat(client.postJson("/api/v1" + path, token, "{\"text\":\"x\"}").statusCode()).isEqualTo(202);
            SseTestClient.Frame delta = awaitChatEvent(sse, "chat.delta");
            assertThat(objectMapper.readTree(delta.data()).path("seq").asInt()).isEqualTo(1);
            SseTestClient.Frame message = awaitChatEvent(sse, "chat.message");
            assertThat(objectMapper.readTree(message.data()).path("message").path("text").asString())
                    .isEqualTo("Ответ");
        }
    }

    @Test
    void concurrentPostReturns409() throws Exception {
        fakeLlmGateway.reset();
        CountDownLatch gate = new CountDownLatch(1);
        fakeLlmGateway.enqueueGatedStream(
                "chat", List.of("slow"), FakeLlmStream.defaultCompletion("slow"), gate);

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Concurrent");
        String path = "/api/v1/articles/" + articleId + "/chat";

        assertThat(client.postJson(path, token, "{\"text\":\"one\"}").statusCode()).isEqualTo(202);
        HttpResponse<String> second = client.postJson(path, token, "{\"text\":\"two\"}");
        assertThat(second.statusCode()).isEqualTo(409);
        gate.countDown();
        Await.until(
                () -> {
                    List<ChatMessage> rows = dataManager.load(ChatMessage.class)
                            .query("select m from editlab_ChatMessage m where m.article.id = :id "
                                    + "and m.authorKind = :kind")
                            .parameter("id", articleId)
                            .parameter("kind", AuthorKind.AGENT.getId())
                            .list();
                    assertThat(rows).hasSize(1);
                    return true;
                },
                Duration.ofSeconds(10),
                Duration.ofMillis(100),
                "agent message after gated stream");
    }

    @Test
    void cancelMarksInterruptedAndSavesPartial() throws Exception {
        fakeLlmGateway.reset();
        CountDownLatch gate = new CountDownLatch(1);
        fakeLlmGateway.enqueueGatedStream(
                "chat",
                List.of("part", "ial"),
                FakeLlmStream.defaultCompletion("partial"),
                gate);

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Cancel");
        String chatPath = "/api/v1/articles/" + articleId + "/chat";
        String cancelPath = "/api/v1/articles/" + articleId + "/chat/cancel";

        assertThat(client.postJson(chatPath, token, "{\"text\":\"go\"}").statusCode()).isEqualTo(202);
        HttpResponse<String> cancel = postNoBody(cancelPath, token);
        assertThat(cancel.statusCode()).isEqualTo(204);
        gate.countDown();

        Await.until(
                () -> {
                    List<ChatMessage> rows = dataManager.load(ChatMessage.class)
                            .query("select m from editlab_ChatMessage m where m.article.id = :id "
                                    + "and m.authorKind = :kind")
                            .parameter("id", articleId)
                            .parameter("kind", AuthorKind.AGENT.getId())
                            .list();
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().getInterrupted()).isTrue();
                    assertThat(rows.getFirst().getText()).contains("part");
                    return true;
                },
                Duration.ofSeconds(10),
                Duration.ofMillis(100),
                "agent message after cancel");
    }

    @Test
    void cancelWithoutActiveGenerationReturns409() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Cancel idle");
        HttpResponse<String> cancel =
                postNoBody("/api/v1/articles/" + articleId + "/chat/cancel", token);
        assertThat(cancel.statusCode()).isEqualTo(409);
    }

    @Test
    void quotaDeniedAtStreamStartReturns429() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStreamStartFailure("chat", new LlmException("quotaDenied", "denied"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Quota");
        HttpResponse<String> post = client.postJson(
                "/api/v1/articles/" + articleId + "/chat", token, "{\"text\":\"q\"}");
        assertThat(post.statusCode()).isEqualTo(429);
        assertThat(client.readProblem(post).path("code").asString()).isEqualTo("QUOTA_EXCEEDED");
    }

    @Test
    void streamFailureSurfacesAgentErrorMessage() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueMidStreamFailure("chat", FakeLlmStream.defaultCompletion("ignored"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Stream err");
        String path = "/api/v1/articles/" + articleId + "/chat";

        try (SseTestClient sse = SseTestClient.connect(port, "/api/v1/events", token)) {
            assertThat(client.postJson(path, token, "{\"text\":\"err\"}").statusCode()).isEqualTo(202);
            SseTestClient.Frame message = awaitChatEvent(sse, "chat.message");
            assertThat(objectMapper.readTree(message.data()).path("message").path("text").asString())
                    .isEqualTo(ChatLlmExceptionMapper.AGENT_ERROR_MESSAGE_RU);
        }
    }

    @Test
    void outlinePostStepWhenOutlineEmpty() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream(
                "chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));
        String outlineJson = "{\"thesis\":\"Auto\",\"items\":[{\"text\":\"Point\",\"children\":[]}]}";
        fakeLlmGateway.enqueueSuccess(
                "writer.outline",
                objectMapper.readTree(outlineJson));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Outline step");
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, "{\"text\":\"plan\"}")
                        .statusCode())
                .isEqualTo(202);

        Await.until(
                () -> {
                    HttpResponse<String> outline = client.get("/api/v1/articles/" + articleId + "/outline", token);
                    assertThat(outline.statusCode()).isEqualTo(200);
                    assertThat(objectMapper.readTree(outline.body()).path("thesis").asString()).isEqualTo("Auto");
                    return true;
                },
                Duration.ofSeconds(15),
                Duration.ofMillis(200),
                "outline created by post-step");
    }

    @Test
    void listChatUnauthorizedReturns401() throws Exception {
        HttpResponse<String> response = client.get("/api/v1/articles/" + UUID.randomUUID() + "/chat", null);
        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    void chatOnUnknownArticleReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        HttpResponse<String> response =
                client.postJson("/api/v1/articles/" + UUID.randomUUID() + "/chat", token, "{\"text\":\"x\"}");
        assertThat(response.statusCode()).isEqualTo(404);
    }

    private SseTestClient.Frame awaitChatEvent(SseTestClient sse, String type) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            SseTestClient.Frame frame = sse.nextEvent(2_000);
            if (frame != null && type.equals(frame.event())) {
                return frame;
            }
        }
        throw new AssertionError("Timed out waiting for SSE event " + type);
    }

    private UUID createWriterArticle(String token, String title) throws Exception {
        String body = """
                {"office":"%s","title":%s,"source":"writer"}
                """.formatted(memberOffice.getId(), objectMapper.writeValueAsString(title));
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        UUID id = UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
        articleIds.add(id);
        return id;
    }

    private HttpResponse<String> postNoBody(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .POST(HttpRequest.BodyPublishers.noBody());
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}