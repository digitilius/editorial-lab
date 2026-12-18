// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FindingDecisionsApiIntegrationTest extends FindingsApiIntegrationTest {

    @Test
    void editorAcceptOpenFindingValidatesContract() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Decide accept");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);

        String path = decisionPath(finding.getId());
        HttpResponse<String> response = client.postJson("/api/v1" + path, token,
                "{\"decision\":\"accept\",\"comment\":\"ok\"}");
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPost(path, response);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.path("status").asString()).isEqualTo("accepted");
        assertThat(body.path("decidedBy").path("fullName").asString()).isNotBlank();
    }

    @Test
    void authorRejectsOwnFindingWithoutMemory() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Author reject");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);

        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), token,
                "{\"decision\":\"reject\"}");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(response.body()).path("status").asString()).isEqualTo("rejected");
    }

    @Test
    void authorRejectRememberRequiresEditor() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Remember forbidden");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedStyledFindingWithFingerprint(v1, "fp-author-remember");

        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), token,
                "{\"decision\":\"reject\",\"remember\":true}");
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("ROLE_REQUIRED");

        Finding unchanged = dataManager.load(Finding.class).id(finding.getId()).one();
        assertThat(unchanged.getStatus()).isEqualTo(FindingStatus.OPEN);
    }

    @Test
    void editorRejectRememberCreatesMemoryRow() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Remember ok");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedStyledFindingWithFingerprint(v1, "fp-editor-remember");

        HttpResponse<String> decide = client.postJson("/api/v1" + decisionPath(finding.getId()), token,
                "{\"decision\":\"reject\",\"remember\":true}");
        assertThat(decide.statusCode()).isEqualTo(200);

        String memoryPath = memoryListPath(memberOffice.getId());
        HttpResponse<String> list = client.get("/api/v1" + memoryPath, token);
        assertThat(list.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(memoryPath, list);
        JsonNode memories = objectMapper.readTree(list.body());
        assertThat(memories.findValues("fingerprint"))
                .anyMatch(node -> "fp-editor-remember".equals(node.asString()));
    }

    @Test
    void editorWithdrawOpenFinding() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Withdraw");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);

        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), token,
                "{\"decision\":\"withdraw\"}");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(response.body()).path("status").asString()).isEqualTo("withdrawn");
    }

    @Test
    void resolvedFindingReturnsConflict() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Conflict");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.ACCEPTED);

        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), token,
                "{\"decision\":\"reject\"}");
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("CONFLICT");
    }

    @Test
    void invisibleFindingReturns404() throws Exception {
        String authorAToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorAToken, "Invisible");
        TextVersion v1 = commitExampleDocument(authorAToken, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);

        String authorBToken = client.obtainAccessToken(authorB.getUsername(), PASSWORD);
        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), authorBToken,
                "{\"decision\":\"accept\"}");
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void batchAcceptPreservesOrderAndHandlesDuplicates() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Batch");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding first = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);
        Finding second = seedFindingWithAnchor(v1, PARAGRAPH_ID, "3.7", FindingType.FACT,
                FindingSeverity.MANDATORY, FindingStatus.OPEN);

        String path = "/findings/decisions";
        String body = """
                {"findingIds":["%s","%s","%s"],"decision":{"decision":"accept"}}
                """.formatted(first.getId(), second.getId(), first.getId());
        HttpResponse<String> response = client.postJson("/api/v1" + path, token, body);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPost(path, response);
        JsonNode array = objectMapper.readTree(response.body());
        assertThat(array).hasSize(3);
        assertThat(array.get(0).path("id").asString()).isEqualTo(first.getId().toString());
        assertThat(array.get(1).path("id").asString()).isEqualTo(second.getId().toString());
        assertThat(array.get(2).path("id").asString()).isEqualTo(first.getId().toString());
        assertThat(array.get(0).path("status").asString()).isEqualTo("accepted");
    }

    @Test
    void batchUnknownIdRollsBack() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Batch 404");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding open = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);
        UUID missing = UUID.randomUUID();

        HttpResponse<String> response = client.postJson("/api/v1/findings/decisions", token, """
                {"findingIds":["%s","%s"],"decision":{"decision":"accept"}}
                """.formatted(open.getId(), missing));
        assertThat(response.statusCode()).isEqualTo(404);
        Finding reloaded = dataManager.load(Finding.class).id(open.getId()).one();
        assertThat(reloaded.getStatus()).isEqualTo(FindingStatus.OPEN);
    }

    @Test
    void batchConflictRollsBackAll() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Batch 409");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding open = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);
        Finding closed = seedFindingWithAnchor(v1, PARAGRAPH_ID, "3.7", FindingType.FACT,
                FindingSeverity.MANDATORY, FindingStatus.REJECTED);

        HttpResponse<String> response = client.postJson("/api/v1/findings/decisions", token, """
                {"findingIds":["%s","%s"],"decision":{"decision":"accept"}}
                """.formatted(open.getId(), closed.getId()));
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(dataManager.load(Finding.class).id(open.getId()).one().getStatus()).isEqualTo(FindingStatus.OPEN);
    }

    @Test
    void emptyBatchReturnsEmptyArray() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.postJson("/api/v1/findings/decisions", token,
                "{\"findingIds\":[],\"decision\":{\"decision\":\"accept\"}}");
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPost("/findings/decisions", response);
        assertThat(objectMapper.readTree(response.body())).isEmpty();
    }

    @Test
    void rememberWithAcceptReturnsValidation() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Remember accept");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedStyledFindingWithFingerprint(v1, "fp-accept-remember");

        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), token,
                "{\"decision\":\"accept\",\"remember\":true}");
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("VALIDATION");
    }

    @Test
    void unimplementedFindingEndpointsStillReturn501() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Stubs");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);

        HttpResponse<String> create = client.postJson(
                "/api/v1" + findingsPath(articleId), token, "{\"type\":\"comment\",\"title\":\"x\"}");
        assertThat(create.statusCode()).isEqualTo(501);
        OpenApiResponseValidator.assertValidPost(findingsPath(articleId), create);

        HttpResponse<String> list = client.get("/api/v1/findings/" + finding.getId() + "/discussion", token);
        assertThat(list.statusCode()).isEqualTo(501);
        OpenApiResponseValidator.assertValidGet("/findings/" + finding.getId() + "/discussion", list);
    }

    private Finding seedStyledFindingWithFingerprint(TextVersion version, String fingerprint) {
        Finding finding = seedFindingWithAnchor(version, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);
        finding.setFingerprint(fingerprint);
        return dataManager.save(finding);
    }

    private static String decisionPath(UUID findingId) {
        return "/findings/" + findingId + "/decision";
    }

    private static String memoryListPath(UUID officeId) {
        return "/offices/" + officeId + "/memory";
    }
}