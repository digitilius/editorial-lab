// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.FakeLlmStream;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.ProposalStatus;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.service.chat.ChatLlmExceptionMapper;
import com.digitilius.editoriallab.test_support.Await;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.SseTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.service.chat.ChatGenerationRegistry;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

import java.io.InputStream;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;

import static org.assertj.core.api.Assertions.assertThat;

@Import(ChatApiFakes.class)
class ChatApiIntegrationTest extends FindingsApiIntegrationTest {

    @Autowired
    FakeLlmGateway fakeLlmGateway;

    @Autowired
    DataManager dataManager;

    @Autowired
    ChatGenerationRegistry generationRegistry;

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

    @Test
    void proposalViaRewriteAppearsInChatList() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));
        String changesJson =
                "{\"changes\":[{\"blockId\":\"%s\",\"quote\":\"KRaft\",\"replacement\":\"KRaft mode\"}]}"
                        .formatted(PARAGRAPH_ID);
        fakeLlmGateway.enqueueSuccess("writer.rewrite", objectMapper.readTree(changesJson));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Proposal rewrite");
        putWorkingDraft(token, articleId, loadExampleDocumentJson());

        String chatPath = "/articles/" + articleId + "/chat";
        assertThat(client.postJson(
                        "/api/v1" + chatPath,
                        token,
                        "{\"text\":\"правка\",\"blockRefs\":[\"" + PARAGRAPH_ID + "\"]}")
                .statusCode())
                .isEqualTo(202);

        UUID agentId = awaitAgentMessageId(articleId);
        awaitProposalOpen(agentId);
        HttpResponse<String> list = client.get("/api/v1" + chatPath, token);
        assertThat(list.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(chatPath, list);
        JsonNode agent = findMessage(list, agentId);
        assertThat(agent.path("proposalStatus").asString()).isEqualTo("open");
        assertThat(agent.path("proposedChange").path("anchors").get(0).path("quote").asString())
                .isEqualTo("KRaft");
    }

    @Test
    void invalidRewriteAnchorDropped() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));
        String changesJson = "{\"changes\":[{\"blockId\":\"%s\",\"quote\":\"nope\",\"replacement\":\"x\"}]}"
                .formatted(PARAGRAPH_ID);
        fakeLlmGateway.enqueueSuccess("writer.rewrite", objectMapper.readTree(changesJson));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Bad anchor");
        putWorkingDraft(token, articleId, loadExampleDocumentJson());
        assertThat(client.postJson(
                        "/api/v1/articles/" + articleId + "/chat",
                        token,
                        "{\"text\":\"x\",\"blockRefs\":[\"" + PARAGRAPH_ID + "\"]}")
                .statusCode())
                .isEqualTo(202);

        UUID agentId = awaitAgentMessageId(articleId);
        awaitGenerationFinished(articleId);
        JsonNode agent = findMessage(client.get("/api/v1/articles/" + articleId + "/chat", token), agentId);
        assertThat(agent.path("proposedChange").isNull()).isTrue();
        assertThat(agent.path("proposalStatus").isNull()).isTrue();
    }

    @Test
    void jsonModeProposalSkipsRewriteCall() throws Exception {
        fakeLlmGateway.reset();
        String structured = objectMapper.writeValueAsString(java.util.Map.of(
                "text",
                "Ответ",
                "proposedChange",
                java.util.Map.of(
                        "blockId",
                        PARAGRAPH_ID,
                        "quote",
                        "KRaft",
                        "replacement",
                        "KRaft 2"),
                "authorFactRequests",
                List.of()));
        fakeLlmGateway.enqueueStream("chat", List.of(structured), FakeLlmStream.defaultCompletion(structured));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "JSON proposal");
        putWorkingDraft(token, articleId, loadExampleDocumentJson());
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, "{\"text\":\"x\"}")
                        .statusCode())
                .isEqualTo(202);

        UUID jsonAgentId = awaitAgentMessageId(articleId);
        awaitProposalOpen(jsonAgentId);
        JsonNode jsonAgent = findMessage(client.get("/api/v1/articles/" + articleId + "/chat", token), jsonAgentId);
        assertThat(jsonAgent.path("proposalStatus").asString()).isEqualTo("open");
        assertThat(jsonAgent.path("proposedChange").path("anchors").get(0).path("quote").asString())
                .isEqualTo("KRaft");
        assertThat(fakeLlmGateway.recordedCalls().stream()
                        .map(FakeLlmGateway.RecordedCall::request)
                        .map(req -> req.promptCode())
                        .noneMatch("writer.rewrite"::equals))
                .isTrue();
    }

    @Test
    void chatWithoutBlockRefsSkipsRewriteCall() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("plain"), FakeLlmStream.defaultCompletion("plain"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "No selection");
        putWorkingDraft(token, articleId, loadExampleDocumentJson());
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, "{\"text\":\"question\"}")
                        .statusCode())
                .isEqualTo(202);

        awaitAgentMessageId(articleId);
        assertThat(fakeLlmGateway.recordedCalls().stream()
                        .map(c -> c.request().promptCode())
                        .noneMatch("writer.rewrite"::equals))
                .isTrue();
    }

    @Test
    void decideProposalAcceptAndReject() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID agentAccept = awaitStoredProposal(token, "Accept proposal");
        String acceptPath = "/chat/" + agentAccept + "/proposal/accept";
        HttpResponse<String> accept = postNoBody("/api/v1" + acceptPath, token);
        assertThat(accept.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPost(acceptPath, accept);
        assertThat(objectMapper.readTree(accept.body()).path("proposalStatus").asString()).isEqualTo("accepted");

        UUID agentReject = awaitStoredProposal(token, "Reject proposal");
        String rejectPath = "/chat/" + agentReject + "/proposal/reject";
        HttpResponse<String> reject = postNoBody("/api/v1" + rejectPath, token);
        assertThat(reject.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(reject.body()).path("proposalStatus").asString()).isEqualTo("rejected");
    }

    @Test
    void secondDecideReturns409() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID agentId = awaitStoredProposal(token, "Twice");
        String path = "/api/v1/chat/" + agentId + "/proposal/accept";
        assertThat(postNoBody(path, token).statusCode()).isEqualTo(200);
        assertThat(postNoBody(path, token).statusCode()).isEqualTo(409);
    }

    @Test
    void decideWithoutProposalReturns409() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("plain"), FakeLlmStream.defaultCompletion("plain"));
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "No proposal");
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, "{\"text\":\"hi\"}")
                        .statusCode())
                .isEqualTo(202);
        UUID agentId = awaitAgentMessageId(articleId);
        assertThat(postNoBody("/api/v1/chat/" + agentId + "/proposal/accept", token).statusCode())
                .isEqualTo(409);
    }

    @Test
    void decideUnknownMessageReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        assertThat(postNoBody("/api/v1/chat/" + UUID.randomUUID() + "/proposal/accept", token).statusCode())
                .isEqualTo(404);
    }

    @Test
    void decideOtherOfficeReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID agentId = awaitStoredProposal(token, "Foreign decide");
        String otherToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        assertThat(postNoBody("/api/v1/chat/" + agentId + "/proposal/accept", otherToken).statusCode())
                .isEqualTo(404);
    }

    @Test
    void decideUnauthorizedReturns401() throws Exception {
        assertThat(postNoBody("/api/v1/chat/" + UUID.randomUUID() + "/proposal/accept", null).statusCode())
                .isEqualTo(401);
    }

    @Test
    void invalidDecisionReturns400() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID agentId = awaitStoredProposal(token, "Bad decision");
        assertThat(postNoBody("/api/v1/chat/" + agentId + "/proposal/maybe", token).statusCode())
                .isEqualTo(400);
    }

    @Test
    void proposalViaFixFindingsAppearsInChatList() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));
        String changesJson =
                "{\"changes\":[{\"blockId\":\"%s\",\"quote\":\"KRaft\",\"replacement\":\"KRaft mode\"}]}"
                        .formatted(PARAGRAPH_ID);
        fakeLlmGateway.enqueueSuccess("writer.fix_findings", objectMapper.readTree(changesJson));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Fix findings");
        TextVersion v1 = commitExampleVersionDirect(articleId);
        Finding finding = seedFindingWithAnchor(
                v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY, FindingStatus.OPEN);
        putWorkingDraft(token, articleId, loadExampleDocumentJson());

        String chatPath = "/articles/" + articleId + "/chat";
        String body = "{\"text\":\"исправь\",\"findingRefs\":[\"" + finding.getId() + "\"]}";
        assertThat(client.postJson("/api/v1" + chatPath, token, body).statusCode()).isEqualTo(202);

        awaitGenerationFinished(articleId);
        assertThat(fakeLlmGateway.recordedCalls().stream()
                        .anyMatch(c -> "writer.fix_findings".equals(c.request().promptCode())))
                .isTrue();
        String findingsVar = fakeLlmGateway.recordedCalls().stream()
                .filter(c -> "writer.fix_findings".equals(c.request().promptCode()))
                .findFirst()
                .map(c -> (String) c.request().vars().get("findings"))
                .orElseThrow();
        assertThat(findingsVar).contains(finding.getId().toString());

        UUID agentId = awaitAgentMessageId(articleId);
        awaitProposalOpen(agentId);
        HttpResponse<String> list = client.get("/api/v1" + chatPath, token);
        OpenApiResponseValidator.assertValidGet(chatPath, list);
        JsonNode agent = findMessage(list, agentId);
        assertThat(agent.path("proposalStatus").asString()).isEqualTo("open");
        assertThat(agent.path("proposedChange").path("anchors").get(0).path("quote").asString())
                .isEqualTo("KRaft");
    }

    @Test
    void invalidFixFindingsAnchorDropped() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));
        String changesJson = "{\"changes\":[{\"blockId\":\"%s\",\"quote\":\"nope\",\"replacement\":\"x\"}]}"
                .formatted(PARAGRAPH_ID);
        fakeLlmGateway.enqueueSuccess("writer.fix_findings", objectMapper.readTree(changesJson));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Bad fix anchor");
        TextVersion v1 = commitExampleVersionDirect(articleId);
        Finding finding = seedFindingWithAnchor(
                v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY, FindingStatus.OPEN);
        putWorkingDraft(token, articleId, loadExampleDocumentJson());

        String body = "{\"text\":\"x\",\"findingRefs\":[\"" + finding.getId() + "\"]}";
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, body).statusCode())
                .isEqualTo(202);

        UUID agentId = awaitAgentMessageId(articleId);
        awaitGenerationFinished(articleId);
        JsonNode agent = findMessage(client.get("/api/v1/articles/" + articleId + "/chat", token), agentId);
        assertThat(agent.path("proposedChange").isNull()).isTrue();
        assertThat(agent.path("proposalStatus").isNull()).isTrue();
    }

    @Test
    void foreignFindingRefIgnored() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Foreign finding");
        commitExampleVersionDirect(articleId);
        putWorkingDraft(token, articleId, loadExampleDocumentJson());

        String otherToken = client.obtainAccessToken(authorB.getUsername(), PASSWORD);
        UUID otherArticleId = createWriterArticle(otherToken, "Other article");
        TextVersion otherV1 = commitExampleVersionDirect(otherArticleId);
        Finding foreign = seedFindingWithAnchor(
                otherV1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY, FindingStatus.OPEN);

        String body = "{\"text\":\"x\",\"findingRefs\":[\"" + foreign.getId() + "\"]}";
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, body).statusCode())
                .isEqualTo(202);

        awaitAgentMessageId(articleId);
        awaitGenerationFinished(articleId);
        assertThat(fakeLlmGateway.recordedCalls().stream()
                        .map(c -> c.request().promptCode())
                        .noneMatch("writer.fix_findings"::equals))
                .isTrue();
    }

    @Test
    void unknownFindingIdSkipsWriterCalls() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Unknown finding");
        commitExampleVersionDirect(articleId);
        putWorkingDraft(token, articleId, loadExampleDocumentJson());

        String body = "{\"text\":\"x\",\"findingRefs\":[\"" + UUID.randomUUID() + "\"]}";
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, body).statusCode())
                .isEqualTo(202);

        awaitAgentMessageId(articleId);
        awaitGenerationFinished(articleId);
        assertThat(noWriterPostCalls()).isTrue();
    }

    @Test
    void rejectedFindingSkipsWriterCalls() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Rejected finding");
        TextVersion v1 = commitExampleVersionDirect(articleId);
        Finding rejected = seedFindingWithAnchor(
                v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY, FindingStatus.REJECTED);
        putWorkingDraft(token, articleId, loadExampleDocumentJson());

        String body = "{\"text\":\"x\",\"findingRefs\":[\"" + rejected.getId() + "\"]}";
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, body).statusCode())
                .isEqualTo(202);

        awaitAgentMessageId(articleId);
        awaitGenerationFinished(articleId);
        assertThat(noWriterPostCalls()).isTrue();
    }

    @Test
    void findingRefsWithoutBlockRefsWorks() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));
        String changesJson =
                "{\"changes\":[{\"blockId\":\"%s\",\"quote\":\"KRaft\",\"replacement\":\"KRaft 2\"}]}"
                        .formatted(PARAGRAPH_ID);
        fakeLlmGateway.enqueueSuccess("writer.fix_findings", objectMapper.readTree(changesJson));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Findings only");
        TextVersion v1 = commitExampleVersionDirect(articleId);
        Finding finding = seedFindingWithAnchor(
                v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY, FindingStatus.OPEN);
        putWorkingDraft(token, articleId, loadExampleDocumentJson());

        String body = "{\"text\":\"fix\",\"findingRefs\":[\"" + finding.getId() + "\"]}";
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, body).statusCode())
                .isEqualTo(202);

        UUID agentId = awaitAgentMessageId(articleId);
        awaitProposalOpen(agentId);
        assertThat(fakeLlmGateway.recordedCalls().stream()
                        .anyMatch(c -> "writer.fix_findings".equals(c.request().promptCode())))
                .isTrue();
        JsonNode agent = findMessage(client.get("/api/v1/articles/" + articleId + "/chat", token), agentId);
        assertThat(agent.path("proposalStatus").asString()).isEqualTo("open");
    }

    @Test
    void findingRefsSkipsRewriteWhenBothPresent() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));
        String changesJson =
                "{\"changes\":[{\"blockId\":\"%s\",\"quote\":\"KRaft\",\"replacement\":\"KRaft x\"}]}"
                        .formatted(PARAGRAPH_ID);
        fakeLlmGateway.enqueueSuccess("writer.fix_findings", objectMapper.readTree(changesJson));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Findings beat rewrite");
        TextVersion v1 = commitExampleVersionDirect(articleId);
        Finding finding = seedFindingWithAnchor(
                v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY, FindingStatus.OPEN);
        putWorkingDraft(token, articleId, loadExampleDocumentJson());

        String body = "{\"text\":\"x\",\"findingRefs\":[\"" + finding.getId() + "\"],\"blockRefs\":[\""
                + PARAGRAPH_ID + "\"]}";
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, body).statusCode())
                .isEqualTo(202);

        awaitAgentMessageId(articleId);
        awaitGenerationFinished(articleId);
        assertThat(fakeLlmGateway.recordedCalls().stream()
                        .anyMatch(c -> "writer.fix_findings".equals(c.request().promptCode())))
                .isTrue();
        assertThat(fakeLlmGateway.recordedCalls().stream()
                        .map(c -> c.request().promptCode())
                        .noneMatch("writer.rewrite"::equals))
                .isTrue();
    }

    @Test
    void jsonModeWithFindingRefsSkipsFixFindings() throws Exception {
        fakeLlmGateway.reset();
        String structured = objectMapper.writeValueAsString(java.util.Map.of(
                "text",
                "Ответ",
                "proposedChange",
                java.util.Map.of(
                        "blockId",
                        PARAGRAPH_ID,
                        "quote",
                        "KRaft",
                        "replacement",
                        "KRaft 2"),
                "authorFactRequests",
                List.of()));
        fakeLlmGateway.enqueueStream("chat", List.of(structured), FakeLlmStream.defaultCompletion(structured));

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "JSON beats findings");
        TextVersion v1 = commitExampleVersionDirect(articleId);
        Finding finding = seedFindingWithAnchor(
                v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY, FindingStatus.OPEN);
        putWorkingDraft(token, articleId, loadExampleDocumentJson());

        String body = "{\"text\":\"x\",\"findingRefs\":[\"" + finding.getId() + "\"],\"blockRefs\":[\""
                + PARAGRAPH_ID + "\"]}";
        assertThat(client.postJson("/api/v1/articles/" + articleId + "/chat", token, body).statusCode())
                .isEqualTo(202);

        UUID agentId = awaitAgentMessageId(articleId);
        awaitProposalOpen(agentId);
        assertThat(fakeLlmGateway.recordedCalls().stream()
                        .map(c -> c.request().promptCode())
                        .noneMatch("writer.fix_findings"::equals))
                .isTrue();
        JsonNode agent = findMessage(client.get("/api/v1/articles/" + articleId + "/chat", token), agentId);
        assertThat(agent.path("proposedChange").path("anchors").get(0).path("quote").asString())
                .isEqualTo("KRaft");
    }

    private boolean noWriterPostCalls() {
        return fakeLlmGateway.recordedCalls().stream()
                .map(c -> c.request().promptCode())
                .noneMatch(code -> "writer.fix_findings".equals(code) || "writer.rewrite".equals(code));
    }

    @Test
    void acceptDoesNotChangeWorkingDraft() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createWriterArticle(token, "Draft unchanged");
        putWorkingDraft(token, articleId, loadExampleDocumentJson());
        enqueueRewriteProposal();
        assertThat(client.postJson(
                        "/api/v1/articles/" + articleId + "/chat",
                        token,
                        "{\"text\":\"x\",\"blockRefs\":[\"" + PARAGRAPH_ID + "\"]}")
                .statusCode())
                .isEqualTo(202);
        UUID agentId = awaitAgentMessageId(articleId);
        Article before = dataManager.load(Article.class).id(articleId).one();
        String draftBefore = before.getWorkingDraft();
        Integer revisionBefore = before.getDraftRevision();

        assertThat(postNoBody("/api/v1/chat/" + agentId + "/proposal/accept", token).statusCode())
                .isEqualTo(200);

        Article after = dataManager.load(Article.class).id(articleId).one();
        assertThat(after.getWorkingDraft()).isEqualTo(draftBefore);
        assertThat(after.getDraftRevision()).isEqualTo(revisionBefore);
    }

    private void enqueueRewriteProposal() throws Exception {
        fakeLlmGateway.reset();
        fakeLlmGateway.enqueueStream("chat", List.of("ok"), FakeLlmStream.defaultCompletion("ok"));
        String changesJson =
                "{\"changes\":[{\"blockId\":\"%s\",\"quote\":\"KRaft\",\"replacement\":\"KRaft mode\"}]}"
                        .formatted(PARAGRAPH_ID);
        fakeLlmGateway.enqueueSuccess("writer.rewrite", objectMapper.readTree(changesJson));
    }

    private UUID awaitStoredProposal(String token, String title) throws Exception {
        UUID articleId = createWriterArticle(token, title);
        putWorkingDraft(token, articleId, loadExampleDocumentJson());
        enqueueRewriteProposal();
        assertThat(client.postJson(
                        "/api/v1/articles/" + articleId + "/chat",
                        token,
                        "{\"text\":\"x\",\"blockRefs\":[\"" + PARAGRAPH_ID + "\"]}")
                .statusCode())
                .isEqualTo(202);
        UUID agentId = awaitAgentMessageId(articleId);
        Await.until(
                () -> {
                    ChatMessage row = dataManager.load(ChatMessage.class).id(agentId).one();
                    assertThat(row.getProposalStatus()).isEqualTo(ProposalStatus.OPEN);
                    assertThat(row.getProposedChange()).isNotBlank();
                    return true;
                },
                Duration.ofSeconds(15),
                Duration.ofMillis(100),
                "stored proposal");
        return agentId;
    }

    private void awaitProposalOpen(UUID agentId) {
        Await.until(
                () -> {
                    ChatMessage row = dataManager.load(ChatMessage.class).id(agentId).one();
                    assertThat(row.getProposalStatus()).isEqualTo(ProposalStatus.OPEN);
                    return true;
                },
                Duration.ofSeconds(15),
                Duration.ofMillis(100),
                "proposal open");
    }

    private void awaitGenerationFinished(UUID articleId) {
        Await.until(
                () -> {
                    assertThat(generationRegistry.get(articleId)).isEmpty();
                    return true;
                },
                Duration.ofSeconds(15),
                Duration.ofMillis(100),
                "generation finished");
    }

    private UUID awaitAgentMessageId(UUID articleId) {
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
                Duration.ofSeconds(15),
                Duration.ofMillis(100),
                "agent chat message");
        return dataManager.load(ChatMessage.class)
                .query("select m from editlab_ChatMessage m where m.article.id = :id and m.authorKind = :kind")
                .parameter("id", articleId)
                .parameter("kind", AuthorKind.AGENT.getId())
                .one()
                .getId();
    }

    private JsonNode findMessage(HttpResponse<String> list, UUID messageId) throws Exception {
        JsonNode messages = objectMapper.readTree(list.body());
        for (JsonNode message : messages) {
            if (messageId.toString().equals(message.path("id").asString())) {
                return message;
            }
        }
        throw new AssertionError("Message not found in list: " + messageId);
    }

    /** Writer articles are assigned to the agent; committed version is seeded directly for tests. */
    private TextVersion commitExampleVersionDirect(UUID articleId) throws Exception {
        String docJson = loadExampleDocumentJson();
        Article article = dataManager.load(Article.class).id(articleId).one();
        Membership author = article.getAuthor();
        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(article.getOffice());
        version.setNumber(1);
        version.setDocument(docJson);
        version.setPlainText(documentProcessor.indexCommittedDocument(docJson).plainText());
        version.setHash("d".repeat(64));
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(author);
        version = dataManager.save(version);
        article.setCurrentVersion(version);
        dataManager.save(article);
        return version;
    }

    /** Writer articles are assigned to the agent, so the author cannot PUT the draft; seed it directly. */
    private void putWorkingDraft(String token, UUID articleId, String docJson) {
        Article article = dataManager.load(Article.class).id(articleId).one();
        article.setWorkingDraft(docJson);
        article.setDraftRevision((article.getDraftRevision() == null ? 0 : article.getDraftRevision()) + 1);
        dataManager.save(article);
    }

    private String loadExampleDocumentJson() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            return documentProcessor.normalize(objectMapper.readTree(in)).json();
        }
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