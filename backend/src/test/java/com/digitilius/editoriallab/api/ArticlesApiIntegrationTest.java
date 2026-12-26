// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.TranslationMode;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.service.VersionService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ArticlesApiIntegrationTest {

    private static final String PASSWORD = "secret";
    private static final Pattern BLOCK_ID = Pattern.compile("^b_[0-9a-z]{10}$");

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    VersionService versionService;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();
    final List<UUID> articleIds = new ArrayList<>();

    User authorUser;
    User outsiderUser;
    EditorialOffice memberOffice;
    EditorialOffice otherOffice;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);

        memberOffice = createOffice("Articles office", "articles-office");
        otherOffice = createOffice("Other articles office", "articles-other");

        authorUser = createApiUser("author");
        outsiderUser = createApiUser("outsider");

        memberships.add(createMembership(authorUser, memberOffice, MembershipRole.AUTHOR, true));
        memberships.add(createMembership(outsiderUser, otherOffice, MembershipRole.AUTHOR, true));
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        articleIds.forEach(this::removeArticle);
        offices.forEach(this::removeOfficeArticles);
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    @Test
    void getArticleExposesTranslationModeForTranslationArticlesOnly() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        UUID regularId = createArticleViaApi(token, "Regular article", "paste", "Hello");
        HttpResponse<String> regularResponse = client.get("/api/v1/articles/" + regularId, token);
        assertThat(regularResponse.statusCode()).isEqualTo(200);
        JsonNode regular = objectMapper.readTree(regularResponse.body());
        assertThat(regular.path("translationMode").isMissingNode() || regular.path("translationMode").isNull())
                .isTrue();

        Membership authorMembership = memberships.getFirst();
        Article translation = dataManager.create(Article.class);
        translation.setOffice(memberOffice);
        translation.setTitle("Translation article");
        translation.setState(ArticleState.DRAFT);
        translation.setAuthor(authorMembership);
        translation.setCurrentAssignee(authorMembership);
        translation.setTranslationMode(TranslationMode.FULL);
        translation.setWorkingDraftDirty(false);
        translation = dataManager.save(translation);
        articleIds.add(translation.getId());

        HttpResponse<String> translationResponse =
                client.get("/api/v1/articles/" + translation.getId(), token);
        assertThat(translationResponse.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(translationResponse.body()).path("translationMode").asString())
                .isEqualTo("full");
    }

    @Test
    void articleDraftVersionLifecycleAndErrors() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);

        String createBody = """
                {
                  "office": "%s",
                  "title": "Integration article",
                  "source": "paste",
                  "text": "Hello\\nworld"
                }
                """.formatted(memberOffice.getId());
        HttpResponse<String> createResponse = client.postJson("/api/v1/articles", token, createBody);
        assertThat(createResponse.statusCode()).isEqualTo(201);
        JsonNode article = objectMapper.readTree(createResponse.body());
        UUID articleId = UUID.fromString(article.path("id").asString());
        articleIds.add(articleId);
        assertThat(article.path("state").asString()).isEqualTo("draft");
        assertThat(article.path("canEdit").asBoolean()).isTrue();

        HttpResponse<String> draftGet = client.get("/api/v1/articles/" + articleId + "/draft", token);
        assertThat(draftGet.statusCode()).isEqualTo(200);
        JsonNode draft = objectMapper.readTree(draftGet.body());
        int revision = draft.path("revision").asInt();
        assertThat(revision).isZero();
        assertThat(draft.path("dirty").asBoolean()).isTrue();

        String updatedDoc = PastePlainTextConverter.fromPlainText(objectMapper, "Hello\nworld\n\nedited");
        String putBody = "{\"revision\":%d,\"doc\":%s}".formatted(revision, updatedDoc);
        HttpResponse<String> draftPut = client.putJson("/api/v1/articles/" + articleId + "/draft", token, putBody);
        assertThat(draftPut.statusCode()).isEqualTo(200);
        JsonNode savedDraft = objectMapper.readTree(draftPut.body());
        assertThat(savedDraft.path("revision").asInt()).isEqualTo(revision + 1);
        collectBlockIds(savedDraft.path("doc")).forEach(id -> assertThat(id).matches(BLOCK_ID));

        HttpResponse<String> stalePut = client.putJson(
                "/api/v1/articles/" + articleId + "/draft",
                token,
                "{\"revision\":0,\"doc\":" + updatedDoc + "}");
        assertThat(stalePut.statusCode()).isEqualTo(409);
        JsonNode staleProblem = client.readProblem(stalePut);
        assertThat(staleProblem.path("code").asString()).isEqualTo("STALE_REVISION");

        HttpResponse<String> versionPost = client.postJson(
                "/api/v1/articles/" + articleId + "/versions",
                token,
                "{\"comment\":\"first save\"}");
        assertThat(versionPost.statusCode()).isEqualTo(201);
        JsonNode versionSummary = objectMapper.readTree(versionPost.body());
        UUID versionId = UUID.fromString(versionSummary.path("id").asString());
        String hash = versionSummary.path("hash").asString();
        assertThat(hash).hasSize(64);

        HttpResponse<String> versionGet = client.get("/api/v1/versions/" + versionId, token);
        assertThat(versionGet.statusCode()).isEqualTo(200);
        JsonNode fullVersion = objectMapper.readTree(versionGet.body());
        assertThat(fullVersion.path("hash").asString()).isEqualTo(hash);
        collectBlockIds(fullVersion.path("doc")).forEach(id -> assertThat(id).matches(BLOCK_ID));

        String unknownDoc = new ClassPathResource("documents/unknown-node.json")
                .getContentAsString(StandardCharsets.UTF_8);
        HttpResponse<String> unknownPut = client.putJson(
                "/api/v1/articles/" + articleId + "/draft",
                token,
                "{\"revision\":%d,\"doc\":%s}".formatted(savedDraft.path("revision").asInt(), unknownDoc));
        assertThat(unknownPut.statusCode()).isEqualTo(422);
        assertThat(client.readProblem(unknownPut).path("code").asString()).isEqualTo("UNKNOWN_NODE");

        String outsiderToken = client.obtainAccessToken(outsiderUser.getUsername(), PASSWORD);
        HttpResponse<String> foreignGet = client.get("/api/v1/articles/" + articleId, outsiderToken);
        assertThat(foreignGet.statusCode()).isIn(403, 404);
    }

    @Test
    void versionsExposeHandoverDirectionAndExplicitNullForManualVersions() throws Exception {
        authorUser.setFirstName("Анна");
        authorUser.setLastName("Авторова");
        authorUser = dataManager.save(authorUser);
        User editorUser = createApiUser("editor");
        editorUser.setFirstName("Маша");
        editorUser.setLastName("Редакторова");
        editorUser = dataManager.save(editorUser);
        assignRole(editorUser.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        Membership authorMembership = memberships.getFirst();
        Membership editorMembership = createMembership(editorUser, memberOffice, MembershipRole.EDITOR, true);
        memberships.add(editorMembership);

        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Handover direction", "paste", "Versioned text");
        HttpResponse<String> manualResponse = client.postJson(
                "/api/v1/articles/" + articleId + "/versions", token, "{}");
        assertThat(manualResponse.statusCode()).isEqualTo(201);
        UUID manualVersionId = UUID.fromString(objectMapper.readTree(manualResponse.body()).path("id").asString());

        HttpResponse<String> manualArticleResponse = client.get("/api/v1/articles/" + articleId, token);
        assertThat(manualArticleResponse.statusCode()).isEqualTo(200);
        assertManualHandover(objectMapper.readTree(manualArticleResponse.body()).path("currentVersion"));
        HttpResponse<String> manualVersionResponse = client.get("/api/v1/versions/" + manualVersionId, token);
        assertThat(manualVersionResponse.statusCode()).isEqualTo(200);
        assertManualHandover(objectMapper.readTree(manualVersionResponse.body()));

        TextVersion handoverVersion = systemAuthenticator.withUser(authorUser.getUsername(),
                () -> versionService.commitHandover(
                        articleId, authorMembership.getId(), editorMembership.getId(), "handover"));

        HttpResponse<String> listResponse = client.get("/api/v1/articles/" + articleId + "/versions", token);
        assertThat(listResponse.statusCode()).isEqualTo(200);
        JsonNode versions = objectMapper.readTree(listResponse.body());
        assertThat(versions).hasSize(2);
        assertHandoverDirection(versions.get(0), authorMembership, editorMembership);
        assertManualHandover(versions.get(1));

        HttpResponse<String> handoverResponse = client.get("/api/v1/versions/" + handoverVersion.getId(), token);
        assertThat(handoverResponse.statusCode()).isEqualTo(200);
        assertHandoverDirection(objectMapper.readTree(handoverResponse.body()), authorMembership, editorMembership);

        HttpResponse<String> articleResponse = client.get("/api/v1/articles/" + articleId, token);
        assertThat(articleResponse.statusCode()).isEqualTo(200);
        assertHandoverDirection(objectMapper.readTree(articleResponse.body()).path("currentVersion"),
                authorMembership, editorMembership);
    }

    @Test
    void listPagingStateFilterAndVersionDiff() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);

        createArticleViaApi(token, "Alpha draft", "paste", "alpha body");
        UUID secondId = createArticleViaApi(token, "Beta draft", "paste", "beta unique term");

        HttpResponse<String> filtered = client.get(
                "/api/v1/articles?office=" + memberOffice.getId()
                        + "&state=draft&page=0&size=1",
                token);
        assertThat(filtered.statusCode()).isEqualTo(200);
        JsonNode page = objectMapper.readTree(filtered.body());
        assertThat(page.path("size").asInt()).isEqualTo(1);
        assertThat(page.path("items")).hasSize(1);
        assertThat(page.path("total").asInt()).isGreaterThanOrEqualTo(2);

        UUID articleId = secondId;
        String docV1 = PastePlainTextConverter.fromPlainText(objectMapper, "Version one");
        HttpResponse<String> draft = client.get("/api/v1/articles/" + articleId + "/draft", token);
        int revision = objectMapper.readTree(draft.body()).path("revision").asInt();
        client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision + ",\"doc\":" + docV1 + "}");
        HttpResponse<String> v1 = client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        UUID versionOneId = UUID.fromString(objectMapper.readTree(v1.body()).path("id").asString());

        String docV2 = PastePlainTextConverter.fromPlainText(objectMapper, "Version two");
        HttpResponse<String> draft2 = client.get("/api/v1/articles/" + articleId + "/draft", token);
        int revision2 = objectMapper.readTree(draft2.body()).path("revision").asInt();
        client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision2 + ",\"doc\":" + docV2 + "}");
        HttpResponse<String> v2 = client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        UUID versionTwoId = UUID.fromString(objectMapper.readTree(v2.body()).path("id").asString());

        HttpResponse<String> diff = client.get(
                "/api/v1/versions/" + versionOneId + "/diff/" + versionTwoId, token);
        assertThat(diff.statusCode()).isEqualTo(200);
        JsonNode diffBody = objectMapper.readTree(diff.body());
        List<String> changes = new ArrayList<>();
        diffBody.path("blocks").forEach(block -> changes.add(block.path("change").asString()));
        assertThat(changes).anyMatch(change -> change.equals("changed") || change.equals("added"));
    }

    @Test
    void patchDeadlineNullClearsAndOmittedLeavesUnchanged() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);

        String createBody = """
                {
                  "office": "%s",
                  "title": "Deadline patch test",
                  "source": "paste",
                  "text": "body",
                  "deadline": "2030-06-15"
                }
                """.formatted(memberOffice.getId());
        HttpResponse<String> createResponse = client.postJson("/api/v1/articles", token, createBody);
        assertThat(createResponse.statusCode()).isEqualTo(201);
        UUID articleId = UUID.fromString(objectMapper.readTree(createResponse.body()).path("id").asString());
        articleIds.add(articleId);

        HttpResponse<String> clearDeadline = client.patchJson(
                "/api/v1/articles/" + articleId,
                token,
                "{\"deadline\":null}");
        assertThat(clearDeadline.statusCode()).isEqualTo(200);
        JsonNode clearedArticle = objectMapper.readTree(clearDeadline.body());
        assertThat(clearedArticle.path("deadline").isMissingNode()
                || clearedArticle.path("deadline").isNull()).isTrue();

        com.digitilius.editoriallab.entity.Article reloaded =
                dataManager.load(Article.class).id(articleId).one();
        assertThat(reloaded.getDeadline()).isNull();

        HttpResponse<String> setDeadline = client.patchJson(
                "/api/v1/articles/" + articleId,
                token,
                "{\"deadline\":\"2031-01-20\"}");
        assertThat(setDeadline.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(setDeadline.body()).path("deadline").asString()).isEqualTo("2031-01-20");

        HttpResponse<String> titleOnly = client.patchJson(
                "/api/v1/articles/" + articleId,
                token,
                "{\"title\":\"Deadline unchanged\"}");
        assertThat(titleOnly.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(titleOnly.body()).path("deadline").asString()).isEqualTo("2031-01-20");
        assertThat(dataManager.load(Article.class).id(articleId).one().getDeadline().toString())
                .isEqualTo("2031-01-20");
    }

    @Test
    void unimplementedOperationReturns501ProblemJson() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);

        HttpResponse<String> response = client.get(
                "/api/v1/offices/" + memberOffice.getId() + "/usage",
                token);
        assertThat(response.statusCode()).isEqualTo(501);
        JsonNode problem = client.readProblem(response);
        assertThat(problem.path("title").asString()).isEqualTo("Not Implemented");
        assertThat(problem.path("detail").asString()).contains("getUsage");
        assertThat(problem.path("code").asString()).isEqualTo("NOT_IMPLEMENTED");
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(value -> assertThat(value).contains("application/problem+json"));
    }

    @Test
    void identicalCommittedContentYieldsSameHash() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Hash test", "writer", null);
        String doc = PastePlainTextConverter.fromPlainText(objectMapper, "Same content");

        int revision = objectMapper.readTree(
                client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision").asInt();
        client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision + ",\"doc\":" + doc + "}");
        HttpResponse<String> firstCommit =
                client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        JsonNode firstVersion = objectMapper.readTree(firstCommit.body());
        String hash1 = firstVersion.path("hash").asString();
        UUID versionId = UUID.fromString(firstVersion.path("id").asString());

        String canonicalDoc = objectMapper.writeValueAsString(
                objectMapper.readTree(client.get("/api/v1/versions/" + versionId, token).body()).path("doc"));

        revision = objectMapper.readTree(
                client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision").asInt();
        client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision + ",\"doc\":" + canonicalDoc + "}");
        String hash2 = objectMapper.readTree(
                client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}").body())
                .path("hash").asString();

        assertThat(hash1).hasSize(64).isEqualTo(hash2);
    }

    @Test
    void markdownPasteIsParsedAndPlainPasteStaysLiteral() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        String markdown = String.join("\n",
                "# Release notes",
                "",
                "Text with **bold**, *italic* and `code_span`.",
                "",
                "- first",
                "- second",
                "",
                "| Name | Value |",
                "|------|-------|",
                "| a    | 1     |",
                "",
                "![Diagram](https://example.test/diagram.png)",
                "",
                "*Fig. 1. Diagram*");
        String body = """
                {"office":"%s","title":"Markdown paste","source":"paste","textFormat":"markdown","text":%s}
                """.formatted(memberOffice.getId(), objectMapper.writeValueAsString(markdown));
        HttpResponse<String> created = client.postJson("/api/v1/articles", token, body);
        assertThat(created.statusCode()).isEqualTo(201);
        UUID markdownId = UUID.fromString(objectMapper.readTree(created.body()).path("id").asString());
        articleIds.add(markdownId);

        JsonNode doc = objectMapper.readTree(
                client.get("/api/v1/articles/" + markdownId + "/draft", token).body()).path("doc");
        List<String> types = new ArrayList<>();
        doc.path("content").forEach(block -> types.add(block.path("type").asString()));
        assertThat(types).containsExactly("heading", "paragraph", "bulletList", "table", "paragraph");
        assertThat(doc.toString()).contains("\"bold\"", "\"italic\"", "\"code\"", "Fig. 1. Diagram")
                .doesNotContain("figure", "mediaId");

        String literal = "# not_a_heading\n1. snake_case **stays**";
        UUID plainId = createArticleViaApi(token, "Plain paste", "paste", literal);
        JsonNode plainDoc = objectMapper.readTree(
                client.get("/api/v1/articles/" + plainId + "/draft", token).body()).path("doc");
        List<String> plainTypes = new ArrayList<>();
        plainDoc.path("content").forEach(block -> plainTypes.add(block.path("type").asString()));
        assertThat(plainTypes).containsOnly("paragraph");
        assertThat(plainDoc.toString()).contains("# not_a_heading", "1. snake_case **stays**")
                .doesNotContain("\"marks\"");
    }

    private static void assertManualHandover(JsonNode version) {
        assertThat(version.has("handoverFrom")).isTrue();
        assertThat(version.path("handoverFrom").isNull()).isTrue();
        assertThat(version.has("handoverTo")).isTrue();
        assertThat(version.path("handoverTo").isNull()).isTrue();
    }

    private void assertHandoverDirection(JsonNode version, Membership from, Membership to) {
        assertMemberRef(version.path("handoverFrom"), from);
        assertMemberRef(version.path("handoverTo"), to);
    }

    private void assertMemberRef(JsonNode ref, Membership membership) {
        User user = dataManager.load(User.class).id(membership.getUser().getId()).one();
        assertThat(ref.path("membershipId").asString()).isEqualTo(membership.getId().toString());
        assertThat(ref.path("userId").asString()).isEqualTo(user.getId().toString());
        assertThat(ref.path("fullName").asString()).isEqualTo(user.getFirstName() + " " + user.getLastName());
        assertThat(ref.path("role").asString()).isEqualTo(membership.getRole().getId());
    }

    private UUID createArticleViaApi(String token, String title, String source, String text) throws Exception {
        String textField = text == null ? "" : ",\"text\":" + objectMapper.writeValueAsString(text);
        String body = """
                {"office":"%s","title":%s,"source":"%s"%s}
                """.formatted(memberOffice.getId(), objectMapper.writeValueAsString(title), source, textField);
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        UUID id = UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
        articleIds.add(id);
        return id;
    }

    private static List<String> collectBlockIds(JsonNode doc) {
        List<String> ids = new ArrayList<>();
        JsonNode content = doc.path("content");
        if (content.isArray()) {
            for (JsonNode block : content) {
                JsonNode blockId = block.path("attrs").path("blockId");
                if (blockId.isString()) {
                    ids.add(blockId.asString());
                }
            }
        }
        return ids;
    }

    private User createApiUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        user = dataManager.save(user);
        users.add(user);
        assignRole(user.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user.getUsername(), IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user.getUsername(), OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        return user;
    }

    private void assignRole(String username, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }

    private EditorialOffice createOffice(String name, String slugSuffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName(name);
        office.setSlug(slugSuffix + "-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private Membership createMembership(User user, EditorialOffice office, MembershipRole role, boolean active) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(active);
        return dataManager.save(membership);
    }

    private void removeArticle(UUID articleId) {
        dataManager.load(Article.class).id(articleId).optional().ifPresent(article -> {
            article.setCurrentVersion(null);
            dataManager.save(article);
        });
        dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Article.class).id(articleId).optional()
                .ifPresent(this::removeIgnoringMembershipRule);
    }

    private void removeOfficeArticles(EditorialOffice office) {
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(article -> {
                    articleIds.add(article.getId());
                    removeArticle(article.getId());
                });
    }

    private void removeIgnoringMembershipRule(Object entity) {
        if (entity instanceof EditorialOffice) {
            dataManager.load(EditorialOffice.class)
                    .id(((EditorialOffice) entity).getId())
                    .optional()
                    .ifPresent(loaded -> dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
            return;
        }
        try {
            dataManager.save(new SaveContext()
                    .removing(entity)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        } catch (RuntimeException ignored) {
            // Entity may already be gone.
        }
    }
}