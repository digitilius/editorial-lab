// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FindingManualAndDiscussionApiIntegrationTest extends FindingsApiIntegrationTest {

    @Test
    void editorCreatesCommentWithAnchor() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Manual comment");
        TextVersion v1 = commitExampleDocument(token, articleId);
        int[] range = anchorRange(v1, PARAGRAPH_ID, "KRaft");

        String path = findingsPath(articleId);
        String body = """
                {"type":"comment","title":"Editor note","anchors":[{"blockId":"%s","start":%d,"end":%d}]}
                """.formatted(PARAGRAPH_ID, range[0], range[1]);
        HttpResponse<String> create = client.postJson("/api/v1" + path, token, body);
        assertThat(create.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(path, create);

        JsonNode finding = objectMapper.readTree(create.body());
        assertThat(finding.path("type").asString()).isEqualTo("comment");
        assertThat(finding.path("createdBy").path("fullName").asString()).isNotBlank();
        assertThat(finding.path("anchors")).hasSize(1);
        JsonNode anchor = finding.path("anchors").get(0);
        assertThat(anchor.path("versionId").asString()).isEqualTo(v1.getId().toString());
        assertThat(anchor.path("status").asString()).isEqualTo("exact");
        assertThat(anchor.path("quote").asString()).isEqualTo("KRaft");
        assertThat(anchor.path("prefix").asString()).isNotBlank();
        assertThat(anchor.path("suffix").asString()).isNotBlank();

        HttpResponse<String> list = client.get("/api/v1" + path, token);
        assertThat(list.statusCode()).isEqualTo(200);
        JsonNode listed = objectMapper.readTree(list.body());
        assertThat(listed.findValues("id"))
                .anyMatch(n -> finding.path("id").asString().equals(n.asString()));
    }

    @Test
    void authorCreatesWholeDocumentGapWithoutSeverity() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Manual gap");
        commitExampleDocument(token, articleId);

        String path = findingsPath(articleId);
        HttpResponse<String> create = client.postJson("/api/v1" + path, token,
                "{\"type\":\"gap\",\"title\":\"Missing section\"}");
        assertThat(create.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(path, create);
        JsonNode finding = objectMapper.readTree(create.body());
        assertThat(finding.path("severity").asString()).isEqualTo("advisory");
        assertThat(finding.path("anchors")).isEmpty();
    }

    @Test
    void blankTitleReturnsValidation() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Blank title");
        commitExampleDocument(token, articleId);
        HttpResponse<String> response = client.postJson("/api/v1" + findingsPath(articleId), token,
                "{\"type\":\"comment\",\"title\":\"   \"}");
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("VALIDATION");
    }

    @Test
    void noCommitAllowsFindingWithoutAnchors() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "No commit whole");
        HttpResponse<String> response = client.postJson("/api/v1" + findingsPath(articleId), token,
                "{\"type\":\"gap\",\"title\":\"Draft gap\"}");
        assertThat(response.statusCode()).isEqualTo(201);
    }

    @Test
    void noCommitWithAnchorsReturns422() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "No commit anchors");
        HttpResponse<String> response = client.postJson("/api/v1" + findingsPath(articleId), token, """
                {"type":"comment","title":"x","anchors":[{"blockId":"%s","start":0,"end":1}]}
                """.formatted(PARAGRAPH_ID));
        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("VALIDATION");
    }

    @Test
    void unknownBlockOrBadOffsetsReturn422() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Bad anchor");
        commitExampleDocument(token, articleId);

        HttpResponse<String> unknownBlock = client.postJson("/api/v1" + findingsPath(articleId), token, """
                {"type":"comment","title":"x","anchors":[{"blockId":"missing","start":0,"end":1}]}
                """);
        assertThat(unknownBlock.statusCode()).isEqualTo(422);

        HttpResponse<String> badOffsets = client.postJson("/api/v1" + findingsPath(articleId), token, """
                {"type":"comment","title":"x","anchors":[{"blockId":"%s","start":5,"end":1}]}
                """.formatted(PARAGRAPH_ID));
        assertThat(badOffsets.statusCode()).isEqualTo(422);
    }

    @Test
    void otherAuthorArticleReturns404() throws Exception {
        String authorAToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorAToken, "Other author");
        commitExampleDocument(authorAToken, articleId);

        String authorBToken = client.obtainAccessToken(authorB.getUsername(), PASSWORD);
        HttpResponse<String> response = client.postJson("/api/v1" + findingsPath(articleId), authorBToken,
                "{\"type\":\"comment\",\"title\":\"nope\"}");
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void otherOfficeReturnsForbiddenOrNotFound() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Office gate");
        commitExampleDocument(token, articleId);

        String otherToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        HttpResponse<String> response = client.postJson("/api/v1" + findingsPath(articleId), otherToken,
                "{\"type\":\"comment\",\"title\":\"nope\"}");
        assertThat(response.statusCode()).isIn(403, 404);
    }

    @Test
    void unauthenticatedCreateReturns401() throws Exception {
        UUID articleId = UUID.randomUUID();
        HttpResponse<String> response = client.postJson("/api/v1" + findingsPath(articleId), null,
                "{\"type\":\"comment\",\"title\":\"x\"}");
        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    void discussionListPostAndReplyThread() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Discussion");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                com.digitilius.editoriallab.entity.FindingSeverity.ADVISORY,
                com.digitilius.editoriallab.entity.FindingStatus.OPEN);
        String path = discussionPath(finding.getId());

        HttpResponse<String> empty = client.get("/api/v1" + path, token);
        assertThat(empty.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, empty);
        assertThat(objectMapper.readTree(empty.body())).isEmpty();

        HttpResponse<String> top = client.postJson("/api/v1" + path, token, "{\"text\":\"hello\"}");
        assertThat(top.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(path, top);
        UUID topId = UUID.fromString(objectMapper.readTree(top.body()).path("id").asString());

        HttpResponse<String> reply = client.postJson("/api/v1" + path, token,
                "{\"text\":\"reply\",\"parent\":\"" + topId + "\"}");
        assertThat(reply.statusCode()).isEqualTo(201);

        HttpResponse<String> listed = client.get("/api/v1" + path, token);
        JsonNode array = objectMapper.readTree(listed.body());
        assertThat(array).hasSize(2);
        assertThat(array.get(0).path("text").asString()).isEqualTo("hello");
        assertThat(array.get(1).path("parent").asString()).isEqualTo(topId.toString());
    }

    @Test
    void unknownOrAlienParentReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Parent 404");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                com.digitilius.editoriallab.entity.FindingSeverity.ADVISORY,
                com.digitilius.editoriallab.entity.FindingStatus.OPEN);
        Finding otherFinding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "3.7", FindingType.FACT,
                com.digitilius.editoriallab.entity.FindingSeverity.MANDATORY,
                com.digitilius.editoriallab.entity.FindingStatus.OPEN);

        HttpResponse<String> onOther = client.postJson("/api/v1" + discussionPath(finding.getId()), token, """
                {"text":"x","parent":"%s"}
                """.formatted(UUID.randomUUID()));
        assertThat(onOther.statusCode()).isEqualTo(404);

        HttpResponse<String> topOnOther = client.postJson(
                "/api/v1" + discussionPath(otherFinding.getId()), token, "{\"text\":\"root\"}");
        UUID parentOnOther = UUID.fromString(objectMapper.readTree(topOnOther.body()).path("id").asString());

        HttpResponse<String> alienParent = client.postJson("/api/v1" + discussionPath(finding.getId()), token, """
                {"text":"x","parent":"%s"}
                """.formatted(parentOnOther));
        assertThat(alienParent.statusCode()).isEqualTo(404);
    }

    @Test
    void invisibleFindingDiscussionReturns404() throws Exception {
        String authorAToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorAToken, "Invisible discussion");
        TextVersion v1 = commitExampleDocument(authorAToken, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                com.digitilius.editoriallab.entity.FindingSeverity.ADVISORY,
                com.digitilius.editoriallab.entity.FindingStatus.OPEN);

        String authorBToken = client.obtainAccessToken(authorB.getUsername(), PASSWORD);
        HttpResponse<String> list = client.get("/api/v1" + discussionPath(finding.getId()), authorBToken);
        assertThat(list.statusCode()).isEqualTo(404);
    }

    private int[] anchorRange(TextVersion version, String blockId, String quote) {
        DocumentTextIndex index = checkInputService.indexTextVersion(version);
        String text = index.blocks().stream()
                .filter(b -> b.blockId().equals(blockId))
                .findFirst()
                .orElseThrow()
                .text();
        int start = text.indexOf(quote);
        assertThat(start).isGreaterThanOrEqualTo(0);
        return new int[] {start, start + quote.length()};
    }

    private static String discussionPath(UUID findingId) {
        return "/findings/" + findingId + "/discussion";
    }
}