// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.MemoryScope;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Membership;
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
    void authorRejectRememberCreatesArticleScopedMemory() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Author remember");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedStyledFindingWithFingerprint(v1, "fp-author-remember");

        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), token,
                "{\"decision\":\"reject\",\"remember\":true}");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(response.body()).path("status").asString()).isEqualTo("rejected");

        EditorialMemory memory = loadMemoryByFingerprint("fp-author-remember");
        assertThat(memory.getScope()).isEqualTo(MemoryScope.ARTICLE);
        assertThat(memory.getSourceFinding().getId()).isEqualTo(finding.getId());
    }

    @Test
    void authorRejectRememberForbiddenWhenNotDraft() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Remember not draft");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedStyledFindingWithFingerprint(v1, "fp-author-review");

        Article article = dataManager.load(Article.class).id(articleId).one();
        article.setState(ArticleState.REVIEW);
        dataManager.save(article);

        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), token,
                "{\"decision\":\"reject\",\"remember\":true}");
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("ROLE_REQUIRED");
        assertThat(dataManager.load(Finding.class).id(finding.getId()).one().getStatus()).isEqualTo(FindingStatus.OPEN);
        assertThat(loadMemoryByFingerprintOptional("fp-author-review")).isEmpty();
    }

    @Test
    void authorBRejectRememberOnAuthorAArticleForbidden() throws Exception {
        String authorAToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorAToken, "Other author remember");
        TextVersion v1 = commitExampleDocument(authorAToken, articleId);
        Finding finding = seedStyledFindingWithFingerprint(v1, "fp-author-b-remember");

        String authorBToken = client.obtainAccessToken(authorB.getUsername(), PASSWORD);
        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), authorBToken,
                "{\"decision\":\"reject\",\"remember\":true}");
        assertThat(response.statusCode()).isIn(403, 404);
        if (response.statusCode() == 403) {
            assertThat(client.readProblem(response).path("code").asString()).isEqualTo("ROLE_REQUIRED");
        }
        assertThat(loadMemoryByFingerprintOptional("fp-author-b-remember")).isEmpty();
        assertThat(dataManager.load(Finding.class).id(finding.getId()).one().getStatus()).isEqualTo(FindingStatus.OPEN);
    }

    @Test
    void authorRejectRememberIdempotent() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Remember idempotent");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding first = seedStyledFindingWithFingerprint(v1, "fp-idempotent-article");
        Finding second = seedStyledFindingWithFingerprint(v1, "fp-idempotent-article-2");
        second.setFingerprint("fp-idempotent-article");
        dataManager.save(second);

        assertThat(client.postJson("/api/v1" + decisionPath(first.getId()), token,
                "{\"decision\":\"reject\",\"remember\":true}").statusCode()).isEqualTo(200);
        long afterFirst = countMemoriesForFingerprint("fp-idempotent-article", MemoryScope.ARTICLE);
        assertThat(afterFirst).isEqualTo(1);

        assertThat(client.postJson("/api/v1" + decisionPath(second.getId()), token,
                "{\"decision\":\"reject\",\"remember\":true}").statusCode()).isEqualTo(200);
        assertThat(countMemoriesForFingerprint("fp-idempotent-article", MemoryScope.ARTICLE)).isEqualTo(1);
    }

    @Test
    void articleScopedMemoryDoesNotBlockOtherArticle() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleA = createArticleViaApi(token, "Memory article A");
        UUID articleB = createArticleViaApi(token, "Memory article B");
        TextVersion v1a = commitExampleDocument(token, articleA);
        TextVersion v1b = commitExampleDocument(token, articleB);
        Finding findingA = seedStyledFindingWithFingerprint(v1a, "fp-shared-cross-article");
        Finding findingB = seedStyledFindingWithFingerprint(v1b, "fp-shared-cross-article");

        assertThat(client.postJson("/api/v1" + decisionPath(findingA.getId()), token,
                "{\"decision\":\"reject\",\"remember\":true}").statusCode()).isEqualTo(200);
        assertThat(client.postJson("/api/v1" + decisionPath(findingB.getId()), token,
                "{\"decision\":\"reject\",\"remember\":true}").statusCode()).isEqualTo(200);
        assertThat(countMemoriesForFingerprint("fp-shared-cross-article", MemoryScope.ARTICLE)).isEqualTo(2);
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
        assertThat(loadMemoryByFingerprint("fp-editor-remember").getScope()).isEqualTo(MemoryScope.OFFICE);
    }

    @Test
    void batchAuthorRejectRemember() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Batch author remember");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding first = seedStyledFindingWithFingerprint(v1, "fp-batch-author-1");
        Finding second = seedStyledFindingWithFingerprint(v1, "fp-batch-author-2");

        HttpResponse<String> response = client.postJson("/api/v1/findings/decisions", token, """
                {"findingIds":["%s","%s"],"decision":{"decision":"reject","remember":true}}
                """.formatted(first.getId(), second.getId()));
        assertThat(response.statusCode()).isEqualTo(200);

        assertThat(loadMemoryByFingerprint("fp-batch-author-1").getScope()).isEqualTo(MemoryScope.ARTICLE);
        assertThat(loadMemoryByFingerprint("fp-batch-author-2").getScope()).isEqualTo(MemoryScope.ARTICLE);
    }

    @Test
    void batchRememberForbiddenIfAnyFindingNotAllowed() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID draftArticleId = createArticleViaApi(token, "Batch mixed draft");
        UUID reviewArticleId = createArticleViaApi(token, "Batch mixed review");
        TextVersion draftVersion = commitExampleDocument(token, draftArticleId);
        TextVersion reviewVersion = commitExampleDocument(token, reviewArticleId);
        Finding onDraft = seedStyledFindingWithFingerprint(draftVersion, "fp-batch-mixed-draft");
        Finding onReview = seedStyledFindingWithFingerprint(reviewVersion, "fp-batch-mixed-review");

        Article reviewArticle = dataManager.load(Article.class).id(reviewArticleId).one();
        reviewArticle.setState(ArticleState.REVIEW);
        dataManager.save(reviewArticle);

        HttpResponse<String> response = client.postJson("/api/v1/findings/decisions", token, """
                {"findingIds":["%s","%s"],"decision":{"decision":"reject","remember":true}}
                """.formatted(onDraft.getId(), onReview.getId()));
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(dataManager.load(Finding.class).id(onDraft.getId()).one().getStatus()).isEqualTo(FindingStatus.OPEN);
        assertThat(dataManager.load(Finding.class).id(onReview.getId()).one().getStatus())
                .isEqualTo(FindingStatus.OPEN);
        assertThat(loadMemoryByFingerprintOptional("fp-batch-mixed-draft")).isEmpty();
        assertThat(loadMemoryByFingerprintOptional("fp-batch-mixed-review")).isEmpty();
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
    void acceptEmitsFindingDecidedEvent() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Event accept");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);
        Membership editorMembership = memberships.stream()
                .filter(m -> m.getUser().getId().equals(editorUser.getId()))
                .findFirst()
                .orElseThrow();

        HttpResponse<String> response = client.postJson("/api/v1" + decisionPath(finding.getId()), token,
                "{\"decision\":\"accept\"}");
        assertThat(response.statusCode()).isEqualTo(200);

        Event event = singleFindingDecidedEvent(articleId, finding.getId());
        assertThat(event.getActor().getId()).isEqualTo(editorMembership.getId());
        assertThat(event.getPayload()).contains("\"decision\":\"accept\"");
        assertThat(event.getPayload()).contains("\"status\":\"accepted\"");
    }

    @Test
    void rejectAndWithdrawEachEmitFindingDecidedEvent() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Event reject withdraw");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding toReject = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);
        Finding toWithdraw = seedFindingWithAnchor(v1, PARAGRAPH_ID, "3.7", FindingType.FACT,
                FindingSeverity.MANDATORY, FindingStatus.OPEN);

        assertThat(client.postJson("/api/v1" + decisionPath(toReject.getId()), token,
                "{\"decision\":\"reject\"}").statusCode()).isEqualTo(200);
        assertThat(singleFindingDecidedEvent(articleId, toReject.getId()).getPayload())
                .contains("\"decision\":\"reject\"");

        assertThat(client.postJson("/api/v1" + decisionPath(toWithdraw.getId()), token,
                "{\"decision\":\"withdraw\"}").statusCode()).isEqualTo(200);
        assertThat(singleFindingDecidedEvent(articleId, toWithdraw.getId()).getPayload())
                .contains("\"decision\":\"withdraw\"");
    }

    @Test
    void batchAcceptEmitsOneEventPerDistinctFinding() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Event batch");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding first = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);
        Finding second = seedFindingWithAnchor(v1, PARAGRAPH_ID, "3.7", FindingType.FACT,
                FindingSeverity.MANDATORY, FindingStatus.OPEN);

        assertThat(client.postJson("/api/v1/findings/decisions", token, """
                {"findingIds":["%s","%s","%s"],"decision":{"decision":"accept"}}
                """.formatted(first.getId(), second.getId(), first.getId())).statusCode()).isEqualTo(200);

        assertThat(countFindingDecidedEvents(articleId, first.getId())).isEqualTo(1);
        assertThat(countFindingDecidedEvents(articleId, second.getId())).isEqualTo(1);
    }

    @Test
    void failedDecisionWritesNoFindingDecidedEvent() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Event none");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding closed = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.ACCEPTED);

        assertThat(client.postJson("/api/v1" + decisionPath(closed.getId()), token,
                "{\"decision\":\"reject\"}").statusCode()).isEqualTo(409);
        assertThat(countFindingDecidedEvents(articleId, closed.getId())).isZero();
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

    private Event singleFindingDecidedEvent(UUID articleId, UUID findingId) {
        long count = countFindingDecidedEvents(articleId, findingId);
        assertThat(count).isEqualTo(1);
        return dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :articleId "
                        + "and e.type = :type and e.targetId = :findingId")
                .parameter("articleId", articleId)
                .parameter("type", EventType.FINDING_DECIDED.getId())
                .parameter("findingId", findingId)
                .fetchPlan(fetch -> fetch.addFetchPlan(io.jmix.core.FetchPlan.BASE).add("actor"))
                .one();
    }

    private EditorialMemory loadMemoryByFingerprint(String fingerprint) {
        return loadMemoryByFingerprintOptional(fingerprint).orElseThrow();
    }

    private java.util.Optional<EditorialMemory> loadMemoryByFingerprintOptional(String fingerprint) {
        return dataManager.load(EditorialMemory.class)
                .query("select m from editlab_EditorialMemory m where m.office.id = :officeId "
                        + "and m.fingerprint = :fingerprint")
                .parameter("officeId", memberOffice.getId())
                .parameter("fingerprint", fingerprint)
                .optional();
    }

    private long countMemoriesForFingerprint(String fingerprint, MemoryScope scope) {
        Long count = dataManager.loadValue(
                        "select count(m) from editlab_EditorialMemory m where m.office.id = :officeId "
                                + "and m.fingerprint = :fingerprint and m.scope = :scope",
                        Long.class)
                .parameter("officeId", memberOffice.getId())
                .parameter("fingerprint", fingerprint)
                .parameter("scope", scope.getId())
                .one();
        return count == null ? 0 : count;
    }

    private long countFindingDecidedEvents(UUID articleId, UUID findingId) {
        Long count = dataManager.loadValue(
                        "select count(e) from editlab_Event e where e.article.id = :articleId "
                                + "and e.type = :type and e.targetId = :findingId",
                        Long.class)
                .parameter("articleId", articleId)
                .parameter("type", EventType.FINDING_DECIDED.getId())
                .parameter("findingId", findingId)
                .one();
        return count == null ? 0 : count;
    }
}